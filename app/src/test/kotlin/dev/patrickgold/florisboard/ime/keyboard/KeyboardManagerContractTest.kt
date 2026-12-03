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

package dev.patrickgold.florisboard.ime.keyboard

import dev.patrickgold.florisboard.ime.agent.AgentActionId
import dev.patrickgold.florisboard.ime.agent.AgentContextScope
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KeyboardManagerContractTest {
    @Test
    fun `buildAiGenerateRequest scopes selection only for rewrite and omits clipboard`() {
        val request = buildAiGenerateRequest(
            selectedText = "fix this sentence",
            prefixText = "ignored prefix",
            clipboardText = "secret password or unrelated clip",
            editorGeneration = 42L,
        )

        assertEquals(AgentActionId.REWRITE, request.actionId)
        assertEquals(AgentContextScope.SELECTION_ONLY, request.contextScope)
        assertEquals(42L, request.editorSessionGeneration)
        assertEquals("fix this sentence", request.scopedSelectionText())
        assertNull(request.scopedClipboardText())
    }

    @Test
    fun `buildAiGenerateRequest attaches clipboard explicitly only when prefix and selection are blank`() {
        val request = buildAiGenerateRequest(
            selectedText = "",
            prefixText = "   ",
            clipboardText = "Are we still on for 3pm?",
            editorGeneration = 99L,
        )

        assertEquals(AgentActionId.REPLY, request.actionId)
        assertEquals(AgentContextScope.EXPLICIT_CLIPBOARD, request.contextScope)
        assertEquals(99L, request.editorSessionGeneration)
        assertEquals("Are we still on for 3pm?", request.scopedClipboardText())
    }

    @Test
    fun `buildAiGenerateRequest omits clipboard during continue mode`() {
        val request = buildAiGenerateRequest(
            selectedText = "",
            prefixText = "Dear Sam, ",
            clipboardText = "should not leak",
            editorGeneration = 7L,
        )

        assertEquals(AgentActionId.CONTINUE, request.actionId)
        assertEquals(AgentContextScope.NONE, request.contextScope)
        assertEquals("Dear Sam, ", request.prefixText)
        assertNull(request.scopedClipboardText())
    }

    @Test
    fun `ctrl lock survives repeated chords until explicitly unlocked or cancelled`() {
        var state = ModifierChordState()
        // First tap latches Ctrl.
        state = ModifierChordPolicy.onCtrlDown(state, isConsecutiveDown = false)
        state = ModifierChordPolicy.onCtrlUp(state, preserveLatch = true)
        assertTrue(state.isCtrlPressed)
        assertFalse(state.isCtrlLocked)

        // Second consecutive tap locks Ctrl.
        state = ModifierChordPolicy.onCtrlDown(state, isConsecutiveDown = true)
        state = ModifierChordPolicy.onCtrlUp(state, preserveLatch = true)
        assertTrue(state.isCtrlPressed)
        assertTrue(state.isCtrlLocked)

        // First chord (e.g. Ctrl+C) consumes chord but MUST preserve Ctrl lock and active press.
        assertTrue(ModifierChordPolicy.shouldConsumeCtrlForKey(state, 'c'.code))
        state = ModifierChordPolicy.afterChordedKeyUp(state)
        assertTrue(state.isCtrlPressed)
        assertTrue(state.isCtrlLocked)
        assertTrue(state.isCtrlActive)

        // Non-chord key release also preserves Ctrl lock.
        state = ModifierChordPolicy.afterKeyUp(state, KeyCode.ARROW_LEFT)
        assertTrue(state.isCtrlPressed)
        assertTrue(state.isCtrlLocked)

        // Second chord (Ctrl+V) still has active Ctrl.
        assertTrue(ModifierChordPolicy.shouldConsumeCtrlForKey(state, 'v'.code))
        state = ModifierChordPolicy.afterChordedKeyUp(state)
        assertTrue(state.isCtrlPressed)
        assertTrue(state.isCtrlLocked)

        // Pressing Ctrl again unlocks cleanly.
        state = ModifierChordPolicy.onCtrlDown(state, isConsecutiveDown = false)
        state = ModifierChordPolicy.onCtrlUp(state, preserveLatch = true)
        assertFalse(state.isCtrlPressed)
        assertFalse(state.isCtrlLocked)
    }
}
