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

package dev.patrickgold.florisboard.ime.theme.lcars

import dev.patrickgold.florisboard.ime.theme.lcars.BoardMotion.Phase
import dev.patrickgold.florisboard.ime.theme.lcars.BoardMotion.Sweep
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BoardMotionTest {
    @Test
    fun aKeyIsDarkThenLitForOneBeatThenSettled() {
        assertEquals(Phase.DARK, BoardMotion.phaseAt(reachMs = 100, elapsedMs = 99))
        assertEquals(Phase.LIT, BoardMotion.phaseAt(reachMs = 100, elapsedMs = 100))
        assertEquals(Phase.LIT, BoardMotion.phaseAt(reachMs = 100, elapsedMs = 100 + BoardMotion.LIT_MS - 1))
        assertEquals(Phase.SETTLED, BoardMotion.phaseAt(reachMs = 100, elapsedMs = 100 + BoardMotion.LIT_MS))
    }

    @Test
    fun openingSweepRunsDownTheRowsInAboutHalfASecond() {
        val firstKey = BoardMotion.reachMs(Sweep.OPEN, xDp = 0f, yDp = 0f)
        val lastKey = BoardMotion.reachMs(Sweep.OPEN, xDp = 400f, yDp = 300f)
        assertEquals(0L, firstKey)
        assertTrue(lastKey + BoardMotion.LIT_MS in 400L..600L, "last key settles at ${lastKey + BoardMotion.LIT_MS}")
        // A whole row is passed before the next row starts lighting.
        assertTrue(BoardMotion.reachMs(Sweep.OPEN, 400f, 0f) < BoardMotion.reachMs(Sweep.OPEN, 0f, 100f))
        assertTrue(lastKey + BoardMotion.LIT_MS < BoardMotion.SWEEP_MAX_MS)
    }

    @Test
    fun profileSweepRunsAcrossTheBoard() {
        val left = BoardMotion.reachMs(Sweep.PROFILE, 0f, 100f)
        val right = BoardMotion.reachMs(Sweep.PROFILE, 400f, 0f)
        assertTrue(left < right)
        assertTrue(right + BoardMotion.LIT_MS < BoardMotion.SWEEP_MAX_MS)
    }

    @Test
    fun rhythmClimbsFasterForQuickBurstsAndCapsAtTheRun() {
        assertEquals(1.6f, BoardMotion.nextRhythm(0f, sinceLastMs = 100))
        assertEquals(0.8f, BoardMotion.nextRhythm(0f, sinceLastMs = 1000))
        assertEquals(BoardMotion.RHYTHM_MAX, BoardMotion.nextRhythm(7.5f, sinceLastMs = 100))
    }
}
