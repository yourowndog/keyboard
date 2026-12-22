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

package dev.patrickgold.florisboard.ime.agent.attention

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AgentAttentionTest {
    // The shape broker.py's Broker.brief() returns for a Claude Code permission request.
    private val brief = """
        {"ok":true,"via":"phone","brief":{"schema":"liaison.brief.v1","source":"live","generated_at":1,
        "posture":"parked","headline":"1 WAITING","voice_brief":"",
        "sessions":[{"id":"s1","agent":"CLAUDE","project":"KEYBOARD","state":"blocked","since":1,
        "summary":"Allow Bash?","decision_id":"att_0123456789ab"}],
        "decisions":[{"id":"att_0123456789ab","session_id":"s1","urgency":"now","title":"Allow Bash?",
        "horizons":{"macro":"keyboard","meso":"Claude is waiting","micro":"git push origin main"},
        "voice_brief":"","options":[
        {"id":"allow","label":"ALLOW ONCE","detail":"Only this call","risk":"irreversible","recommended":false},
        {"id":"deny","label":"DENY","detail":"Claude is told no","risk":"safe","recommended":false}],
        "modifiers":[],"expires_at":600,"kind":"permission","state":"pending"}]}}
    """.trimIndent()

    private fun question(id: String, detail: String = "") =
        AgentQuestion(id, agent = "CLAUDE", project = "", title = "", detail = detail, choices = emptyList())

    @Test
    fun `a permission request keeps its command, asker and risks`() {
        val question = AttentionClient.parseBrief(brief).single()
        assertEquals("att_0123456789ab", question.id)
        assertEquals("CLAUDE", question.agent)
        assertEquals("KEYBOARD", question.project)
        assertEquals("git push origin main", question.detail)
        assertEquals(listOf("allow", "deny"), question.choices.map { it.id })
        assertEquals(listOf(true, false), question.choices.map { it.isIrreversible })
    }

    @Test
    fun `a refusal carries the broker's own sentence`() {
        val refused = assertFailsWith<AttentionRefused> {
            AttentionClient.checkReceipt("""{"ok":false,"code":"unknown_decision","message":"That card is no longer open."}""")
        }
        assertEquals("That card is no longer open.", refused.message)
        AttentionClient.checkReceipt("""{"ok":true,"receipt":{"id":"x","state":"queued","undo_until":6}}""")
    }

    @Test
    fun `a newer question does not replace the one being read`() {
        val shown = question("a")
        assertEquals("a", keepOrPickQuestion(shown, listOf(question("b"), question("a")))?.id)
        assertEquals("b", keepOrPickQuestion(shown, listOf(question("b")))?.id)
        assertEquals("b", keepOrPickQuestion(null, listOf(question("b"), question("a")))?.id)
        assertNull(keepOrPickQuestion(shown, emptyList()))
    }

    @Test
    fun `a tap meant for the previous question is dropped`() {
        assertTrue(isTapTooSoon(shownAtMs = 1_000, nowMs = 1_300))
        assertFalse(isTapTooSoon(shownAtMs = 1_000, nowMs = 2_000))
    }

    @Test
    fun `a shortened command is flagged`() {
        assertTrue(question("a", detail = "rm -rf build &&…").isDetailCut)
        assertFalse(question("a", detail = "ls").isDetailCut)
    }
}
