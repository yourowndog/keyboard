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

package dev.patrickgold.florisboard.ime.text.keyboard

import dev.patrickgold.florisboard.ime.text.key.KeyCode

/**
 * The five-row board's cursor joystick ([KeyCode.CURSOR_JOYSTICK]), which replaces the arrow keys.
 *
 * Dragging it works like a small trackpad: sideways moves one character per swipe unit, the same
 * rate as dragging the space bar, and up or down moves one line per [UNITS_PER_LINE] units, so a
 * slightly diagonal drag does not also jump lines. A tap with no drag goes to the start of the line
 * on the left half and the end of the line on the right half, which is where Home and End were.
 */
internal object CursorJoystick {
    /** Vertical swipe units per line moved. Lines are bigger jumps than characters. */
    const val UNITS_PER_LINE = 3

    /**
     * Splits [accumulatedUnits] of vertical drag into whole lines to move now (negative is up) and
     * the units carried to the next move.
     */
    fun lines(accumulatedUnits: Int): Pair<Int, Int> {
        val lines = accumulatedUnits / UNITS_PER_LINE
        return lines to accumulatedUnits - lines * UNITS_PER_LINE
    }

    /** What a tap at [x] on a joystick spanning [left] to [right] does. */
    fun tapCode(x: Float, left: Float, right: Float): Int =
        if (x < (left + right) / 2f) KeyCode.MOVE_START_OF_LINE else KeyCode.MOVE_END_OF_LINE
}
