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

import androidx.compose.ui.graphics.Color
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
        val (r0, a0) = assertNotNull(BoardLight.ringAt(0, BoardLight.PULSE_MS, max, BoardLight.PULSE_ALPHA))
        assertEquals(0f, r0)
        assertEquals(0f, a0)
        val (rMid, aMid) = assertNotNull(BoardLight.ringAt(BoardLight.PULSE_MS / 3, BoardLight.PULSE_MS, max, BoardLight.PULSE_ALPHA))
        assertTrue(rMid in 0f..max)
        assertTrue(aMid in 0.01f..BoardLight.PULSE_ALPHA)
        val (rEnd, aEnd) = assertNotNull(BoardLight.ringAt(BoardLight.PULSE_MS, BoardLight.PULSE_MS, max, BoardLight.PULSE_ALPHA))
        assertEquals(max, rEnd, 0.01f)
        assertEquals(0f, aEnd, 1e-4f)
        assertNull(BoardLight.ringAt(BoardLight.PULSE_MS + 1, BoardLight.PULSE_MS, max, BoardLight.PULSE_ALPHA))
    }

    @Test
    fun `coloured bodies ripple in the body colour, coloured glyphs in the glyph colour, grey keys not at all`() {
        val coral = Color(0xFFFF6A4D)
        val cyan = Color(0xFF5AC7E0)
        val slate = Color(0xFF5E6573)
        val dark = Color(0xFF2B313A)
        val ink = Color(0xFF06080C)
        assertEquals(coral, BoardLight.rippleAccent(coral, ink))
        assertEquals(cyan, BoardLight.rippleAccent(dark, cyan))
        assertNull(BoardLight.rippleAccent(slate, ink))
        assertNull(BoardLight.rippleAccent(Color.Unspecified, Color.Unspecified))
    }

    @Test
    fun `light is off when nothing has started`() {
        assertTrue(!BoardLight.isLit(0L))
    }
}
