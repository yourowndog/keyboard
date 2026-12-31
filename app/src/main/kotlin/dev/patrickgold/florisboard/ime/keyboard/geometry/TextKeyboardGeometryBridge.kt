/*
 * Copyright (C) 2025 The FlorisBoard Contributors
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

package dev.patrickgold.florisboard.ime.keyboard.geometry

import dev.patrickgold.florisboard.ime.keyboard.KeyCustomizationDocument
import dev.patrickgold.florisboard.ime.keyboard.KeyCustomizationManager
import dev.patrickgold.florisboard.ime.keyboard.SemanticRowRole
import dev.patrickgold.florisboard.ime.keyboard.TouchCustomization
import dev.patrickgold.florisboard.ime.keyboard.VisualCustomization
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyboard
import dev.patrickgold.florisboard.lib.FlorisRect
import kotlin.math.max
import kotlin.math.min

/**
 * Stage 03: the only road between a [TextKeyboard] and its pixels.
 *
 * Both geometry consumers come through here. [frameHeight] answers "how tall is the keyboard", the
 * question `FlorisImeSizing` asks; [solve] plus [applyTo] answers "where does each key go", the
 * question the Compose layout asks. They share [KeyboardGeometryPolicy.buildInput], so the two can
 * no longer drift: there is one description of the keyboard and two frame policies over it.
 *
 * The bridge is pure. It reads the keyboard and a [GeometryPreferences] snapshot, returns values,
 * and touches no Compose state, no `Context`, and no preference store — which is why every case
 * below, including the fallbacks, is reachable from a unit test.
 */
object TextKeyboardGeometryBridge {

    /**
     * The outcome of asking for geometry.
     *
     * A solve either succeeded on the requested input, succeeded on the canonical fallback, or
     * could not be performed at all. [diagnostics] always explains a departure from the first case,
     * and the caller is expected to log it. What never happens is the fourth case: partially
     * applied or silently corrected geometry.
     */
    sealed interface Result {
        val diagnostics: List<String>

        /** Solved as asked. */
        data class Solved(
            val geometry: SolvedGeometry,
            override val diagnostics: List<String> = emptyList(),
        ) : Result

        /**
         * The requested preferences were unsatisfiable; this is the canonical baseline instead.
         *
         * Reached by discarding the user's scales, spacing and gaps and re-solving the same rows.
         * The keyboard is usable and looks like a fresh install rather than like whatever the
         * unsatisfiable input half-produced.
         */
        data class Fallback(
            val geometry: SolvedGeometry,
            override val diagnostics: List<String>,
        ) : Result

        /** Not solvable even canonically — an empty or sentinel keyboard, or a degenerate frame. */
        data class Unavailable(override val diagnostics: List<String>) : Result
    }

    // -- Description -----------------------------------------------------------------------------

    /**
     * Describes [keyboard] as solver rows.
     *
     * Roles come from the keyboard's declared semantics, never from a row's index or from what its
     * keys happen to contain. Widths come from [KeyboardGeometryPolicy], except where a Layout Pack
     * author stated a unit explicitly — authored asymmetry is preserved exactly as written, and an
     * authored key never grows, because growth is a policy decision the author did not make.
     */
    fun describeRows(keyboard: TextKeyboard): List<GeometryRow> {
        val semantics = keyboard.semanticRows
        if (semantics.isEmpty()) return emptyList()
        return semantics.mapIndexed { rowIndex, row ->
            val keys = keyboard.arrangement.getOrNull(rowIndex) ?: emptyArray()
            GeometryRow(
                stableId = row.stableId,
                role = row.role,
                items = keys.mapIndexed { keyIndex, key ->
                    val authored = key.authoredWidthUnits
                    val code = key.computedData.code
                    GeometryItem(
                        stableId = "${row.stableId}#$keyIndex",
                        widthUnits = when {
                            authored != null -> authored.toDouble().coerceAtLeast(0.0)
                            // A key the evaluator hid collapses to nothing rather than leaving a
                            // hole its neighbours have to be told about. Read from the plain
                            // [dev.patrickgold.florisboard.ime.keyboard.Key.isVisibleProjection]
                            // mirror, never from the Compose `isVisible` snapshot state — reading
                            // snapshot state here is what threw the stale-snapshot crash when a
                            // background recomposition wrote keys after the solving pass's snapshot
                            // was taken.
                            !key.isVisibleProjection -> 0.0
                            else -> KeyboardGeometryPolicy.canonicalWidthUnits(row.role, code)
                        },
                        growWeight = if (authored != null) {
                            0.0
                        } else {
                            KeyboardGeometryPolicy.canonicalGrowWeight(row.role, code)
                        },
                        kind = if (key.isStructuralSpacer) GeometryItemKind.SPACER else GeometryItemKind.KEY,
                    )
                },
            )
        }
    }

    /**
     * Resolves structural per-key overrides from [customizationDoc] into pre-solve
     * [GeometryOverrides] keyed by each item's deterministic stable ID (`"${row.stableId}#$keyIndex"`).
     *
     * Visual and touch customizations are intentionally excluded here so they never alter
     * structural row allocation.
     */
    fun buildOverrides(
        keyboard: TextKeyboard,
        customizationDoc: KeyCustomizationDocument,
        profileId: String = "",
        layoutId: String? = null,
    ): GeometryOverrides {
        if (customizationDoc.entries.isEmpty()) return GeometryOverrides()
        val semantics = keyboard.semanticRows
        if (semantics.isEmpty()) return GeometryOverrides()

        val widthMultipliers = mutableMapOf<String, Double>()
        val growWeightDeltas = mutableMapOf<String, Double>()
        val heightMultipliers = mutableMapOf<String, Double>()

        for ((rowIndex, row) in semantics.withIndex()) {
            val keys = keyboard.arrangement.getOrNull(rowIndex) ?: continue
            for ((keyIndex, key) in keys.withIndex()) {
                val itemInstanceId = "${row.stableId}#$keyIndex"
                val custom = KeyCustomizationManager.findCustomization(
                    doc = customizationDoc,
                    profileId = profileId,
                    layoutId = layoutId,
                    rowId = row.stableId,
                    itemInstanceId = itemInstanceId,
                    keyCode = key.computedData.code,
                ) ?: continue
                if (custom.structural.isDefault()) continue
                val structural = custom.structural.sanitized()
                if (structural.widthMultiplier != 1.0f) {
                    widthMultipliers[itemInstanceId] = structural.widthMultiplier.toDouble()
                }
                if (structural.growWeightDelta != 0.0f) {
                    growWeightDeltas[itemInstanceId] = structural.growWeightDelta.toDouble()
                }
                if (structural.heightMultiplier != 1.0f) {
                    heightMultipliers[itemInstanceId] = structural.heightMultiplier.toDouble()
                }
            }
        }

        return GeometryOverrides(
            itemWidthMultiplierByStableId = widthMultipliers,
            itemGrowWeightDeltaByStableId = growWeightDeltas,
            itemHeightMultiplierByStableId = heightMultipliers,
        )
    }

    // -- Solving ---------------------------------------------------------------------------------

    /**
     * Solves [keyboard] under [prefs], falling back to the canonical baseline if it cannot.
     *
     * [framePolicy] is the caller's only degree of freedom: `Intrinsic` decides a frame height from
     * the row base height, `FitToHeight` shares a height that has already been decided.
     */
    fun solve(
        keyboard: TextKeyboard,
        prefs: GeometryPreferences,
        availableWidth: Double,
        framePolicy: FramePolicy,
        orientation: GeometryOrientation = GeometryOrientation.PORTRAIT,
        overrides: GeometryOverrides = GeometryOverrides(),
    ): Result {
        val rows = describeRows(keyboard)
        if (rows.isEmpty()) {
            return Result.Unavailable(listOf("keyboard '${keyboard.mode}' declares no rows"))
        }
        if (!availableWidth.isFinite() || availableWidth <= 0.0) {
            return Result.Unavailable(listOf("available width ${availableWidth}px is not usable"))
        }

        val requested = KeyboardGeometryPolicy.buildInput(
            rows = rows,
            prefs = prefs,
            availableWidth = availableWidth,
            framePolicy = framePolicy,
            orientation = orientation,
            overrides = overrides,
        )
        when (val solution = KeyboardGeometrySolver.solve(requested)) {
            is GeometrySolution.Solved -> return Result.Solved(solution.geometry)
            is GeometrySolution.Unsatisfiable -> {
                val canonical = KeyboardGeometryPolicy.buildInput(
                    rows = rows,
                    prefs = canonicalPreferences(prefs),
                    availableWidth = availableWidth,
                    framePolicy = framePolicy,
                    orientation = orientation,
                )
                return when (val retry = KeyboardGeometrySolver.solve(canonical)) {
                    is GeometrySolution.Solved -> Result.Fallback(
                        geometry = retry.geometry,
                        diagnostics = listOf(
                            "geometry preferences are unsatisfiable, using the canonical baseline",
                        ) + solution.reasons,
                    )
                    is GeometrySolution.Unsatisfiable -> Result.Unavailable(
                        listOf("even the canonical baseline is unsatisfiable") + retry.reasons,
                    )
                }
            }
        }
    }

    /** [prefs] stripped back to the shipped defaults, keeping only the row base height. */
    private fun canonicalPreferences(prefs: GeometryPreferences) =
        GeometryPreferences(rowBaseHeightPx = prefs.rowBaseHeightPx)

    /**
     * The keyboard's intrinsic frame height, or null if it has no solvable geometry.
     *
     * This is the same solve the layout performs, asked a different question — not a parallel
     * arithmetic that has to be kept in step by hand.
     */
    fun frameHeight(
        keyboard: TextKeyboard,
        prefs: GeometryPreferences,
        availableWidth: Double,
        orientation: GeometryOrientation = GeometryOrientation.PORTRAIT,
        overrides: GeometryOverrides = GeometryOverrides(),
    ): Int? {
        val result = solve(
            keyboard = keyboard,
            prefs = prefs,
            availableWidth = availableWidth,
            framePolicy = FramePolicy.Intrinsic(prefs.sanitized().rowBaseHeightPx),
            orientation = orientation,
            overrides = overrides,
        )
        return when (result) {
            is Result.Solved -> result.geometry.frame.height
            is Result.Fallback -> result.geometry.frame.height
            is Result.Unavailable -> null
        }
    }

    // -- Application -----------------------------------------------------------------------------

    /** How much wider than usual [overrides] make the key at [row] and [index]. */
    fun widthMultiplier(keyboard: TextKeyboard, overrides: GeometryOverrides, row: Int, index: Int): Float {
        if (overrides.itemWidthMultiplierByStableId.isEmpty()) return 1f
        val rowId = keyboard.semanticRows.getOrNull(row)?.stableId ?: return 1f
        return overrides.itemWidthMultiplierByStableId["$rowId#$index"]?.toFloat() ?: 1f
    }

    /**
     * Applies the touch and visual layers of [customizationDoc] to bounds that are already in place. For boards that
     * place their own keys; [applyTo] does it for the others.
     */
    fun applyCustomizations(
        keyboard: TextKeyboard,
        customizationDoc: KeyCustomizationDocument,
        profileId: String = "",
        layoutId: String? = null,
        density: Float = 1.0f,
    ) {
        if (customizationDoc.entries.isEmpty()) return
        val safeDensity = if (density.isFinite() && density > 0f) density else 1.0f
        for ((rowIndex, row) in keyboard.semanticRows.withIndex()) {
            val keys = keyboard.arrangement.getOrNull(rowIndex) ?: continue
            for ((keyIndex, key) in keys.withIndex()) {
                val custom = KeyCustomizationManager.findCustomization(
                    doc = customizationDoc, profileId = profileId, layoutId = layoutId, rowId = row.stableId,
                    itemInstanceId = "${row.stableId}#$keyIndex", keyCode = key.computedData.code,
                ) ?: continue
                if (!custom.touch.isDefault()) applyTouchCustomization(key.touchBounds, custom.touch.sanitized(), safeDensity)
                if (!custom.visual.isDefault()) applyVisualCustomization(key.visibleBounds, custom.visual.sanitized(), safeDensity)
            }
        }
    }

    /** Minimum usable extent in pixels after visual or touch customization clamping. */
    private const val MIN_VISIBLE_EXTENT_PX: Float = 1.0f
    private const val MIN_TOUCH_EXTENT_PX: Float = 1.0f
    private const val MIN_TOUCH_SHRINK_RATIO: Float = 0.25f

    /**
     * Writes [geometry] onto [keyboard]'s keys as touch and visible rectangles, then applies
     * layered touch and visual customizations from [customizationDoc] inside their own bounds:
     * - [TouchCustomization] adjusts `key.touchBounds` only, clamped so it never inverts or
     *   collapses below a usable hitbox.
     * - [VisualCustomization] adjusts `key.visibleBounds` only, strictly clamped so it never
     *   inverts (`width >= 1f`, `height >= 1f`) and never modifies `touchBounds`.
     */
    fun applyTo(
        keyboard: TextKeyboard,
        geometry: SolvedGeometry,
        extendTouchBoundariesDownwards: Boolean,
        customizationDoc: KeyCustomizationDocument = KeyCustomizationDocument(),
        profileId: String = "",
        layoutId: String? = null,
        density: Float = 1.0f,
    ) {
        val safeDensity = if (density.isFinite() && density > 0f) density else 1.0f
        val hasCustomizations = customizationDoc.entries.isNotEmpty()
        val lastRowIndex = geometry.rows.lastIndex
        for ((rowIndex, solvedRow) in geometry.rows.withIndex()) {
            val keys = keyboard.arrangement.getOrNull(rowIndex) ?: continue
            val semanticRow = keyboard.semanticRows.getOrNull(rowIndex)
            val rowId = semanticRow?.stableId ?: solvedRow.stableId
            val extendToBottomEdge = extendTouchBoundariesDownwards && rowIndex == lastRowIndex
            for ((keyIndex, solvedItem) in solvedRow.items.withIndex()) {
                val key = keys.getOrNull(keyIndex) ?: continue
                KeyBoundsDerivation.touchBounds(
                    item = solvedItem,
                    rowHeight = solvedRow.bounds.height,
                    extendToBottomEdge = extendToBottomEdge,
                    into = key.touchBounds,
                )
                KeyBoundsDerivation.visibleBounds(
                    item = solvedItem,
                    spacing = solvedRow.declaredSpacing,
                    into = key.visibleBounds,
                )

                if (!hasCustomizations) continue
                val custom = KeyCustomizationManager.findCustomization(
                    doc = customizationDoc,
                    profileId = profileId,
                    layoutId = layoutId,
                    rowId = rowId,
                    itemInstanceId = solvedItem.stableId,
                    keyCode = key.computedData.code,
                ) ?: continue

                if (!custom.touch.isDefault()) {
                    applyTouchCustomization(key.touchBounds, custom.touch.sanitized(), safeDensity)
                }
                if (!custom.visual.isDefault()) {
                    applyVisualCustomization(key.visibleBounds, custom.visual.sanitized(), safeDensity)
                }
            }
        }
    }

    private fun applyTouchCustomization(
        bounds: FlorisRect,
        touch: TouchCustomization,
        density: Float,
    ) {
        val origWidth = bounds.width
        val origHeight = bounds.height
        if (origWidth <= 0f || origHeight <= 0f) return

        val rawDx = touch.touchMarginHorizontalDp * density
        val rawDy = touch.touchMarginVerticalDp * density

        val minWidth = min(origWidth, max(MIN_TOUCH_EXTENT_PX, origWidth * MIN_TOUCH_SHRINK_RATIO))
        val maxShrinkH = ((origWidth - minWidth) / 2f).coerceAtLeast(0f)
        val dx = rawDx.coerceAtLeast(-maxShrinkH)

        val minHeight = min(origHeight, max(MIN_TOUCH_EXTENT_PX, origHeight * MIN_TOUCH_SHRINK_RATIO))
        val maxShrinkV = ((origHeight - minHeight) / 2f).coerceAtLeast(0f)
        val dy = rawDy.coerceAtLeast(-maxShrinkV)

        bounds.left -= dx
        bounds.right += dx
        bounds.top -= dy
        bounds.bottom += dy
    }

    private fun applyVisualCustomization(
        bounds: FlorisRect,
        visual: VisualCustomization,
        density: Float,
    ) {
        if (bounds.width <= 0f || bounds.height <= 0f) return

        if (visual.heightFactor != 1.0f) {
            val delta = bounds.height * (visual.heightFactor - 1.0f)
            bounds.top -= delta / 2f
            bounds.bottom += delta / 2f
        }
        if (visual.widthFactor != 1.0f) {
            val delta = bounds.width * (visual.widthFactor - 1.0f)
            bounds.left -= delta / 2f
            bounds.right += delta / 2f
        }

        val currentWidth = bounds.width
        val currentHeight = bounds.height
        if (currentWidth <= 0f || currentHeight <= 0f) return

        var padLeft = visual.paddingLeft * density
        var padRight = visual.paddingRight * density
        val minWidth = min(currentWidth, MIN_VISIBLE_EXTENT_PX)
        val maxPadH = (currentWidth - minWidth).coerceAtLeast(0f)
        val totalPadH = padLeft + padRight
        if (totalPadH > maxPadH && totalPadH > 0f) {
            val scale = maxPadH / totalPadH
            padLeft *= scale
            padRight *= scale
        }

        var padTop = visual.paddingTop * density
        var padBottom = visual.paddingBottom * density
        val minHeight = min(currentHeight, MIN_VISIBLE_EXTENT_PX)
        val maxPadV = (currentHeight - minHeight).coerceAtLeast(0f)
        val totalPadV = padTop + padBottom
        if (totalPadV > maxPadV && totalPadV > 0f) {
            val scale = maxPadV / totalPadV
            padTop *= scale
            padBottom *= scale
        }

        bounds.left += padLeft
        bounds.right -= padRight
        bounds.top += padTop
        bounds.bottom -= padBottom
    }

    // -- Derived reference -----------------------------------------------------------------------

    /**
     * The reference keycap other UI is sized against — popups, key labels, and the debug overlay.
     *
     * It is a real solved cell rather than an independently guessed rectangle: the first cell of
     * the first alpha row, or of the first row if the surface has no alpha rows. Popup size and
     * anchoring therefore move with the solved geometry instead of drifting from it.
     */
    fun referenceCell(geometry: SolvedGeometry, into: FlorisRect): FlorisRect? {
        val row = geometry.rowsWithRole(SemanticRowRole.ALPHA).firstOrNull()
            ?: geometry.rows.firstOrNull()
            ?: return null
        val item = row.items.firstOrNull() ?: return null
        return KeyBoundsDerivation.visibleBounds(item, row.declaredSpacing, into)
    }
}
