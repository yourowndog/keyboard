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

package dev.patrickgold.florisboard.ime.agent

import dev.patrickgold.florisboard.ime.nlp.GemmaClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AgentActionContractTest {

    private class FakeEditorPort(var generation: Long = 1L) : AgentEditorCommitPort {
        val committedTexts = mutableListOf<Pair<Long, String>>()

        override fun currentSessionGeneration(): Long = generation

        override fun commitTextIfSessionMatches(expectedGeneration: Long, text: String): Boolean {
            if (generation != expectedGeneration) return false
            committedTexts += expectedGeneration to text
            return true
        }
    }

    @Test
    fun `AgentActionId supports built-ins and custom IDs and rejects blanks`() {
        assertEquals("rewrite", AgentActionId.REWRITE.value)
        assertEquals("continue", AgentActionId.CONTINUE.value)
        assertEquals("reply", AgentActionId.REPLY.value)
        assertEquals("soma.summarize", AgentActionId.custom("  soma.summarize  ").value)
        assertFailsWith<IllegalArgumentException> { AgentActionId.custom("   ") }
    }

    @Test
    fun `context scope isolation prevents implicit clipboard leak under NONE and SELECTION_ONLY`() = runBlocking {
        val capturedConfigs = mutableListOf<GemmaClient.PromptConfig>()
        val adapter = GemmaAgentActionAdapter { config ->
            capturedConfigs += config
            "ok output"
        }

        // 1. NONE scope: even if clipboard & selection strings were populated, neither is leaked
        val continueReq = AgentActionRequest(
            actionId = AgentActionId.CONTINUE,
            editorSessionGeneration = 1L,
            contextScope = AgentContextScope.NONE,
            selectionText = "secret selection",
            prefixText = "Let's ship this",
            explicitClipboardText = "SUPER_SECRET_CLIPBOARD_TOKEN",
        )
        assertNull(continueReq.scopedSelectionText())
        assertNull(continueReq.scopedClipboardText())
        val continueRes = adapter.execute(continueReq)
        assertIs<AgentActionResult.Success>(continueRes)
        assertEquals(1, capturedConfigs.size)
        assertEquals(GemmaClient.PromptConfig.Mode.CONTINUE, capturedConfigs[0].mode)
        assertEquals("Let's ship this", capturedConfigs[0].originalInput)
        assertNull(capturedConfigs[0].context, "clipboard must NEVER leak under NONE scope")

        // 2. SELECTION_ONLY scope: selection is attached, clipboard is strictly withheld
        val rewriteReq = AgentActionRequest(
            actionId = AgentActionId.REWRITE,
            editorSessionGeneration = 1L,
            contextScope = AgentContextScope.SELECTION_ONLY,
            selectionText = "fix my grammar plz",
            explicitClipboardText = "PRIVATE_PASSWORD_IN_CLIPBOARD",
        )
        assertEquals("fix my grammar plz", rewriteReq.scopedSelectionText())
        assertNull(rewriteReq.scopedClipboardText())
        val rewriteRes = adapter.execute(rewriteReq)
        assertIs<AgentActionResult.Success>(rewriteRes)
        assertTrue(rewriteRes.replaceSelection)
        assertEquals(2, capturedConfigs.size)
        assertEquals(GemmaClient.PromptConfig.Mode.REWRITE, capturedConfigs[1].mode)
        assertEquals("fix my grammar plz", capturedConfigs[1].originalInput)
        assertNull(capturedConfigs[1].context, "clipboard must NEVER leak under SELECTION_ONLY scope")

        // 3. REPLY without EXPLICIT_CLIPBOARD is refused without calling the model
        val unauthorizedReply = AgentActionRequest(
            actionId = AgentActionId.REPLY,
            editorSessionGeneration = 1L,
            contextScope = AgentContextScope.SELECTION_ONLY,
            explicitClipboardText = "should never be read",
        )
        val replyErr = adapter.execute(unauthorizedReply)
        assertIs<AgentActionResult.Error>(replyErr)
        assertEquals(2, capturedConfigs.size, "model must not be called when clipboard scope was not granted")

        // 4. REPLY with EXPLICIT_CLIPBOARD succeeds and passes clipboard explicitly
        val authorizedReply = unauthorizedReply.copy(contextScope = AgentContextScope.EXPLICIT_CLIPBOARD)
        val replyRes = adapter.execute(authorizedReply)
        assertIs<AgentActionResult.Success>(replyRes)
        assertEquals(3, capturedConfigs.size)
        assertEquals(GemmaClient.PromptConfig.Mode.REPLY, capturedConfigs[2].mode)
        assertEquals("should never be read", capturedConfigs[2].context)
    }

    @Test
    fun `stale editor session generation rejects commit both before and during model execution`() = runBlocking {
        val editor = FakeEditorPort(generation = 10L)
        var modelCalls = 0
        val adapter = GemmaAgentActionAdapter { _ ->
            modelCalls++
            // Simulate user switching editor fields while the LLM was generating
            editor.generation = 11L
            "generated prose"
        }

        // Case A: editor switches DURING model run -> commit must be rejected
        val req = AgentActionRequest(
            actionId = AgentActionId.CONTINUE,
            editorSessionGeneration = 10L,
            contextScope = AgentContextScope.NONE,
            prefixText = "Working on",
        )
        val resMidSwitch = adapter.executeAndCommit(req, editor)
        assertIs<AgentActionResult.Error>(resMidSwitch)
        assertEquals(1, modelCalls)
        assertTrue(editor.committedTexts.isEmpty(), "must never commit into a switched editor session")

        // Case B: already stale BEFORE execution -> fast-fails without calling the model
        val resAlreadyStale = adapter.executeAndCommit(req, editor)
        assertIs<AgentActionResult.Error>(resAlreadyStale)
        assertEquals(1, modelCalls, "already-stale request should fail before invoking the model")
        assertTrue(editor.committedTexts.isEmpty())

        // Case C: matching generation -> commits via commitTextIfSessionMatches
        val stableAdapter = GemmaAgentActionAdapter { " the patch." }
        val freshReq = req.copy(editorSessionGeneration = 11L)
        val okRes = stableAdapter.executeAndCommit(freshReq, editor)
        assertIs<AgentActionResult.Success>(okRes)
        assertEquals("the patch.", okRes.text)
        assertEquals(listOf(11L to "the patch."), editor.committedTexts)
    }

    @Test
    fun `cancellation pre-flight and mid-flight returns Cancelled and never commits to editor`() = runBlocking {
        val editor = FakeEditorPort(generation = 5L)
        val started = CompletableDeferred<Unit>()
        val neverFinishes = CompletableDeferred<String?>()
        var modelCalls = 0

        val registry = AgentActionRegistry().apply {
            register(
                GemmaAgentActionAdapter {
                    modelCalls++
                    started.complete(Unit)
                    neverFinishes.await()
                },
            )
        }

        val req = AgentActionRequest(
            actionId = AgentActionId.CONTINUE,
            editorSessionGeneration = 5L,
            contextScope = AgentContextScope.NONE,
            prefixText = "Drafting",
        )

        // Pre-cancelled context never invokes the model or editor
        var preResult: AgentActionResult? = null
        val alreadyCancelled = Job().apply { cancel("already cancelled") }
        val preJob = launch(alreadyCancelled, start = CoroutineStart.UNDISPATCHED) {
            preResult = registry.executeAndCommit(req, editor)
        }
        preJob.join()
        assertEquals(AgentActionResult.Cancelled, preResult)
        assertEquals(0, modelCalls, "pre-cancelled request must not invoke the model")
        assertTrue(editor.committedTexts.isEmpty())

        // Mid-flight cancellation returns Cancelled and never commits
        var midResult: AgentActionResult? = null
        val childJob = Job()
        val midJob = launch(childJob) {
            midResult = registry.executeAndCommit(req, editor)
        }
        started.await()
        childJob.cancel("user dismissed keyboard")
        midJob.join()
        assertEquals(AgentActionResult.Cancelled, midResult)
        assertEquals(1, modelCalls)
        assertTrue(editor.committedTexts.isEmpty(), "cancelled request must never commit")
    }

    @Test
    fun `AgentActionRegistry dispatches custom SOMA actions and reports unregistered ones`() = runBlocking {
        val registry = AgentActionRegistry()
        val somaAction = AgentActionId.custom("soma.summarize")
        val customHandler = object : AgentActionHandler {
            override val supportedActions: Set<AgentActionId> = setOf(somaAction)
            override suspend fun execute(request: AgentActionRequest): AgentActionResult {
                val input = request.scopedSelectionText()
                    ?: return AgentActionResult.Error("missing selection")
                return AgentActionResult.Success(text = "Summary: $input", replaceSelection = true)
            }
        }
        registry.register(customHandler)

        val editor = FakeEditorPort(generation = 3L)
        val req = AgentActionRequest(
            actionId = somaAction,
            editorSessionGeneration = 3L,
            contextScope = AgentContextScope.SELECTION_ONLY,
            selectionText = "long paragraph",
        )
        val res = registry.executeAndCommit(req, editor)
        assertIs<AgentActionResult.Success>(res)
        assertEquals("Summary: long paragraph", res.text)
        assertTrue(res.replaceSelection)
        assertEquals(listOf(3L to "Summary: long paragraph"), editor.committedTexts)

        registry.unregister(somaAction)
        val missing = registry.execute(req)
        assertIs<AgentActionResult.Error>(missing)
    }
}
