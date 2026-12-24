/*
 * Copyright (C) 2021-2025 The FlorisBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.patrickgold.florisboard.ime.keyboard

import android.content.Context
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.appContext
import dev.patrickgold.florisboard.extensionManager
import dev.patrickgold.florisboard.ime.core.Subtype
import dev.patrickgold.florisboard.ime.editor.FlorisEditorInfo
import dev.patrickgold.florisboard.ime.keyboard.pack.ActiveLayoutPack
import dev.patrickgold.florisboard.ime.keyboard.pack.LayoutPackComposition
import dev.patrickgold.florisboard.ime.keyboard.pack.LayoutPackConditions
import dev.patrickgold.florisboard.ime.keyboard.pack.LayoutPackElement
import dev.patrickgold.florisboard.ime.keyboard.pack.LayoutPackKeyResolver
import dev.patrickgold.florisboard.ime.popup.PopupMapping
import dev.patrickgold.florisboard.ime.popup.PopupMappingComponent
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.key.KeyType
import dev.patrickgold.florisboard.ime.text.keyboard.TextKey
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyboard
import dev.patrickgold.florisboard.ime.text.keyboard.hull.HullHints
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.florisboard.lib.devtools.LogTopic
import dev.patrickgold.florisboard.lib.devtools.flogDebug
import dev.patrickgold.florisboard.lib.devtools.flogWarning
import dev.patrickgold.florisboard.lib.ext.ExtensionComponentName
import dev.patrickgold.florisboard.lib.io.ZipUtils
import dev.patrickgold.florisboard.lib.io.loadJsonAsset
import dev.patrickgold.florisboard.ime.keyboard.KeyboardState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.florisboard.lib.kotlin.DeferredResult
import org.florisboard.lib.kotlin.runCatchingAsync

private data class LTN(
    val type: LayoutType,
    val name: ExtensionComponentName,
)

/** Classifies an inserted layout while its source type is still available. */
internal fun LayoutType.extensionSemanticRole(): SemanticRowRole = when (this) {
    LayoutType.NUMERIC_ROW -> SemanticRowRole.NUMBER_ROW
    else -> SemanticRowRole.EXTENSION
}

data class CachedLayout(
    val type: LayoutType,
    val name: ExtensionComponentName,
    val meta: LayoutArrangementComponent,
    val arrangement: LayoutArrangement,
)

/** Provenance for the row at [sourceRowIndex] of this layout's own arrangement. */
internal fun CachedLayout.provenanceOfRow(sourceRowIndex: Int) = RowProvenance.Bundled(
    layoutType = type,
    component = name,
    sourceRowIndex = sourceRowIndex,
)

private data class CachedPopupMapping(
    val name: ExtensionComponentName,
    val meta: PopupMappingComponent,
    val mapping: PopupMapping,
)

internal data class LayoutPackKeyData(
    val delegate: TextKeyData,
    val widthUnits: Float,
    val isSpacer: Boolean,
) : AbstractKeyData {
    override fun compute(evaluator: ComputingEvaluator): KeyData? {
        return if (isSpacer) {
            null
        } else {
            delegate.compute(evaluator)
        }
    }

    override fun asString(isForDisplay: Boolean): String {
        return delegate.asString(isForDisplay)
    }
}

data class DebugLayoutComputationResult(
    val main: Result<CachedLayout?>,
    val mod: Result<CachedLayout?>,
    val ext: Result<CachedLayout?>,
) {
    fun allLayoutsSuccess(): Boolean {
        return main.isSuccess && mod.isSuccess && ext.isSuccess
    }
}

/**
 * Class which manages layout loading and caching.
 */
class LayoutManager(context: Context) {
    private val prefs by FlorisPreferenceStore
    private val appContext by context.appContext()
    private val extensionManager by context.extensionManager()
    private val keyboardManager by context.keyboardManager()

    private val layoutCache: HashMap<LTN, DeferredResult<CachedLayout>> = hashMapOf()
    private val layoutCacheGuard: Mutex = Mutex(locked = false)
    private val popupMappingCache: HashMap<ExtensionComponentName, DeferredResult<CachedPopupMapping>> = hashMapOf()
    private val popupMappingCacheGuard: Mutex = Mutex(locked = false)
    private val ioScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    val debugLayoutComputationResultFlow = MutableStateFlow<DebugLayoutComputationResult?>(null)

    /**
     * Loads the layout for the specified type and name.
     *
     * @return A deferred result for a layout.
     */
    private fun loadLayoutAsync(ltn: LTN?, allowNullLTN: Boolean) = ioScope.runCatchingAsync {
        if (!allowNullLTN) {
            requireNotNull(ltn) { "Invalid argument value for 'ltn': null" }
        }
        if (ltn == null) {
            return@runCatchingAsync null
        }
        layoutCacheGuard.withLock {
            val cached = layoutCache[ltn]
            if (cached != null) {
                flogDebug(LogTopic.LAYOUT_MANAGER) { "Using cache for '${ltn.name}'" }
                return@withLock cached
            } else {
                flogDebug(LogTopic.LAYOUT_MANAGER) { "Loading '${ltn.name}'" }
                val meta = keyboardManager.resources.layouts.value?.get(ltn.type)?.get(ltn.name)
                    ?: error("No indexed entry found for ${ltn.type} - ${ltn.name}")
                val ext = extensionManager.getExtensionById(ltn.name.extensionId)
                    ?: error("Extension ${ltn.name.extensionId} not found")
                val path = meta.arrangementFile(ltn.type)
                val layout = async {
                    runCatching {
                        val jsonStr = ZipUtils.readFileFromArchive(appContext, ext.sourceRef!!, path).getOrThrow()
                        val arrangement = loadJsonAsset<LayoutArrangement>(jsonStr).getOrThrow()
                        CachedLayout(ltn.type, ltn.name, meta, arrangement)
                    }
                }
                layoutCache[ltn] = layout
                return@withLock layout
            }
        }.await().getOrThrow()
    }

    private fun loadPopupMappingAsync(subtype: Subtype? = null) = ioScope.runCatchingAsync {
        val name = subtype?.popupMapping ?: extCorePopupMapping("default")
        popupMappingCacheGuard.withLock {
            val cached = popupMappingCache[name]
            if (cached != null) {
                flogDebug(LogTopic.LAYOUT_MANAGER) { "Using cache for '$name'" }
                return@withLock cached
            } else {
                flogDebug(LogTopic.LAYOUT_MANAGER) { "Loading '$name'" }
                val meta = keyboardManager.resources.popupMappings.value?.get(name)
                    ?: error("No indexed entry found for $name")
                val ext = extensionManager.getExtensionById(name.extensionId)
                    ?: error("Extension ${name.extensionId} not found")
                val path = meta.mappingFile()
                val popupMapping = async {
                    runCatching {
                        val jsonStr = ZipUtils.readFileFromArchive(appContext, ext.sourceRef!!, path).getOrThrow()
                        val mapping = loadJsonAsset<PopupMapping>(jsonStr).getOrThrow()
                        CachedPopupMapping(name, meta, mapping)
                    }
                }
                popupMappingCache[name] = popupMapping
                return@withLock popupMapping
            }
        }.await().getOrThrow()
    }

    private fun LayoutPackElement.toLayoutPackKeyData(
        packId: String,
        rowId: String,
    ): LayoutPackKeyData {
        val keyData = if (isSpacer) null else LayoutPackKeyResolver.resolve(code, label, style)
        if (keyData == null && !isSpacer) {
            // Validation refuses a pack with an unresolvable key, so reaching this means a pack was
            // activated without passing through it. Rendering a hole is still better than crashing
            // the keyboard, but the log line says the key is gone rather than merely absent.
            flogWarning(LogTopic.LAYOUT_MANAGER) {
                "Unable to resolve layout pack key '$code' in row '$rowId' of pack '$packId'; " +
                    "it will render as a gap"
            }
        }
        return LayoutPackKeyData(
            delegate = keyData ?: TextKeyData.UNSPECIFIED.copy(label = label),
            widthUnits = widthUnits,
            isSpacer = isSpacer || keyData == null,
        )
    }

    /**
     * Merges the specified layouts (LTNs) and returns the computed layout.
     * The computed layout may looks like this:
     *   e e e e e e e e e e      e = extension
     *   c c c c c c c c c c      c = main
     *    c c c c c c c c c       m = mod
     *   m c c c c c c c c m
     *   m m m m m m m m m m
     *
     * @param keyboardMode The keyboard mode for the returning [TextKeyboard].
     * @param subtype The subtype used for populating the extended popups.
     * @param main The main layout type and name.
     * @param modifier The modifier (mod) layout type and name.
     * @param extension The extension layout type and name.
     * @return a [TextKeyboard] object, regardless of the specified LTNs or errors.
     */
    private suspend fun mergeLayouts(
        keyboardMode: KeyboardMode,
        subtype: Subtype,
        main: LTN? = null,
        modifier: LTN? = null,
        extensions: List<LTN> = emptyList(),
    ): TextKeyboard {
        val extendedPopupsDefault = loadPopupMappingAsync()
        val extendedPopups = loadPopupMappingAsync(subtype)

        val mainLayoutResult = loadLayoutAsync(main, allowNullLTN = false).await()
        val mainLayout = mainLayoutResult.onFailure {
            flogWarning { "$keyboardMode - main - $it" }
        }.getOrNull()
        val modRowsHidden = !prefs.keyboard.activeProfilePrefs().modRowsVisible.get()
        val modifierToLoad = if (mainLayout?.meta?.modifier != null) {
            val layoutType = when (mainLayout.type) {
                LayoutType.SYMBOLS -> {
                    LayoutType.SYMBOLS_MOD
                }
                LayoutType.SYMBOLS2 -> {
                    LayoutType.SYMBOLS2_MOD
                }
                else -> {
                    LayoutType.CHARACTERS_MOD
                }
            }
            // The board shape swaps the Coding modifier for its own; only the hull also swaps the
            // symbol pages' modifier, because its keys sit in the same places on every page.
            val name = if (layoutType == LayoutType.CHARACTERS_MOD) {
                BoardShapeLayouts.modifier(prefs.keyboard.boardShape.get(), mainLayout.meta.modifier)
            } else {
                BoardShapeLayouts.symbolsModifier(prefs.keyboard.boardShape.get(), mainLayout.meta.modifier)
            }
            LTN(layoutType, name)
        } else {
            modifier
        }
        val modifierLayoutResult = loadLayoutAsync(modifierToLoad, allowNullLTN = true).await()
        val modifierLayout = modifierLayoutResult.onFailure {
            flogWarning { "$keyboardMode - mod - $it" }
        }.getOrNull()
        
        val extensionLayoutResults = extensions.map { loadLayoutAsync(it, allowNullLTN = true) }
        val extensionResults = extensionLayoutResults.map { it.await() }
        val extensionLayouts = extensionResults.map { it.getOrNull() }

        debugLayoutComputationResultFlow.value = DebugLayoutComputationResult(
            main = mainLayoutResult,
            mod = modifierLayoutResult,
            ext = extensionResults.firstOrNull() ?: Result.success(null),
        )

        val computedArrangement: ArrayList<Array<TextKey>> = arrayListOf()
        // Roles are recorded here, while this function still knows each row's source layout and its
        // splice history. Rows must be added to `semanticRows` in the same order they are appended
        // to `computedArrangement`, so the two stay parallel.
        val semanticRows = NormalizedRowsBuilder()
        val mainRowRole = keyboardMode.mainRowRole()

        for (extLayout in extensionLayouts) {
            if (extLayout != null) {
                // The optional digit row is a first-class geometry region. Other inserted rows
                // (currently the developer row) retain the generic extension policy.
                val extensionRole = extLayout.type.extensionSemanticRole()
                for ((extRowI, row) in extLayout.arrangement.withIndex()) {
                    val rowArray = Array(row.size) { TextKey(row[it]) }
                    computedArrangement.add(rowArray)
                    semanticRows.add(extensionRole, extLayout.provenanceOfRow(extRowI))
                }
            }
        }

        if (mainLayout != null && modifierLayout != null) {
            for (mainRowI in mainLayout.arrangement.indices) {
                val mainRow = mainLayout.arrangement[mainRowI]
                if (mainRowI + 1 < mainLayout.arrangement.size) {
                    val rowArray = Array(mainRow.size) { TextKey(mainRow[it]) }
                    computedArrangement.add(rowArray)
                    semanticRows.add(mainRowRole, mainLayout.provenanceOfRow(mainRowI))
                } else {
                    // merge main and mod here
                    val rowArray = arrayListOf<TextKey>()
                    val firstModRow = modifierLayout.arrangement.firstOrNull()
                    for (modKey in (firstModRow ?: listOf())) {
                        if (modKey is TextKeyData && modKey.code == 0) {
                            rowArray.addAll(mainRow.map { TextKey(it).apply { isHintable = true } })
                        } else {
                            rowArray.add(TextKey(modKey).apply { isHintable = false })
                        }
                    }
                    val temp = Array(rowArray.size) { rowArray[it] }
                    computedArrangement.add(temp)
                    // The last main row spliced into the modifier's first row is the primary action
                    // row. It is identified by the splice, not by carrying Space and not by the
                    // modifier asset living in a directory named `mod`.
                    semanticRows.add(
                        SemanticRowRole.PRIMARY_ACTION,
                        RowProvenance.Merged(
                            main = mainLayout.provenanceOfRow(mainRowI),
                            modifier = if (firstModRow != null) modifierLayout.provenanceOfRow(0) else null,
                        ),
                    )
                }
            }
            for (modRowI in 1 until modifierLayout.arrangement.size) {
                val modRow = modifierLayout.arrangement[modRowI]
                if (modRowsHidden) {
                    var debugFoundSpace = false
                    val hasSpace = modRow.any { keyData ->
                        val computed = keyData.compute(DefaultComputingEvaluator) ?: return@any false
                        val isSpace = (computed.code == KeyCode.SPACE || computed.code == KeyCode.CJK_SPACE)
                        if (isSpace) debugFoundSpace = true
                        isSpace
                    }
                    android.util.Log.i("FlorisBoard_Debug", "modRowI=$modRowI hasSpace=$debugFoundSpace. Keys count=${modRow.size}")
                    if (!hasSpace) continue
                }
                val rowArray = Array(modRow.size) { TextKey(modRow[it]).apply { isHintable = false } }
                computedArrangement.add(rowArray)
                // Only rows that actually survived the visibility filter are recorded, so hiding
                // utility rows removes utility rows and nothing else.
                semanticRows.add(SemanticRowRole.CODING_UTILITY, modifierLayout.provenanceOfRow(modRowI))
            }
        } else if (mainLayout != null && modifierLayout == null) {
            for ((mainRowI, mainRow) in mainLayout.arrangement.withIndex()) {
                val rowArray = Array(mainRow.size) { TextKey(mainRow[it]).apply { isHintable = true } }
                computedArrangement.add(rowArray)
                semanticRows.add(mainRowRole, mainLayout.provenanceOfRow(mainRowI))
            }
        } else if (mainLayout == null && modifierLayout != null) {
            for ((modRowI, modRow) in modifierLayout.arrangement.withIndex()) {
                val rowArray = Array(modRow.size) { TextKey(modRow[it]).apply { isHintable = false } }
                computedArrangement.add(rowArray)
                semanticRows.add(SemanticRowRole.CODING_UTILITY, modifierLayout.provenanceOfRow(modRowI))
            }
        }

        // Add hints to keys
        val isHull = modifierLayout != null && BoardShapeLayouts.isHullModifier(modifierToLoad?.name)
        if (keyboardMode == KeyboardMode.CHARACTERS && isHull) {
            for (row in computedArrangement) for (key in row) HullHints.applyTo(key)
        } else if (keyboardMode == KeyboardMode.CHARACTERS && computedArrangement.isNotEmpty()) {
            val symbolsKeyboard = computeKeyboardAsync(KeyboardMode.SYMBOLS, subtype).await()
            val symbolsArrangement = symbolsKeyboard.arrangement
            // Which symbol row feeds which letter row is decided by role, not by row index. See
            // `HintRowPairing` for why the index arithmetic this replaces was wrong; the case that
            // reaches Sam is the Coding profile, whose modifier layout has one more row than the
            // symbol layer's and so slid every hint up by one.
            val pairing = HintRowPairing.of(semanticRows.roles, symbolsKeyboard.semanticRows.map { it.role })
            val numberHint = pairing.numberHint
            if (numberHint != null &&
                prefs.keyboard.hintedNumberRowEnabled.get() &&
                !prefs.keyboard.activeProfilePrefs().devRow.get()
            ) {
                addRowHints(
                    computedArrangement[numberHint.target],
                    symbolsArrangement[numberHint.source],
                    KeyType.NUMERIC,
                )
            }
            for (pair in pairing.symbolHints) {
                addRowHints(
                    computedArrangement[pair.target],
                    symbolsArrangement[pair.source],
                    KeyType.CHARACTER,
                )
            }
            pairing.shiftHint?.let { pair ->
                addShiftRowHints(computedArrangement[pair.target], symbolsArrangement[pair.source])
            }
        }

        val array = Array(computedArrangement.size) { computedArrangement[it] }
        return TextKeyboard(
            arrangement = array,
            mode = keyboardMode,
            extendedPopupMapping = extendedPopups.await().onFailure {
                flogWarning(LogTopic.LAYOUT_MANAGER) { it.toString() }
            }.getOrNull()?.mapping?.let { if (isHull) HullHints.popupsOf(it) else it },
            extendedPopupMappingDefault = extendedPopupsDefault.await().onFailure {
                flogWarning(LogTopic.LAYOUT_MANAGER) { it.toString() }
            }.getOrNull()?.mapping?.let { if (isHull) HullHints.popupsOf(it) else it },
            semantics = semanticRows.build(),
        )
    }

    /**
     * The preference state the pack's visibility conditions are evaluated against.
     *
     * Read here and passed in, so [LayoutPackComposition] stays a pure function of pack plus
     * conditions and can be exercised without a preference store.
     */
    private fun layoutPackConditions(): LayoutPackConditions {
        val profile = prefs.keyboard.activeProfilePrefs()
        return LayoutPackConditions(
            modRowsVisible = profile.modRowsVisible.get(),
            numberRowEnabled = profile.numberRow.get(),
            devRowEnabled = profile.devRow.get(),
        )
    }

    suspend fun computeKeyboardFromLayoutPack(
        pack: ActiveLayoutPack,
        keyboardMode: KeyboardMode,
        subtype: Subtype,
        editorInfo: FlorisEditorInfo,
        state: KeyboardState,
    ): TextKeyboard {
        require(keyboardMode == KeyboardMode.CHARACTERS) {
            "Layout packs are currently supported only for CHARACTER mode"
        }
        val extendedPopupsDefault = loadPopupMappingAsync()
        val extendedPopups = loadPopupMappingAsync(subtype)

        val document = pack.document
        // Which rows a pack contributes is decided by `LayoutPackComposition`, not here, so the
        // required restart test exercises the same resolution the runtime uses rather than a copy of
        // it. A schema version 2 pack states each row's role; a migrated version 1 pack carries the
        // inference's provenance in `pack.roleSources`, and neither is allowed to masquerade as the
        // other.
        val resolvedRows = LayoutPackComposition.resolve(pack, layoutPackConditions())
        val computedArrangement: ArrayList<Array<TextKey>> = arrayListOf()
        val semanticRows = NormalizedRowsBuilder()
        for (row in resolvedRows) {
            val rowKeys = Array(row.elements.size) { index ->
                TextKey(row.elements[index].toLayoutPackKeyData(document.id, row.rowId))
            }
            computedArrangement.add(rowKeys)
            if (!row.roleSource.isPackDeclared) {
                flogWarning(LogTopic.LAYOUT_MANAGER) {
                    "layout pack '${document.id}' row '${row.rowId}' did not declare a semantic " +
                        "role; using ${row.role} via ${row.roleSource}"
                }
            }
            semanticRows.add(
                role = row.role,
                provenance = RowProvenance.Pack(
                    packId = document.id,
                    rowId = row.rowId,
                    sourceRowIndex = row.sourceIndex,
                    roleSource = row.roleSource,
                ),
            )
        }

        if (computedArrangement.isNotEmpty()) {
            val symbolsComputedArrangement = computeKeyboardAsync(KeyboardMode.SYMBOLS, subtype).await().arrangement
            if (prefs.keyboard.hintedNumberRowEnabled.get() && symbolsComputedArrangement.isNotEmpty()) {
                val row = computedArrangement[0]
                val symbolRow = symbolsComputedArrangement[0]
                addRowHints(row, symbolRow, KeyType.NUMERIC)
            }
            val rOffset = computedArrangement.size - symbolsComputedArrangement.size
            for ((r, row) in computedArrangement.withIndex()) {
                if (r < rOffset) {
                    continue
                }
                val symbolRow = symbolsComputedArrangement.getOrNull(r - rOffset)
                if (symbolRow != null) {
                    addRowHints(row, symbolRow, KeyType.CHARACTER)
                }
            }
        }

        val arrangement = Array(computedArrangement.size) { computedArrangement[it] }
        return TextKeyboard(
            arrangement = arrangement,
            mode = keyboardMode,
            extendedPopupMapping = extendedPopups.await().onFailure {
                flogWarning(LogTopic.LAYOUT_MANAGER) { it.toString() }
            }.getOrNull()?.mapping,
            extendedPopupMappingDefault = extendedPopupsDefault.await().onFailure {
                flogWarning(LogTopic.LAYOUT_MANAGER) { it.toString() }
            }.getOrNull()?.mapping,
            semantics = semanticRows.build(),
        )
    }

    /**
     * Computes a layout for [keyboardMode] based on the given [subtype] and returns it.
     *
     * @param keyboardMode The keyboard mode for which the layout should be computed.
     * @param subtype The subtype which localizes the computed layout.
     */
    fun computeKeyboardAsync(
        keyboardMode: KeyboardMode,
        subtype: Subtype,
    ): Deferred<TextKeyboard> = ioScope.async {
        var main: LTN? = null
        var modifier: LTN? = null
        val extensions = mutableListOf<LTN>()
        val profile = prefs.keyboard.activeProfile()
        fun layoutFor(mode: KeyboardMode, subtypeLayout: ExtensionComponentName) =
            ProfileLayouts.resolve(profile, mode, subtype.layoutMap.characters, subtypeLayout)

        when (keyboardMode) {
            KeyboardMode.CHARACTERS -> {
                val characters = layoutFor(keyboardMode, subtype.layoutMap.characters)
                if (BoardShapeLayouts.usesTerminalNumberRow(prefs.keyboard.boardShape.get(), characters)) {
                    extensions.add(LTN(LayoutType.NUMERIC_ROW, BoardShapeLayouts.terminalNumberRow))
                } else if (prefs.keyboard.activeProfilePrefs().numberRow.get()) {
                    extensions.add(LTN(LayoutType.NUMERIC_ROW, subtype.layoutMap.numericRow))
                }
                if (prefs.keyboard.activeProfilePrefs().devRow.get()) {
                    extensions.add(LTN(LayoutType.NUMERIC_ROW, extCoreLayout("dev_row")))
                }
                main = LTN(LayoutType.CHARACTERS, characters)
                modifier = LTN(LayoutType.CHARACTERS_MOD, extCoreLayout("default"))
            }
            KeyboardMode.EDITING -> {
                // Layout for this mode is defined in a custom layout xml file.
                // The Editing keyboard renders from a custom XML layout, so it has no arrangement
                // and no semantic rows. `semantics` records what this really is.
                return@async TextKeyboard(
                    arrangement = arrayOf(),
                    mode = keyboardMode,
                    extendedPopupMapping = null,
                    extendedPopupMappingDefault = null,
                    semantics = KeyboardSemantics.Sentinel(SentinelKind.EDITING),
                )
            }
            KeyboardMode.NUMERIC -> {
                main = LTN(LayoutType.NUMERIC, subtype.layoutMap.numeric)
            }
            KeyboardMode.NUMERIC_ADVANCED -> {
                main = LTN(LayoutType.NUMERIC_ADVANCED, subtype.layoutMap.numericAdvanced)
            }
            KeyboardMode.PHONE -> {
                main = LTN(LayoutType.PHONE, subtype.layoutMap.phone)
            }
            KeyboardMode.PHONE2 -> {
                main = LTN(LayoutType.PHONE2, subtype.layoutMap.phone2)
            }
            KeyboardMode.SYMBOLS -> {
                // The number row goes on top only for symbol pages without their own digits. The
                // daily and Text pages lead with 1 to 0, and adding the row drew them twice.
                val symbols = BoardShapeLayouts.symbols(
                    prefs.keyboard.boardShape.get(), layoutFor(keyboardMode, subtype.layoutMap.symbols),
                )
                if (prefs.keyboard.activeProfilePrefs().numberRow.get() &&
                    !ProfileLayouts.symbolsLeadWithDigits(symbols)
                ) {
                    extensions.add(LTN(LayoutType.NUMERIC_ROW, subtype.layoutMap.numericRow))
                }
                main = LTN(LayoutType.SYMBOLS, symbols)
                modifier = LTN(LayoutType.SYMBOLS_MOD, extCoreLayout("default"))
            }
            KeyboardMode.SYMBOLS2 -> {
                val symbols2 = BoardShapeLayouts.symbols(
                    prefs.keyboard.boardShape.get(), layoutFor(keyboardMode, subtype.layoutMap.symbols2),
                )
                main = LTN(LayoutType.SYMBOLS2, symbols2)
                modifier = LTN(LayoutType.SYMBOLS2_MOD, extCoreLayout("default"))
            }
            KeyboardMode.SMARTBAR_CLIPBOARD_CURSOR_ROW -> {
                extensions.add(LTN(LayoutType.EXTENSION, extCoreLayout("clipboard_cursor_row")))
            }
            KeyboardMode.SMARTBAR_NUMBER_ROW -> {
                extensions.add(LTN(LayoutType.NUMERIC_ROW, subtype.layoutMap.numericRow))
            }
            else -> {
                // Default values are already provided
            }
        }

        return@async mergeLayouts(keyboardMode, subtype, main, modifier, extensions)
    }

    /**
     * Called when the application is destroyed. Used to cancel any pending coroutines.
     */
    fun onDestroy() {
        ioScope.cancel()
    }
}

/**
 * Copies hints from [hint] onto the keys of [main], column by column.
 *
 * Keys with [TextKey.isHintable] `false` are skipped. This is the guard that keeps spliced modifier
 * keys (comma, period, Tab, Enter, ...) free of symbol hints: they already display their own
 * symbols, and a column-aligned hint from the symbols layer (e.g. `_` on period) would pollute
 * their popups. Do not remove it when changing how key flags are modelled.
 */
/**
 * Gives each hintable key of [main] the key below it in [hint] as the hint it shows while Shift is on
 * (see [HintRowPairing.Pairing.shiftHint]). Digit keys on the symbol layer are ordinary characters,
 * so no type filter applies beyond that.
 */
internal fun addShiftRowHints(main: Array<TextKey>, hint: Array<TextKey>) {
    for ((k, key) in main.withIndex()) {
        if (!key.isHintable) continue
        val hintKey = hint.getOrNull(k)?.data?.compute(DefaultComputingEvaluator) ?: continue
        if (hintKey.type != KeyType.CHARACTER && hintKey.type != KeyType.NUMERIC) continue
        key.computedShiftHint = hintKey
    }
}

internal fun addRowHints(main: Array<TextKey>, hint: Array<TextKey>, hintType: KeyType) {
    for ((k, key) in main.withIndex()) {
        // Only assign hints to hintable keys. Spliced modifier keys are already visible symbols.
        if (!key.isHintable) continue
        val hintKey = hint.getOrNull(k)?.data?.compute(DefaultComputingEvaluator)
        if (hintKey?.type != hintType) {
            continue
        }

        when (hintType) {
            KeyType.CHARACTER -> {
                key.computedSymbolHint = hintKey
            }
            KeyType.NUMERIC -> {
                key.computedNumberHint = hintKey
            }
            else -> {
                // do nothing
            }
        }
    }
}
