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

package dev.patrickgold.florisboard.ime.editor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EditorSessionGenerationTest {

    @Test
    fun `fence starts at zero and advances monotonically with StateFlow in sync`() {
        val fence = EditorSessionFence()
        assertEquals(0L, fence.current())
        assertEquals(0L, fence.flow.value)

        var previous = fence.current()
        repeat(100) {
            val next = fence.advance()
            assertTrue(next > previous, "expected strictly increasing generation: $next > $previous")
            assertEquals(next, fence.current())
            assertEquals(next, fence.flow.value)
            previous = next
        }
    }

    @Test
    fun `commitIfMatches executes commit only while expected generation matches`() {
        val fence = EditorSessionFence()
        val gen1 = fence.advance()

        val commits = mutableListOf<String>()
        val ok = fence.commitIfMatches(gen1) {
            commits += "hello"
            true
        }
        assertTrue(ok)
        assertEquals(listOf("hello"), commits)

        // Editor session changes (e.g. handleFinishInput / handleStartInput)
        val gen2 = fence.advance()
        assertTrue(gen2 > gen1)

        val stale = fence.commitIfMatches(gen1) {
            commits += "stale-write"
            true
        }
        assertFalse(stale, "stale generation must not commit")
        assertEquals(listOf("hello"), commits)
    }

    @Test
    fun `commitIfMatches propagates false when underlying commit fails`() {
        val fence = EditorSessionFence()
        val gen = fence.advance()
        var attempted = false

        val ok = fence.commitIfMatches(gen) {
            attempted = true
            false
        }
        assertTrue(attempted)
        assertFalse(ok, "rejected InputConnection commit must return false")
    }

    @Test
    fun `EditorInstance and AbstractEditorInstance expose expected generation fence API`() {
        val abstractMethods = AbstractEditorInstance::class.java.methods.map { it.name }.toSet()
        assertTrue("currentSessionGeneration" in abstractMethods)
        assertTrue("getSessionGenerationFlow" in abstractMethods)
        assertTrue("currentComposingToken" in abstractMethods)

        val editorMethods = EditorInstance::class.java.methods.map { it.name }.toSet()
        assertTrue("commitTextIfSessionMatches" in editorMethods)
        assertTrue("commitCompletion" in editorMethods)
        assertTrue("commitGesture" in editorMethods)
    }
}
