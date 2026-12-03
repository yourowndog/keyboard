/*
 * Copyright (C) 2026 The OmniBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.patrickgold.florisboard.ime.keyboard

import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.keyboard.CtrlReveal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModifierChordPolicyTest {

    @Test
    fun `single Ctrl tap latches and slow second tap toggles off`() {
        val idle = ModifierChordState()
        val latched = ModifierChordPolicy.onCtrlDown(idle, nowMs = 1_000L, lastCtrlUpMs = null, doubleTapTimeoutMs = 300L)
        assertTrue(latched.isCtrlPressed)
        assertFalse(latched.isCtrlLocked)
        assertTrue(latched.isCtrlActive)

        val afterUp = ModifierChordPolicy.onCtrlUp(latched)
        assertTrue(afterUp.isCtrlPressed, "default Ctrl up preserves one-shot latch")
        assertFalse(afterUp.isCtrlLocked)

        // Slow second tap beyond doubleTapTimeoutMs toggles off instead of locking
        val toggledOff = ModifierChordPolicy.onCtrlDown(
            afterUp,
            nowMs = 1_500L,
            lastCtrlUpMs = 1_050L,
            doubleTapTimeoutMs = 300L,
        )
        assertFalse(toggledOff.isCtrlPressed)
        assertFalse(toggledOff.isCtrlLocked)
        assertFalse(toggledOff.isCtrlActive)
    }

    @Test
    fun `double tap Ctrl within timeout locks and subsequent tap unlocks`() {
        val firstDown = ModifierChordPolicy.onCtrlDown(ModifierChordState(), nowMs = 1_000L, lastCtrlUpMs = null)
        val firstUp = ModifierChordPolicy.onCtrlUp(firstDown)

        // Second tap within 300ms locks Ctrl
        val locked = ModifierChordPolicy.onCtrlDown(
            firstUp,
            nowMs = 1_250L,
            lastCtrlUpMs = 1_050L,
            doubleTapTimeoutMs = 300L,
        )
        assertTrue(locked.isCtrlPressed)
        assertTrue(locked.isCtrlLocked)

        val afterSecondUp = ModifierChordPolicy.onCtrlUp(locked)
        assertTrue(afterSecondUp.isCtrlPressed)
        assertTrue(afterSecondUp.isCtrlLocked)

        // Tapping Ctrl again while locked unlocks even if rapid
        val unlocked = ModifierChordPolicy.onCtrlDown(
            afterSecondUp,
            nowMs = 1_300L,
            lastCtrlUpMs = 1_260L,
            doubleTapTimeoutMs = 300L,
        )
        assertFalse(unlocked.isCtrlPressed)
        assertFalse(unlocked.isCtrlLocked)
    }

    @Test
    fun `onCtrlUp clears press when released without lock in hold mode or after held chord`() {
        val latched = ModifierChordState(isCtrlPressed = true, isCtrlLocked = false)
        assertTrue(ModifierChordPolicy.onCtrlUp(latched, preserveLatch = true).isCtrlPressed)
        assertFalse(ModifierChordPolicy.onCtrlUp(latched, preserveLatch = false).isCtrlPressed)
        assertFalse(ModifierChordPolicy.onCtrlUp(latched, preserveLatch = true, consumedWhileHeld = true).isCtrlPressed)

        val locked = ModifierChordState(isCtrlPressed = true, isCtrlLocked = true)
        val lockedAfterHoldUp = ModifierChordPolicy.onCtrlUp(locked, preserveLatch = false, consumedWhileHeld = true)
        assertTrue(lockedAfterHoldUp.isCtrlPressed)
        assertTrue(lockedAfterHoldUp.isCtrlLocked)
    }

    @Test
    fun `onCtrlCancel clears both press and lock while preserving Alt and Shift lock`() {
        val state = ModifierChordState(
            isCtrlPressed = true,
            isCtrlLocked = true,
            isAltPressed = true,
            isShiftLocked = true,
        )
        val cancelled = ModifierChordPolicy.onCtrlCancel(state)
        assertFalse(cancelled.isCtrlPressed)
        assertFalse(cancelled.isCtrlLocked)
        assertTrue(cancelled.isAltPressed)
        assertTrue(cancelled.isShiftLocked)
    }

    @Test
    fun `afterChordedKeyUp preserves isCtrlPressed when Ctrl is locked (live bug regression)`() {
        val locked = ModifierChordState(
            isCtrlPressed = true,
            isCtrlLocked = true,
            isAltPressed = false,
            isShiftLocked = true,
        )

        // Multiple consecutive chords (e.g. Ctrl+A, Ctrl+C, Ctrl+V) must keep Ctrl locked & pressed
        val afterFirst = ModifierChordPolicy.afterChordedKeyUp(locked)
        assertTrue(afterFirst.isCtrlPressed, "locked Ctrl must NOT clear isCtrlPressed after a chorded key")
        assertTrue(afterFirst.isCtrlLocked)
        assertTrue(afterFirst.isShiftLocked)

        val afterSecond = ModifierChordPolicy.afterKeyUp(afterFirst, 'c'.code)
        assertTrue(afterSecond.isCtrlPressed)
        assertTrue(afterSecond.isCtrlLocked)
    }

    @Test
    fun `afterChordedKeyUp consumes one-shot Ctrl and Alt latches`() {
        val oneShot = ModifierChordState(
            isCtrlPressed = true,
            isCtrlLocked = false,
            isAltPressed = true,
            isShiftLocked = true,
        )
        val after = ModifierChordPolicy.afterChordedKeyUp(oneShot)
        assertFalse(after.isCtrlPressed)
        assertFalse(after.isCtrlLocked)
        assertFalse(after.isAltPressed)
        assertTrue(after.isShiftLocked, "Shift lock is independent of Ctrl/Alt chords")

        // When Ctrl is locked AND Alt is one-shot latched, Ctrl+Alt+key consumes Alt only
        val ctrlLockedPlusAlt = ModifierChordState(isCtrlPressed = true, isCtrlLocked = true, isAltPressed = true)
        val afterCombo = ModifierChordPolicy.afterChordedKeyUp(ctrlLockedPlusAlt)
        assertTrue(afterCombo.isCtrlPressed)
        assertTrue(afterCombo.isCtrlLocked)
        assertFalse(afterCombo.isAltPressed)
    }

    @Test
    fun `afterKeyUp excludes Shift release from consuming Alt dial-slide latch and excludes Ctrl own release`() {
        val altLatched = ModifierChordState(isAltPressed = true)
        assertFalse(ModifierChordPolicy.shouldConsumeAltForKey(altLatched, KeyCode.SHIFT))
        assertTrue(ModifierChordPolicy.afterKeyUp(altLatched, KeyCode.SHIFT).isAltPressed)
        assertTrue(ModifierChordPolicy.afterKeyUp(altLatched, KeyCode.CTRL).isAltPressed)
        assertFalse(ModifierChordPolicy.afterKeyUp(altLatched, 'b'.code).isAltPressed)

        val ctrlLatched = ModifierChordState(isCtrlPressed = true)
        assertFalse(ModifierChordPolicy.shouldConsumeCtrlForKey(ctrlLatched, KeyCode.CTRL))
        assertTrue(ModifierChordPolicy.afterKeyUp(ctrlLatched, KeyCode.CTRL).isCtrlPressed)
        assertFalse(ModifierChordPolicy.afterKeyUp(ctrlLatched, 'c'.code).isCtrlPressed)
    }

    @Test
    fun `CtrlReveal plate labels remain consistent with chord keys`() {
        assertEquals("ALL", CtrlReveal.plateLabel('a'.code))
        assertEquals("COPY", CtrlReveal.plateLabel('C'.code))
        assertEquals("CUT", CtrlReveal.plateLabel('x'.code))
        assertEquals("PASTE", CtrlReveal.plateLabel('v'.code))
        assertEquals("UNDO", CtrlReveal.plateLabel('z'.code))
        assertNull(CtrlReveal.plateLabel('q'.code))
        assertTrue(CtrlReveal.shiftHoldLatchesCtrl(sequenceOf('a'.code, KeyCode.SHIFT)))
        assertFalse(CtrlReveal.shiftHoldLatchesCtrl(sequenceOf('a'.code, KeyCode.CTRL)))
    }
}
