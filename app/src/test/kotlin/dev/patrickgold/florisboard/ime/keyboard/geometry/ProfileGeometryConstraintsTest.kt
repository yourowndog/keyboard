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
import dev.patrickgold.florisboard.ime.text.key.KeyType
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyboard
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Stage 08: verifies responsive geometry constraint budgets against real solved layouts across
 * phone, narrow/compact, landscape, and wide/foldable breakpoints without introducing a second
 * hardcoded layout authority.
 */
class ProfileGeometryConstraintsTest {

    /**
     * Text-profile QWERTY arrangement mirroring shipped `qwerty_text.json` + `characters_mod/default.json`:
     * 10 letters / 9 letters / Shift + 7 letters + Delete / Tab + , + Space + . + Enter.
     */
    private fun textProfileQwerty(): TextKeyboard = GeometryFixtures.keyboard(
        rows = listOf(
            "qwertyuiop".map { GeometryFixtures.key(it.code, isHintable = true) }.toTypedArray(),
            "asdfghjkl".map { GeometryFixtures.key(it.code, isHintable = true) }.toTypedArray(),
            (
                listOf(GeometryFixtures.key(KeyCode.SHIFT, isHintable = false, type = KeyType.MODIFIER)) +
                    "zxcvbnm".map { GeometryFixtures.key(it.code, isHintable = true) } +
                    listOf(GeometryFixtures.key(KeyCode.DELETE, isHintable = false, type = KeyType.ENTER_EDITING))
                ).toTypedArray(),
            GeometryFixtures.primaryActionRow(),
        ),
        roles = listOf(
            SemanticRowRole.ALPHA,
            SemanticRowRole.ALPHA,
            SemanticRowRole.ALPHA,
            SemanticRowRole.PRIMARY_ACTION,
        ),
    )

    @Test
    fun `breakpoints classify narrow, standard phone, landscape, and foldable widths accurately`() {
        assertEquals(GeometryBreakpoint.NARROW_COMPACT, GeometryBreakpoint.forWidthDp(300.0))
        assertEquals(GeometryBreakpoint.NARROW_COMPACT, GeometryBreakpoint.forWidthDp(359.0))
        assertEquals(GeometryBreakpoint.STANDARD_PHONE, GeometryBreakpoint.forWidthDp(360.0))
        assertEquals(GeometryBreakpoint.STANDARD_PHONE, GeometryBreakpoint.forWidthDp(412.0))
        assertEquals(GeometryBreakpoint.LANDSCAPE_MEDIUM, GeometryBreakpoint.forWidthDp(600.0))
        assertEquals(GeometryBreakpoint.LANDSCAPE_MEDIUM, GeometryBreakpoint.forWidthDp(720.0))
        assertEquals(GeometryBreakpoint.WIDE_FOLDABLE, GeometryBreakpoint.forWidthDp(840.0))
        assertEquals(GeometryBreakpoint.WIDE_FOLDABLE, GeometryBreakpoint.forWidthDp(1024.0))
    }

    @Test
    fun `solved text profile layout satisfies all constraints across every responsive breakpoint`() {
        data class Viewport(
            val widthDp: Double,
            val density: Double,
            val rowBaseHeightDp: Double,
            val orientation: GeometryOrientation,
            val expectedBreakpoint: GeometryBreakpoint,
        )

        val viewports = listOf(
            Viewport(320.0, 2.0, 50.0, GeometryOrientation.PORTRAIT, GeometryBreakpoint.NARROW_COMPACT),
            Viewport(360.0, 3.0, 54.0, GeometryOrientation.PORTRAIT, GeometryBreakpoint.STANDARD_PHONE),
            Viewport(412.0, 2.625, 56.0, GeometryOrientation.PORTRAIT, GeometryBreakpoint.STANDARD_PHONE),
            Viewport(720.0, 2.625, 42.0, GeometryOrientation.LANDSCAPE, GeometryBreakpoint.LANDSCAPE_MEDIUM),
            Viewport(880.0, 2.5, 58.0, GeometryOrientation.PORTRAIT, GeometryBreakpoint.WIDE_FOLDABLE),
            Viewport(1024.0, 2.0, 56.0, GeometryOrientation.LANDSCAPE, GeometryBreakpoint.WIDE_FOLDABLE),
        )

        val keyboard = textProfileQwerty()
        for (vp in viewports) {
            val prefs = GeometryPreferences(
                rowBaseHeightPx = vp.rowBaseHeightDp * vp.density,
                keySpacingHorizontalPx = 2.0 * vp.density,
                keySpacingVerticalPx = 2.0 * vp.density,
            )
            val result = TextKeyboardGeometryBridge.solve(
                keyboard = keyboard,
                prefs = prefs,
                availableWidth = vp.widthDp * vp.density,
                framePolicy = FramePolicy.Intrinsic(prefs.rowBaseHeightPx),
                orientation = vp.orientation,
            )
            assertTrue(result is TextKeyboardGeometryBridge.Result.Solved, "expected Solved for $vp, got $result")
            val solved = result as TextKeyboardGeometryBridge.Result.Solved

            val evaluation = ProfileGeometryConstraints.evaluate(
                keyboard = keyboard,
                geometry = solved.geometry,
                density = vp.density,
            )
            assertEquals(vp.expectedBreakpoint, evaluation.breakpoint, "wrong breakpoint for $vp")
            assertTrue(
                evaluation.isSatisfied,
                "expected zero constraint violations for $vp, got ${evaluation.violations}",
            )
        }
    }

    @Test
    fun `coding and number-row layouts also satisfy responsive geometry constraints`() {
        val keyboards = listOf(
            GeometryFixtures.defaultCoding(),
            GeometryFixtures.codingWithNumberExtension(),
            GeometryFixtures.codingUtilitiesHidden(),
        )
        val density = 2.625
        val prefs = GeometryPreferences(rowBaseHeightPx = 54.0 * density)

        for (keyboard in keyboards) {
            val result = TextKeyboardGeometryBridge.solve(
                keyboard = keyboard,
                prefs = prefs,
                availableWidth = 412.0 * density,
                framePolicy = FramePolicy.Intrinsic(prefs.rowBaseHeightPx),
            ) as TextKeyboardGeometryBridge.Result.Solved

            val evaluation = ProfileGeometryConstraints.evaluate(
                keyboard = keyboard,
                geometry = result.geometry,
                density = density,
            )
            assertTrue(evaluation.isSatisfied, "unexpected violations: ${evaluation.violations}")
        }
    }

    @Test
    fun `alpha key width below floor is flagged as a violation`() {
        val keyboard = textProfileQwerty()
        val density = 2.0
        val prefs = GeometryPreferences(
            rowBaseHeightPx = 54.0 * density,
            alphaKeyWidthPercent = 50,
        )
        val result = TextKeyboardGeometryBridge.solve(
            keyboard = keyboard,
            prefs = prefs,
            availableWidth = 400.0 * density,
            framePolicy = FramePolicy.Intrinsic(prefs.rowBaseHeightPx),
        ) as TextKeyboardGeometryBridge.Result.Solved

        val evaluation = ProfileGeometryConstraints.evaluate(
            keyboard = keyboard,
            geometry = result.geometry,
            density = density,
        )
        assertFalse(evaluation.isSatisfied)
        assertTrue(evaluation.violations.any { it is ConstraintViolation.AlphaWidthBelowFloor })
    }

    @Test
    fun `asymmetric Shift and Delete widths are flagged as a violation`() {
        val keyboard = textProfileQwerty()
        val density = 2.0
        val prefs = GeometryPreferences(rowBaseHeightPx = 54.0 * density)

        // Widen Shift (alpha:2#0) without widening Delete (alpha:2#8)
        val overrides = GeometryOverrides(
            itemWidthMultiplierByStableId = mapOf("alpha:2#0" to 1.6),
        )
        val result = TextKeyboardGeometryBridge.solve(
            keyboard = keyboard,
            prefs = prefs,
            availableWidth = 412.0 * density,
            framePolicy = FramePolicy.Intrinsic(prefs.rowBaseHeightPx),
            overrides = overrides,
        ) as TextKeyboardGeometryBridge.Result.Solved

        val evaluation = ProfileGeometryConstraints.evaluate(
            keyboard = keyboard,
            geometry = result.geometry,
            density = density,
        )
        assertFalse(evaluation.isSatisfied)
        val asymmetry = evaluation.violations.filterIsInstance<ConstraintViolation.ShiftDeleteAsymmetry>()
        assertEquals(1, asymmetry.size)
        assertTrue(asymmetry.first().shiftWidthPx > asymmetry.first().deleteWidthPx)
    }

    @Test
    fun `collapsed spacebar share is flagged as a violation`() {
        val keyboard = textProfileQwerty()
        val density = 2.0
        val prefs = GeometryPreferences(rowBaseHeightPx = 54.0 * density)

        // Remove Space's grow weight so it stays at 1.0u (10% of row, well below 35% floor)
        val overrides = GeometryOverrides(
            itemGrowWeightDeltaByStableId = mapOf("primary_action#2" to -1.0),
        )
        val result = TextKeyboardGeometryBridge.solve(
            keyboard = keyboard,
            prefs = prefs,
            availableWidth = 412.0 * density,
            framePolicy = FramePolicy.Intrinsic(prefs.rowBaseHeightPx),
            overrides = overrides,
        ) as TextKeyboardGeometryBridge.Result.Solved

        val evaluation = ProfileGeometryConstraints.evaluate(
            keyboard = keyboard,
            geometry = result.geometry,
            density = density,
        )
        assertFalse(evaluation.isSatisfied)
        assertTrue(evaluation.violations.any { it is ConstraintViolation.SpacebarShareBelowMinimum })
    }

    @Test
    fun `key height below floor is flagged as a violation`() {
        val keyboard = textProfileQwerty()
        val density = 2.0
        val prefs = GeometryPreferences(rowBaseHeightPx = 24.0 * density)

        val result = TextKeyboardGeometryBridge.solve(
            keyboard = keyboard,
            prefs = prefs,
            availableWidth = 412.0 * density,
            framePolicy = FramePolicy.Intrinsic(prefs.rowBaseHeightPx),
        ) as TextKeyboardGeometryBridge.Result.Solved

        val evaluation = ProfileGeometryConstraints.evaluate(
            keyboard = keyboard,
            geometry = result.geometry,
            density = density,
        )
        assertFalse(evaluation.isSatisfied)
        assertTrue(evaluation.violations.any { it is ConstraintViolation.KeyHeightBelowFloor })
    }
}
