package dev.patrickgold.florisboard.ime.keyboard.geometry

import dev.patrickgold.florisboard.ime.keyboard.DefaultComputingEvaluator
import dev.patrickgold.florisboard.ime.keyboard.KeyboardMode
import dev.patrickgold.florisboard.ime.keyboard.KeyboardSemantics
import dev.patrickgold.florisboard.ime.keyboard.LayoutPackRowSemantics
import dev.patrickgold.florisboard.ime.keyboard.NormalizedRowsBuilder
import dev.patrickgold.florisboard.ime.keyboard.PackRoleSource
import dev.patrickgold.florisboard.ime.keyboard.RowProvenance
import dev.patrickgold.florisboard.ime.keyboard.SemanticRowRole
import dev.patrickgold.florisboard.ime.popup.PopupMapping
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.key.KeyType
import dev.patrickgold.florisboard.ime.text.keyboard.TextKey
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyboard

/**
 * Composition fixtures for the Stage 00 characterization tests.
 *
 * These build [TextKeyboard] instances whose row/key *shape* mirrors what the corresponding real
 * composition produces, so the geometry authorities can be exercised without a `Context`, the
 * Compose runtime, or a device.
 *
 * They are shape fixtures, not asset snapshots: they reproduce row counts, per-row key counts,
 * width units and `isHintable` flags, because those are the only inputs the
 * geometry code actually consumes. They deliberately do not reproduce labels or popups.
 */
object GeometryFixtures {

    /**
     * Builds a computed [TextKey]. [isHintable] is applied after `compute` because `compute` resets it.
     *
     * [authoredUnits] is left null for ordinary keys, which is what makes them ordinary: their width
     * comes from [KeyboardGeometryPolicy]. Only Layout Pack fixtures state one.
     */
    fun key(
        code: Int,
        isHintable: Boolean,
        authoredUnits: Float? = null,
        type: KeyType = KeyType.CHARACTER,
        isSpacer: Boolean = false,
    ): TextKey {
        return TextKey(TextKeyData(type = type, code = code, label = code.toLabel())).also {
            it.compute(DefaultComputingEvaluator)
            it.isHintable = isHintable
            it.authoredWidthUnits = authoredUnits
            it.isStructuralSpacer = isSpacer
        }
    }

    private fun Int.toLabel(): String = when (this) {
        in 32..126 -> this.toChar().toString()
        else -> "k$this"
    }

    /** A row of [count] alpha keys, each one unit wide. */
    fun alphaRow(count: Int): Array<TextKey> =
        Array(count) { key(code = 'a'.code + (it % 26), isHintable = true) }

    /** A row of [count] non-alpha keys, each one canonical unit wide. */
    fun modRow(count: Int): Array<TextKey> =
        Array(count) { key(code = KeyCode.UNSPECIFIED - it, isHintable = false, type = KeyType.MODIFIER) }

    /** A coding utility row: [count] equal structural cells, nine in the shipped layout. */
    fun utilityRow(count: Int = 9): Array<TextKey> = modRow(count)

    /**
     * The canonical primary action row: `Tab | comma | Space | period | Enter`.
     *
     * No key here declares a width. Tab and Enter are 1.5 units and Space grows because
     * [KeyboardGeometryPolicy] says so for this role — which is precisely what the fixtures need to
     * be able to observe.
     */
    fun primaryActionRow(): Array<TextKey> = arrayOf(
        key(KeyCode.TAB, isHintable = false, type = KeyType.MODIFIER),
        key(','.code, isHintable = false),
        key(KeyCode.SPACE, isHintable = false),
        key('.'.code, isHintable = false),
        key(KeyCode.ENTER, isHintable = false, type = KeyType.ENTER_EDITING),
    )

    /**
     * Builds a fixture keyboard. [roles] is parallel to [rows] and states what each row is; the
     * fixtures declare it explicitly for the same reason production composition does.
     */
    fun keyboard(
        rows: List<Array<TextKey>>,
        roles: List<SemanticRowRole>,
        mode: KeyboardMode = KeyboardMode.CHARACTERS,
        extendedPopupMapping: PopupMapping? = null,
        provenance: (Int) -> RowProvenance = { RowProvenance.Synthetic },
    ): TextKeyboard {
        require(roles.size == rows.size) { "fixture declares ${roles.size} roles for ${rows.size} rows" }
        val semantics = NormalizedRowsBuilder().apply {
            roles.forEachIndexed { index, role -> add(role, provenance(index)) }
        }.build()
        return TextKeyboard(
            arrangement = rows.toTypedArray(),
            mode = mode,
            extendedPopupMapping = extendedPopupMapping,
            extendedPopupMappingDefault = null,
            semantics = semantics,
        )
    }

    /** A sentinel keyboard: no rows, no row semantics. */
    fun sentinel(mode: KeyboardMode, kind: dev.patrickgold.florisboard.ime.keyboard.SentinelKind): TextKeyboard =
        TextKeyboard(
            arrangement = emptyArray(),
            mode = mode,
            extendedPopupMapping = null,
            extendedPopupMappingDefault = null,
            semantics = KeyboardSemantics.Sentinel(kind),
        )

    private val ALPHA = SemanticRowRole.ALPHA
    private val PRIMARY = SemanticRowRole.PRIMARY_ACTION
    private val NUMBER = SemanticRowRole.NUMBER_ROW
    private val UTILITY = SemanticRowRole.CODING_UTILITY
    private val EXTENSION = SemanticRowRole.EXTENSION

    // ---------------------------------------------------------------------------------------
    // Coding profile (today's default experience)
    // ---------------------------------------------------------------------------------------

    /** Default Coding: 3 alpha rows + primary action + 2 coding utility rows. */
    fun defaultCoding(): TextKeyboard = keyboard(
        rows = listOf(
            alphaRow(10),
            alphaRow(9),
            alphaRow(9),
            primaryActionRow(),
            utilityRow(),
            utilityRow(),
        ),
        roles = listOf(ALPHA, ALPHA, ALPHA, PRIMARY, UTILITY, UTILITY),
    )

    /**
     * Coding with utilities hidden. The primary row survives the merge; only the utility rows go.
     */
    fun codingUtilitiesHidden(): TextKeyboard = keyboard(
        rows = listOf(
            alphaRow(10),
            alphaRow(9),
            alphaRow(9),
            primaryActionRow(),
        ),
        roles = listOf(ALPHA, ALPHA, ALPHA, PRIMARY),
    )

    /** Coding + number extension row on top. */
    fun codingWithNumberExtension(): TextKeyboard = keyboard(
        rows = listOf(
            numberExtensionRow(),
            alphaRow(10),
            alphaRow(9),
            alphaRow(9),
            primaryActionRow(),
            utilityRow(),
            utilityRow(),
        ),
        roles = listOf(NUMBER, ALPHA, ALPHA, ALPHA, PRIMARY, UTILITY, UTILITY),
    )

    /** Coding + developer extension row on top. */
    fun codingWithDeveloperExtension(): TextKeyboard = keyboard(
        rows = listOf(
            developerExtensionRow(),
            alphaRow(10),
            alphaRow(9),
            alphaRow(9),
            primaryActionRow(),
            utilityRow(),
            utilityRow(),
        ),
        roles = listOf(EXTENSION, ALPHA, ALPHA, ALPHA, PRIMARY, UTILITY, UTILITY),
    )

    /** Coding + both extension rows on top. */
    fun codingWithBothExtensions(): TextKeyboard = keyboard(
        rows = listOf(
            numberExtensionRow(),
            developerExtensionRow(),
            alphaRow(10),
            alphaRow(9),
            alphaRow(9),
            primaryActionRow(),
            utilityRow(),
            utilityRow(),
        ),
        roles = listOf(NUMBER, EXTENSION, ALPHA, ALPHA, ALPHA, PRIMARY, UTILITY, UTILITY),
    )

    /**
     * Extension rows inherit `isHintable = true` from the constructor default rather than declaring
     * their own semantics. The fixtures reproduce that inheritance on purpose.
     */
    fun numberExtensionRow(): Array<TextKey> =
        Array(10) { key(code = '0'.code + it, isHintable = true) }

    /**
     * Nine keys, matching the shipped `numericRow/dev_row.json` (`⎋ ⇥ Ψ # $ % ^ - _`).
     *
     * It was ten until Stage 05. Ten made the developer row the same width as the number row and
     * the top alpha row, which hid the fact that an extension row fits its own units to the full
     * content area instead of sitting on the alpha grid. The codes are synthetic — only the count
     * is load-bearing for geometry.
     */
    fun developerExtensionRow(): Array<TextKey> =
        Array(9) { key(code = '!'.code + it, isHintable = true) }

    // ---------------------------------------------------------------------------------------
    // Symbols
    // ---------------------------------------------------------------------------------------

    fun characters(): TextKeyboard = keyboard(
        rows = listOf(alphaRow(10), alphaRow(9), alphaRow(9), primaryActionRow()),
        roles = listOf(ALPHA, ALPHA, ALPHA, PRIMARY),
        mode = KeyboardMode.CHARACTERS,
    )

    fun wideSymbols(): TextKeyboard = keyboard(
        rows = listOf(alphaRow(10), alphaRow(10), alphaRow(9), primaryActionRow()),
        roles = listOf(SemanticRowRole.SYMBOL, SemanticRowRole.SYMBOL, SemanticRowRole.SYMBOL, PRIMARY),
        mode = KeyboardMode.SYMBOLS,
    )

    // ---------------------------------------------------------------------------------------
    // Numeric / phone families — four main-only rows whose keys all read as alpha
    // ---------------------------------------------------------------------------------------

    private fun fourUniformRows(perRow: Int): List<Array<TextKey>> =
        List(4) { alphaRow(perRow) }

    /** These rows are numeric-entry rows. They no longer have to claim to be alpha rows to say so. */
    private val fourNumericRoles = List(4) { SemanticRowRole.NUMERIC }

    fun numeric(): TextKeyboard =
        keyboard(fourUniformRows(3), fourNumericRoles, mode = KeyboardMode.NUMERIC)

    fun numericAdvanced(): TextKeyboard =
        keyboard(fourUniformRows(4), fourNumericRoles, mode = KeyboardMode.NUMERIC_ADVANCED)

    fun phone(): TextKeyboard =
        keyboard(fourUniformRows(3), fourNumericRoles, mode = KeyboardMode.PHONE)

    fun phone2(): TextKeyboard =
        keyboard(fourUniformRows(3), fourNumericRoles, mode = KeyboardMode.PHONE2)

    // ---------------------------------------------------------------------------------------
    // Layout pack
    // ---------------------------------------------------------------------------------------

    /**
     * A representative layout pack keyboard: fractional width units, a spacer, and a disabled row
     * that composition has already dropped. Layout-pack rows lose their row IDs at runtime and all
     * keys default to alpha.
     */
    fun layoutPackWithSpacersAndUnits(): TextKeyboard {
        // Pack row ids that name nothing recognisable, which is what every pack on disk looks like
        // today. Each row therefore resolves through the compatibility fallback, and says so.
        val rowIds = listOf("row-1", "row-2", "row-3")
        return keyboard(
            rows = listOf(
                arrayOf(
                    key('q'.code, isHintable = true, authoredUnits = 1.5f),
                    key('w'.code, isHintable = true, authoredUnits = 0.5f),
                    key(KeyCode.UNSPECIFIED, isHintable = true, authoredUnits = 2f, isSpacer = true), // spacer
                    key('e'.code, isHintable = true, authoredUnits = 1f),
                ),
                alphaRow(9),
                primaryActionRow(),
            ),
            roles = rowIds.map { LayoutPackRowSemantics.resolve(it).first },
            provenance = { index ->
                RowProvenance.Pack(
                    packId = "fixture-pack",
                    rowId = rowIds[index],
                    sourceRowIndex = index,
                    roleSource = LayoutPackRowSemantics.resolve(rowIds[index]).second,
                )
            },
        )
    }

    /** A pack whose row ids name their roles, so nothing has to be inferred. */
    fun layoutPackWithDeclaredRoles(): TextKeyboard {
        val rowIds = listOf("alpha", "alpha", "primary_action")
        return keyboard(
            rows = listOf(alphaRow(10), alphaRow(9), primaryActionRow()),
            roles = rowIds.map { LayoutPackRowSemantics.resolve(it).first },
            provenance = { index ->
                RowProvenance.Pack(
                    packId = "declared-pack",
                    rowId = rowIds[index],
                    sourceRowIndex = index,
                    roleSource = PackRoleSource.DECLARED_ROW_ID,
                )
            },
        )
    }
}
