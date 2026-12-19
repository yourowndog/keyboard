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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BoardLightTest {
    private val w = 1080f
    private val h = 800f
    private val d = 2.75f

    @Test
    fun `shimmer band starts off the board and ends off it`() {
        val half = BoardLight.SHIMMER_HALF_WIDTH_DP * d
        val far = BoardLight.project(w, h)
        val (start, _) = assertNotNull(BoardLight.shimmerBand(0, w, h, d))
        val (end, _) = assertNotNull(BoardLight.shimmerBand(BoardLight.SHIMMER_MS, w, h, d))
        assertEquals(-half, start, 0.01f)
        assertEquals(far + half, end, 0.01f)
        assertNull(BoardLight.shimmerBand(-1, w, h, d))
        assertNull(BoardLight.shimmerBand(BoardLight.SHIMMER_MS + 1, w, h, d))
    }

    @Test
    fun `shimmer band only moves forward`() {
        var last = Float.NEGATIVE_INFINITY
        for (t in 0..BoardLight.SHIMMER_MS step 30) {
            val (centre, _) = assertNotNull(BoardLight.shimmerBand(t, w, h, d))
            assertTrue(centre >= last)
            last = centre
        }
    }

    @Test
    fun `slant axis is a unit vector that project agrees with`() {
        val u = BoardLight.slantAxis()
        assertEquals(1f, u.x * u.x + u.y * u.y, 1e-4f)
        assertEquals(100f, BoardLight.project(u.x * 100f, u.y * 100f), 1e-3f)
    }

    @Test
    fun `pulse ring spreads out and fades to nothing`() {
        val max = 900f
        val (r0, a0) = assertNotNull(BoardLight.pulseRing(0, max))
        assertEquals(0f, r0)
        assertEquals(0f, a0)
        val (rMid, aMid) = assertNotNull(BoardLight.pulseRing(BoardLight.PULSE_MS / 3, max))
        assertTrue(rMid in 0f..max)
        assertTrue(aMid in 0.01f..BoardLight.PULSE_ALPHA)
        val (rEnd, aEnd) = assertNotNull(BoardLight.pulseRing(BoardLight.PULSE_MS, max))
        assertEquals(max, rEnd, 0.01f)
        assertEquals(0f, aEnd, 1e-4f)
        assertNull(BoardLight.pulseRing(BoardLight.PULSE_MS + 1, max))
    }

    @Test
    fun `light is off when nothing has started`() {
        assertTrue(!BoardLight.isLit(0L))
    }
}
