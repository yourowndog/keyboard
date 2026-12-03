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
import dev.patrickgold.florisboard.ime.text.keyboard.ShiftDial

/** The Ctrl and Alt latches, as mirrored from [KeyboardState]. Shift is not a chord modifier here. */
data class ModifierChordState(
    val isCtrlPressed: Boolean = false,
    val isCtrlLocked: Boolean = false,
    val isAltPressed: Boolean = false,
) {
    /** Ctrl is latched or locked: chords fire and the plates show the Ctrl reveal. */
    val isCtrlActive: Boolean
        get() = isCtrlPressed || isCtrlLocked
}

/**
 * The one set of rules for Ctrl and Alt, whichever gesture reaches them.
 *
 * Two gestures turn the same latches:
 * - the Shift dial: hold Shift for Ctrl, keep holding and slide right for Alt or left for Escape;
 * - a Ctrl key, on a board that has one: tap to latch, double tap to lock, tap again to release.
 *
 * A latch is one-shot: the next key that is not a modifier consumes it. A lock survives every chord
 * until Ctrl is tapped again or cancelled.
 */
object ModifierChordPolicy {
    /** A tap of a Ctrl key. */
    fun onCtrlKey(state: ModifierChordState, isDoubleTap: Boolean): ModifierChordState = when {
        state.isCtrlLocked -> state.copy(isCtrlPressed = false, isCtrlLocked = false)
        isDoubleTap -> state.copy(isCtrlPressed = true, isCtrlLocked = true)
        else -> state.copy(isCtrlPressed = !state.isCtrlPressed)
    }

    /**
     * Holding Shift turns the dial. It latches Ctrl, or, when a modifier is already on, drops it, so
     * the same hold both arms and disarms. Alt goes first, because the dial is how Alt got there.
     */
    fun onShiftHold(state: ModifierChordState): ModifierChordState = when {
        state.isAltPressed -> state.copy(isAltPressed = false)
        state.isCtrlActive -> state.copy(isCtrlPressed = false, isCtrlLocked = false)
        else -> state.copy(isCtrlPressed = true)
    }

    /** Sliding the held dial trades Ctrl for Alt, or for a single Escape that the caller sends. */
    internal fun onDialSlide(state: ModifierChordState, choice: ShiftDial.Choice): ModifierChordState = when (choice) {
        ShiftDial.Choice.CTRL -> state
        ShiftDial.Choice.ALT -> state.copy(isCtrlPressed = false, isCtrlLocked = false, isAltPressed = true)
        ShiftDial.Choice.ESC -> state.copy(isCtrlPressed = false, isCtrlLocked = false)
    }

    /** A Ctrl key dragged off or otherwise cancelled. */
    fun onCtrlCancel(state: ModifierChordState): ModifierChordState =
        state.copy(isCtrlPressed = false, isCtrlLocked = false)

    /** Whether releasing [keyCode] spends the latches: every key except the modifiers themselves. */
    fun consumesLatches(keyCode: Int): Boolean = keyCode !in ModifierKeys

    /** The latches after [keyCode] is released. A locked Ctrl stays on across any number of chords. */
    fun afterKeyUp(state: ModifierChordState, keyCode: Int): ModifierChordState {
        if (!consumesLatches(keyCode)) return state
        return state.copy(isCtrlPressed = state.isCtrlLocked, isAltPressed = false)
    }

    // Shift is here because the dial that latched Alt ends with Shift's own release.
    private val ModifierKeys = setOf(KeyCode.SHIFT, KeyCode.CTRL, KeyCode.CTRL_LOCK, KeyCode.ALT, KeyCode.ALT_LOCK)
}
