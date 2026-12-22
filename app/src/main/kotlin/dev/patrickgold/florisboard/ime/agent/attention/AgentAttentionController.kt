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

import android.content.Context
import android.os.SystemClock
import dev.patrickgold.florisboard.BuildConfig
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.lib.devtools.flogError
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import org.florisboard.lib.android.showLongToast

data class AgentAttentionState(
    /** The question on offer. It stays the same one until it closes, whatever else arrives. */
    val question: AgentQuestion? = null,
    val waitingCount: Int = 0,
    /** An answer that can still be taken back. */
    val sent: SentAnswer? = null,
    val isPanelOpen: Boolean = false,
) {
    data class SentAnswer(val id: String, val label: String)

    val isPanelVisible: Boolean get() = isPanelOpen && (question != null || sent != null)
}

/**
 * Keeps the question being shown while it is still open, else takes the first of [open]. A newer or
 * more urgent question must not slide under a finger that is about to allow the current one.
 */
internal fun keepOrPickQuestion(shown: AgentQuestion?, open: List<AgentQuestion>): AgentQuestion? =
    open.firstOrNull { it.id == shown?.id } ?: open.firstOrNull()

/** Whether a tap comes too soon after its question appeared to have been meant for it. */
internal fun isTapTooSoon(shownAtMs: Long, nowMs: Long): Boolean = nowMs - shownAtMs < TAP_GUARD_MS

private const val TAP_GUARD_MS = 700L

/**
 * Agents that are waiting for Sam, while the keyboard is on screen. [start] and [stop] follow the
 * keyboard window; hidden, it holds no connection and shows nothing.
 *
 * An answer goes out at once, but the broker passes it to the agent only after a six second undo
 * window. Silence is never an answer: an unanswered question goes back to the agent's own terminal.
 */
class AgentAttentionController(private val context: Context) {
    companion object {
        /** While a question is open, notice when it is answered on the watch or runs out. */
        private const val OPEN_POLL_MS = 4_000L
        private const val RETRY_MS = 30_000L
        /** A little under the broker's six seconds, so UNDO is never offered too late. */
        private const val UNDO_MS = 5_000L
    }

    private val client = AttentionClient(BuildConfig.ATTENTION_URL, BuildConfig.ATTENTION_TOKEN)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watchJob: Job? = null
    private var undoJob: Job? = null
    private var shownAtMs = 0L

    private val _state = MutableStateFlow(AgentAttentionState())
    val state: StateFlow<AgentAttentionState> = _state.asStateFlow()

    fun start() {
        if (!client.isConfigured || watchJob?.isActive == true) return
        watchJob = scope.launch { watch() }
    }

    fun stop() {
        watchJob?.cancel()
        undoJob?.cancel()
        _state.value = AgentAttentionState()
    }

    fun togglePanel() = _state.update { it.copy(isPanelOpen = !it.isPanelVisible) }

    fun closePanel() = _state.update { it.copy(isPanelOpen = false) }

    fun answer(question: AgentQuestion, choice: AgentQuestion.Choice) {
        val current = _state.value
        if (current.sent != null || current.question?.id != question.id) return
        if (isTapTooSoon(shownAtMs, SystemClock.elapsedRealtime())) return
        val sent = AgentAttentionState.SentAnswer("omni_" + UUID.randomUUID(), choice.label)
        _state.update { it.copy(question = null, sent = sent) }
        undoJob = scope.launch {
            // Hiding the keyboard right after a tap must not lose the answer on its way out.
            val isSent = withContext(NonCancellable) {
                attempt { client.answer(sent.id, question.id, choice.id) }
            }
            if (isSent) delay(UNDO_MS)
            finishAnswer()
        }
    }

    fun undo() {
        val sent = _state.value.sent ?: return
        val answering = undoJob
        undoJob = scope.launch {
            // The broker can only take back an answer that has reached it.
            answering?.cancelAndJoin()
            attempt { client.undo(sent.id) }
            finishAnswer()
        }
    }

    /** Moves on to the next question, or closes the panel when there is none. */
    private suspend fun finishAnswer() {
        _state.update { it.copy(sent = null) }
        attempt { refresh() }
        _state.update { it.copy(isPanelOpen = it.isPanelVisible) }
    }

    private suspend fun watch() {
        while (true) {
            try {
                var cursor = client.wakeCursor()
                while (true) {
                    refresh()
                    if (_state.value.waitingCount > 0) {
                        delay(OPEN_POLL_MS)
                    } else {
                        cursor = client.awaitWake(cursor)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                lostBroker(e)
            } catch (e: SerializationException) {
                lostBroker(e)
            }
            delay(RETRY_MS)
        }
    }

    /** A question that can no longer be checked is not shown. The text is not logged: it holds commands. */
    private fun lostBroker(e: Exception) {
        flogError { "Attention broker: ${e.javaClass.simpleName}" }
        _state.update { it.copy(question = null, waitingCount = 0) }
    }

    private suspend fun refresh() {
        val open = client.openQuestions()
        _state.update { current ->
            // While an answer can be taken back its confirmation stays up, and nothing replaces it.
            if (current.sent != null) return@update current.copy(waitingCount = open.size)
            val next = keepOrPickQuestion(current.question, open)
            if (next?.id != current.question?.id) shownAtMs = SystemClock.elapsedRealtime()
            current.copy(question = next, waitingCount = open.size)
        }
    }

    private suspend fun attempt(block: suspend () -> Unit): Boolean = try {
        block()
        true
    } catch (e: AttentionRefused) {
        context.showLongToast(e.message.orEmpty())
        false
    } catch (e: IOException) {
        context.showLongToast(context.getString(R.string.agent_attention__unreachable))
        false
    } catch (e: SerializationException) {
        context.showLongToast(context.getString(R.string.agent_attention__unreachable))
        false
    }
}
