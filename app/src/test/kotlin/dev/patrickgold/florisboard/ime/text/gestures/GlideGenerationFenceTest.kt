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

package dev.patrickgold.florisboard.ime.text.gestures

import dev.patrickgold.florisboard.ime.editor.FieldPolicy
import dev.patrickgold.florisboard.ime.editor.InputAttributes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GlideGenerationFenceTest {

    private data class Pt(val x: Float, val y: Float, val t: Long)

    @Test
    fun `gestureGeneration increments on complete, cancel, and layout change`() {
        val fence = GlideGestureFence<Pt>()
        val g0 = fence.currentGeneration()
        assertEquals(0L, g0)

        fence.addPoint(Pt(1f, 2f, 10L), editorGeneration = 1L)
        fence.addPoint(Pt(3f, 4f, 20L), editorGeneration = 1L)
        fence.complete(editorGeneration = 1L)
        val g1 = fence.currentGeneration()
        assertTrue(g1 > g0)

        fence.addPoint(Pt(5f, 6f, 30L), editorGeneration = 1L)
        val g2 = fence.cancel()
        assertTrue(g2 > g1)
        assertEquals(0, fence.pointCount())

        val e0 = fence.currentLayoutEpoch()
        val g3 = fence.onLayoutChanged()
        assertTrue(g3 > g2)
        assertTrue(fence.currentLayoutEpoch() > e0)
    }

    @Test
    fun `complete snapshots points immutably so new gesture points or cancel never corrupt in-flight decode`() {
        val fence = GlideGestureFence<Pt>()
        val p1 = Pt(10f, 20f, 100L)
        val p2 = Pt(30f, 40f, 120L)
        fence.addPoint(p1, editorGeneration = 5L)
        fence.addPoint(p2, editorGeneration = 5L)

        val completed = fence.complete(editorGeneration = 5L)
        assertEquals(0, fence.pointCount(), "live buffer should reset immediately after complete")

        // Next gesture starts and is later cancelled while gesture 1 is still decoding
        fence.addPoint(Pt(99f, 99f, 200L), editorGeneration = 5L)
        fence.cancel()

        assertEquals(listOf(p1, p2), completed.points)
        assertTrue(
            fence.isCompletionCurrent(completed, currentEditorGeneration = 5L),
            "a later gesture starting/cancelling in the same layout and editor must not void gesture 1",
        )
    }

    @Test
    fun `late preview is invalidated after complete, cancel, layout change, or editor switch`() {
        val fence = GlideGestureFence<Pt>()
        fence.addPoint(Pt(1f, 1f, 10L), editorGeneration = 3L)
        assertNull(fence.previewSnapshot(), "need at least 2 points to preview")
        fence.addPoint(Pt(2f, 2f, 20L), editorGeneration = 3L)

        val preview = assertNotNull(fence.previewSnapshot())
        assertTrue(fence.isPreviewCurrent(preview, currentEditorGeneration = 3L))
        assertFalse(fence.isPreviewCurrent(preview, currentEditorGeneration = 4L), "editor switch voids preview")

        fence.complete(editorGeneration = 3L)
        assertFalse(fence.isPreviewCurrent(preview, currentEditorGeneration = 3L), "complete voids earlier preview")

        // Second gesture preview invalidated by cancel
        fence.addPoint(Pt(1f, 1f, 30L), editorGeneration = 3L)
        fence.addPoint(Pt(2f, 2f, 40L), editorGeneration = 3L)
        val preview2 = assertNotNull(fence.previewSnapshot())
        assertTrue(fence.isPreviewCurrent(preview2, currentEditorGeneration = 3L))
        fence.cancel()
        assertFalse(fence.isPreviewCurrent(preview2, currentEditorGeneration = 3L), "cancel voids earlier preview")

        // Third gesture preview invalidated by layout change
        fence.addPoint(Pt(1f, 1f, 50L), editorGeneration = 3L)
        fence.addPoint(Pt(2f, 2f, 60L), editorGeneration = 3L)
        val preview3 = assertNotNull(fence.previewSnapshot())
        fence.onLayoutChanged()
        assertFalse(fence.isPreviewCurrent(preview3, currentEditorGeneration = 3L), "layout change voids preview")
    }

    @Test
    fun `completed gesture is rejected if editor session switches or layout changes mid-decode`() {
        val fence = GlideGestureFence<Pt>()
        fence.addPoint(Pt(10f, 10f, 100L), editorGeneration = 11L)
        fence.addPoint(Pt(40f, 50f, 150L), editorGeneration = 11L)

        val completed = fence.complete(editorGeneration = 11L)
        assertTrue(fence.isCompletionCurrent(completed, currentEditorGeneration = 11L))

        // Editor switched mid-decode
        assertFalse(
            fence.isCompletionCurrent(completed, currentEditorGeneration = 12L),
            "completed gesture must never commit into a switched editor session",
        )

        // Layout changed mid-decode (even in same editor)
        fence.onLayoutChanged()
        assertFalse(
            fence.isCompletionCurrent(completed, currentEditorGeneration = 11L),
            "completed gesture decoded against old layout must be dropped",
        )
    }

    @Test
    fun `literal field policy blocks glide commit in email, uri, password, and address tokens`() {
        assertTrue(FieldPolicy.isLiteral(FieldPolicy.kindOf(InputAttributes.Variation.EMAIL_ADDRESS), ""))
        assertTrue(FieldPolicy.isLiteral(FieldPolicy.kindOf(InputAttributes.Variation.URI), ""))
        assertTrue(FieldPolicy.isLiteral(FieldPolicy.kindOf(InputAttributes.Variation.PASSWORD), ""))
        assertTrue(FieldPolicy.isLiteral(FieldPolicy.kindOf(InputAttributes.Variation.NORMAL), "write sam@gmail"))
        assertTrue(FieldPolicy.isLiteral(FieldPolicy.kindOf(InputAttributes.Variation.NORMAL), "open https://ex"))
        assertFalse(FieldPolicy.isLiteral(FieldPolicy.kindOf(InputAttributes.Variation.NORMAL), "hello world "))
    }
}
