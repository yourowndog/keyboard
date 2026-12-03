/*
 * Copyright (C) 2026 The OmniBoard Contributors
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

import dev.patrickgold.florisboard.ime.keyboard.SemanticRowRole
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyboard
import kotlin.math.abs

/**
 * Responsive width breakpoints for validating solved keyboard geometry across device form factors.
 *
 * Breakpoints classify the available frame width in density-independent pixels (dp) without
 * defining a second layout authority: layouts continue to come from `ProfileLayouts` and layout
 * JSON assets, while [ProfileGeometryConstraints] verifies that the solved output satisfies
 * usability and symmetry invariants at each breakpoint.
 */
enum class GeometryBreakpoint(
    val minWidthDp: Double,
    val maxWidthDp: Double,
) {
    /** Very narrow screens, split-screen windows, or narrow one-handed mode (< 360dp). */
    NARROW_COMPACT(0.0, 359.999),

    /** Standard phone portrait (360dp..599dp). */
    STANDARD_PHONE(360.0, 599.999),

    /** Phone landscape or compact foldable cover/outer display (600dp..839dp). */
    LANDSCAPE_MEDIUM(600.0, 839.999),

    /** Foldable inner display or tablet (>= 840dp). */
    WIDE_FOLDABLE(840.0, Double.MAX_VALUE);

    companion object {
        fun forWidthDp(widthDp: Double): GeometryBreakpoint = when {
            widthDp < STANDARD_PHONE.minWidthDp -> NARROW_COMPACT
            widthDp < LANDSCAPE_MEDIUM.minWidthDp -> STANDARD_PHONE
            widthDp < WIDE_FOLDABLE.minWidthDp -> LANDSCAPE_MEDIUM
            else -> WIDE_FOLDABLE
        }
    }
}

/**
 * Responsive geometry constraint budget for a given [GeometryBreakpoint] and orientation.
 */
data class ProfileConstraintBudget(
    val breakpoint: GeometryBreakpoint,
    val minAlphaKeyWidthDp: Double,
    val minKeyHeightDp: Double,
    val minSpacebarWidthShare: Double,
    val maxShiftDeleteAsymmetryPx: Int = 1,
)

/**
 * A concrete violation detected when validating a [SolvedGeometry] against a
 * [ProfileConstraintBudget].
 */
sealed interface ConstraintViolation {
    val rowId: String

    data class AlphaWidthBelowFloor(
        override val rowId: String,
        val itemId: String,
        val actualWidthDp: Double,
        val minWidthDp: Double,
    ) : ConstraintViolation

    data class KeyHeightBelowFloor(
        override val rowId: String,
        val actualHeightDp: Double,
        val minHeightDp: Double,
    ) : ConstraintViolation

    data class ShiftDeleteAsymmetry(
        override val rowId: String,
        val shiftWidthPx: Int,
        val deleteWidthPx: Int,
        val maxAllowedDeltaPx: Int,
    ) : ConstraintViolation

    data class SpacebarShareBelowMinimum(
        override val rowId: String,
        val actualShare: Double,
        val minShare: Double,
    ) : ConstraintViolation

    data class ItemOutOfBounds(
        override val rowId: String,
        val itemId: String,
    ) : ConstraintViolation

    data class OverlappingItems(
        override val rowId: String,
        val firstItemId: String,
        val secondItemId: String,
    ) : ConstraintViolation
}

/**
 * Result of validating a [SolvedGeometry] against [ProfileGeometryConstraints].
 */
data class ConstraintEvaluation(
    val breakpoint: GeometryBreakpoint,
    val budget: ProfileConstraintBudget,
    val violations: List<ConstraintViolation>,
) {
    val isSatisfied: Boolean get() = violations.isEmpty()
}

/**
 * Stage 08: Pure responsive geometry constraint checker over actual [SolvedGeometry] produced by
 * [KeyboardGeometryPolicy] and [KeyboardGeometrySolver].
 *
 * This object intentionally owns **only** constraint budgets and verification — never hardcoded
 * key arrangements — so `ProfileLayouts` and bundled/pack layout assets remain the single layout
 * authority.
 */
object ProfileGeometryConstraints {

    private const val EPSILON: Double = 0.01

    /**
     * Returns the canonical constraint budget for [breakpoint] and [orientation].
     */
    fun budgetFor(
        breakpoint: GeometryBreakpoint,
        orientation: GeometryOrientation = GeometryOrientation.PORTRAIT,
    ): ProfileConstraintBudget {
        val landscapeHeightFloor = 32.0
        return when (breakpoint) {
            GeometryBreakpoint.NARROW_COMPACT -> ProfileConstraintBudget(
                breakpoint = breakpoint,
                minAlphaKeyWidthDp = 24.0,
                minKeyHeightDp = if (orientation == GeometryOrientation.LANDSCAPE) landscapeHeightFloor else 36.0,
                minSpacebarWidthShare = 0.30,
                maxShiftDeleteAsymmetryPx = 1,
            )
            GeometryBreakpoint.STANDARD_PHONE -> ProfileConstraintBudget(
                breakpoint = breakpoint,
                minAlphaKeyWidthDp = 32.0,
                minKeyHeightDp = if (orientation == GeometryOrientation.LANDSCAPE) landscapeHeightFloor else 38.0,
                minSpacebarWidthShare = 0.35,
                maxShiftDeleteAsymmetryPx = 1,
            )
            GeometryBreakpoint.LANDSCAPE_MEDIUM -> ProfileConstraintBudget(
                breakpoint = breakpoint,
                minAlphaKeyWidthDp = 44.0,
                minKeyHeightDp = landscapeHeightFloor,
                minSpacebarWidthShare = 0.35,
                maxShiftDeleteAsymmetryPx = 1,
            )
            GeometryBreakpoint.WIDE_FOLDABLE -> ProfileConstraintBudget(
                breakpoint = breakpoint,
                minAlphaKeyWidthDp = 52.0,
                minKeyHeightDp = if (orientation == GeometryOrientation.LANDSCAPE) 36.0 else 40.0,
                minSpacebarWidthShare = 0.35,
                maxShiftDeleteAsymmetryPx = 1,
            )
        }
    }

    /**
     * Convenience lookup selecting the breakpoint and budget for [widthDp] and [orientation].
     */
    fun budgetForWidthDp(
        widthDp: Double,
        orientation: GeometryOrientation = GeometryOrientation.PORTRAIT,
    ): ProfileConstraintBudget = budgetFor(GeometryBreakpoint.forWidthDp(widthDp), orientation)

    /**
     * Evaluates a solved [geometry] against the responsive constraint budget for its width and
     * orientation, inspecting real key codes from [keyboard].
     */
    fun evaluate(
        keyboard: TextKeyboard,
        geometry: SolvedGeometry,
        density: Double = 1.0,
        budget: ProfileConstraintBudget = budgetForWidthDp(
            widthDp = geometry.frame.width / safeDensity(density),
            orientation = geometry.orientation,
        ),
    ): ConstraintEvaluation {
        val keyCodesByRow = keyboard.arrangement.map { row ->
            row.map { it.computedData.code }
        }
        return evaluateSolved(
            geometry = geometry,
            keyCodesByRow = keyCodesByRow,
            density = density,
            budget = budget,
        )
    }

    /**
     * Pure evaluator operating directly on [SolvedGeometry] and parallel [keyCodesByRow].
     */
    fun evaluateSolved(
        geometry: SolvedGeometry,
        keyCodesByRow: List<List<Int>>,
        density: Double = 1.0,
        budget: ProfileConstraintBudget = budgetForWidthDp(
            widthDp = geometry.frame.width / safeDensity(density),
            orientation = geometry.orientation,
        ),
    ): ConstraintEvaluation {
        val d = safeDensity(density)
        val violations = mutableListOf<ConstraintViolation>()

        for ((rowIndex, row) in geometry.rows.withIndex()) {
            val rowCodes = keyCodesByRow.getOrNull(rowIndex).orEmpty()

            // 1. Structural containment and non-overlap invariants across every row
            for (i in row.items.indices) {
                val item = row.items[i]
                if (!item.bounds.isContainedBy(row.bounds) || !row.bounds.isContainedBy(geometry.frame)) {
                    violations += ConstraintViolation.ItemOutOfBounds(row.stableId, item.stableId)
                }
                if (i > 0) {
                    val prev = row.items[i - 1]
                    if (prev.bounds.overlaps(item.bounds)) {
                        violations += ConstraintViolation.OverlappingItems(
                            rowId = row.stableId,
                            firstItemId = prev.stableId,
                            secondItemId = item.stableId,
                        )
                    }
                }
            }

            // 2. Key height floor on primary typing rows (ALPHA and PRIMARY_ACTION)
            if (row.role == SemanticRowRole.ALPHA || row.role == SemanticRowRole.PRIMARY_ACTION) {
                val heightDp = row.bounds.height / d
                if (heightDp + EPSILON < budget.minKeyHeightDp) {
                    violations += ConstraintViolation.KeyHeightBelowFloor(
                        rowId = row.stableId,
                        actualHeightDp = heightDp,
                        minHeightDp = budget.minKeyHeightDp,
                    )
                }
            }

            // 3. Alpha width floor & Shift/Delete symmetry on ALPHA rows
            if (row.role == SemanticRowRole.ALPHA) {
                var shiftItem: SolvedItem? = null
                var deleteItem: SolvedItem? = null

                for ((itemIndex, item) in row.items.withIndex()) {
                    if (item.kind == GeometryItemKind.SPACER || item.bounds.width <= 0) continue
                    val widthDp = item.bounds.width / d
                    if (widthDp + EPSILON < budget.minAlphaKeyWidthDp) {
                        violations += ConstraintViolation.AlphaWidthBelowFloor(
                            rowId = row.stableId,
                            itemId = item.stableId,
                            actualWidthDp = widthDp,
                            minWidthDp = budget.minAlphaKeyWidthDp,
                        )
                    }
                    when (rowCodes.getOrNull(itemIndex)) {
                        KeyCode.SHIFT -> if (shiftItem == null) shiftItem = item
                        KeyCode.DELETE, KeyCode.FORWARD_DELETE -> if (deleteItem == null) deleteItem = item
                    }
                }

                if (shiftItem != null && deleteItem != null) {
                    val delta = abs(shiftItem.bounds.width - deleteItem.bounds.width)
                    if (delta > budget.maxShiftDeleteAsymmetryPx) {
                        violations += ConstraintViolation.ShiftDeleteAsymmetry(
                            rowId = row.stableId,
                            shiftWidthPx = shiftItem.bounds.width,
                            deleteWidthPx = deleteItem.bounds.width,
                            maxAllowedDeltaPx = budget.maxShiftDeleteAsymmetryPx,
                        )
                    }
                }
            }

            // 4. Minimum spacebar share on PRIMARY_ACTION rows
            if (row.role == SemanticRowRole.PRIMARY_ACTION && row.bounds.width > 0) {
                val spaceIndex = rowCodes.indexOfFirst {
                    it == KeyCode.SPACE || it == KeyCode.CJK_SPACE
                }
                val spaceItem = row.items.getOrNull(spaceIndex)
                if (spaceItem != null) {
                    val share = spaceItem.bounds.width.toDouble() / row.bounds.width.toDouble()
                    if (share + EPSILON < budget.minSpacebarWidthShare) {
                        violations += ConstraintViolation.SpacebarShareBelowMinimum(
                            rowId = row.stableId,
                            actualShare = share,
                            minShare = budget.minSpacebarWidthShare,
                        )
                    }
                }
            }
        }

        return ConstraintEvaluation(
            breakpoint = budget.breakpoint,
            budget = budget,
            violations = violations,
        )
    }

    private fun safeDensity(density: Double): Double =
        if (density.isFinite() && density > 0.0) density else 1.0
}
