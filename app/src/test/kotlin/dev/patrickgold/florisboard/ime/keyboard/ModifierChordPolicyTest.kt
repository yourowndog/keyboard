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

import dev.patrickgold.florisboard.ime.keyboard.ModifierChordPolicy.afterKeyUp
import dev.patrickgold.florisboard.ime.keyboard.ModifierChordPolicy.onCtrlKey
import dev.patrickgold.florisboard.ime.keyboard.ModifierChordPolicy.onDialSlide
import dev.patrickgold.florisboard.ime.keyboard.ModifierChordPolicy.onShiftHold
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.keyboard.ShiftDial
import kotlin.test.Test
import kotlin.test.assertEquals

class ModifierChordPolicyTest {
    private val idle = ModifierChordState()
    private val latched = ModifierChordState(isCtrlPressed = true)
    private val locked = ModifierChordState(isCtrlPressed = true, isCtrlLocked = true)
    private val alt = ModifierChordState(isAltPressed = true)

    @Test
    fun `holding shift latches ctrl and the next letter spends it`() {
        val held = onShiftHold(idle)
        assertEquals(latched, held)
        assertEquals(idle, afterKeyUp(held, 'c'.code))
    }

    @Test
    fun `holding shift again drops what the dial latched`() {
        assertEquals(idle, onShiftHold(latched))
        assertEquals(idle, onShiftHold(locked))
        assertEquals(idle, onShiftHold(alt))
    }

    @Test
    fun `sliding the held dial trades ctrl for alt or escape`() {
        assertEquals(alt, onDialSlide(latched, ShiftDial.Choice.ALT))
        assertEquals(idle, onDialSlide(latched, ShiftDial.Choice.ESC))
        assertEquals(latched, onDialSlide(latched, ShiftDial.Choice.CTRL))
    }

    @Test
    fun `the release of shift that ends a dial slide keeps the alt latch`() {
        assertEquals(alt, afterKeyUp(alt, KeyCode.SHIFT))
        assertEquals(idle, afterKeyUp(alt, 'b'.code))
    }

    @Test
    fun `ctrl key taps latch, double taps lock, and a tap while locked releases`() {
        assertEquals(latched, onCtrlKey(idle, isDoubleTap = false))
        assertEquals(idle, onCtrlKey(latched, isDoubleTap = false))
        assertEquals(locked, onCtrlKey(latched, isDoubleTap = true))
        assertEquals(idle, onCtrlKey(locked, isDoubleTap = true))
    }

    @Test
    fun `a lock survives any number of chords and non letter keys`() {
        var state = locked
        for (code in listOf('a'.code, 'c'.code, KeyCode.ARROW_LEFT, 'v'.code)) {
            state = afterKeyUp(state, code)
        }
        assertEquals(locked, state)
    }

    @Test
    fun `a chord spends alt but not a ctrl lock`() {
        val lockedWithAlt = locked.copy(isAltPressed = true)
        assertEquals(locked, afterKeyUp(lockedWithAlt, 'x'.code))
    }

    @Test
    fun `modifier keys never spend the latches`() {
        for (code in listOf(KeyCode.SHIFT, KeyCode.CTRL, KeyCode.CTRL_LOCK, KeyCode.ALT, KeyCode.ALT_LOCK)) {
            assertEquals(latched, afterKeyUp(latched, code))
        }
    }
}
