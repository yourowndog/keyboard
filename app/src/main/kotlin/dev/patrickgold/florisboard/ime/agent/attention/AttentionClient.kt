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

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** One thing an agent is asking Sam, with the answers it will accept. */
data class AgentQuestion(
    val id: String,
    val agent: String,
    val project: String,
    val title: String,
    /** What the agent wants to do, e.g. the shell command. */
    val detail: String,
    val choices: List<Choice>,
) {
    data class Choice(val id: String, val label: String, val detail: String, val isIrreversible: Boolean)

    /** The broker shortens long commands with an ellipsis, and nobody should allow what they cannot read. */
    val isDetailCut: Boolean get() = detail.endsWith("…")
}

/** The broker understood the request and said no, with a sentence meant for the reader. */
class AttentionRefused(message: String) : IOException(message)

/**
 * Client for the attention broker on sleeper (`wrist-attention.service`, watch-cockpit
 * `scripts/attention/broker.py`): the service that already puts Claude's permission prompts on Sam's
 * watch. The keyboard is a second reader of the same questions. It never marks one as seen, because
 * the broker stops waking the watch for a seen question.
 */
class AttentionClient(private val baseUrl: String, private val token: String) {
    companion object {
        private const val WAKE_WAIT_SECONDS = 50
        private val JSON = "application/json".toMediaType()
        private val json = Json { ignoreUnknownKeys = true }

        private val http = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
        private val longPollHttp = http.newBuilder()
            .readTimeout(WAKE_WAIT_SECONDS + 10L, TimeUnit.SECONDS)
            .build()

        internal fun parseBrief(body: String): List<AgentQuestion> {
            val reply = json.decodeFromString<BriefReply>(body)
            if (!reply.ok) throw AttentionRefused(reply.message)
            val sessions = reply.brief.sessions.associateBy { it.decisionId }
            return reply.brief.decisions.map { decision ->
                val session = sessions[decision.id]
                AgentQuestion(
                    id = decision.id,
                    agent = session?.agent.orEmpty(),
                    project = session?.project.orEmpty(),
                    title = decision.title,
                    detail = decision.horizons.micro,
                    choices = decision.options.map {
                        AgentQuestion.Choice(it.id, it.label, it.detail, isIrreversible = it.risk == "irreversible")
                    },
                )
            }
        }

        internal fun checkReceipt(body: String) {
            val reply = json.decodeFromString<Reply>(body)
            if (!reply.ok) throw AttentionRefused(reply.message)
        }
    }

    val isConfigured: Boolean get() = baseUrl.isNotBlank() && token.isNotBlank()

    suspend fun openQuestions(): List<AgentQuestion> = parseBrief(rpc("LIAISON_BRIEF", buildJsonObject {}))

    /** The number of the latest wake, to pass to [awaitWake]. */
    suspend fun wakeCursor(): Long = wake(after = -1, waitSeconds = 0)

    /** Returns as soon as a question newer than [after] arrives, or after about a minute without one. */
    suspend fun awaitWake(after: Long): Long = wake(after, WAKE_WAIT_SECONDS)

    /** [answerId] is made up by the caller; the same one takes the answer back with [undo]. */
    suspend fun answer(answerId: String, questionId: String, choiceId: String) {
        checkReceipt(
            rpc("LIAISON_DIRECTIVE", buildJsonObject {
                putJsonObject("directive") {
                    put("schema", "liaison.directive.v1")
                    put("id", answerId)
                    put("decision_id", questionId)
                    put("option_id", choiceId)
                    put("posture", "parked")
                    put("modifiers", buildJsonArray {})
                }
            }),
        )
    }

    suspend fun undo(answerId: String) = checkReceipt(rpc("LIAISON_UNDO", buildJsonObject { put("id", answerId) }))

    private suspend fun wake(after: Long, waitSeconds: Int): Long {
        val request = request("/api/v3/attention/wake?after=$after&timeout=$waitSeconds").build()
        return json.decodeFromString<WakeReply>(longPollHttp.newCall(request).await()).seq
    }

    private suspend fun rpc(method: String, params: JsonObject): String {
        val body = buildJsonObject {
            put("method", method)
            put("params", params)
        }
        return http.newCall(
            request("/api/v3/liaison/rpc").post(body.toString().toRequestBody(JSON)).build(),
        ).await()
    }

    private fun request(path: String) = Request.Builder()
        .url(baseUrl.trimEnd('/') + path)
        .header("Authorization", "Bearer $token")

    /** Cancelling the coroutine drops the connection, so a hidden keyboard holds none open. */
    private suspend fun Call.await(): String = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                val result = runCatching {
                    response.use {
                        if (!it.isSuccessful) throw IOException("Attention broker answered ${it.code}")
                        it.body?.string().orEmpty()
                    }
                }
                result.fold(continuation::resume, continuation::resumeWithException)
            }
        })
    }

    @Serializable
    private data class Reply(val ok: Boolean = false, val message: String = "")

    @Serializable
    private data class WakeReply(val seq: Long)

    @Serializable
    private data class BriefReply(val ok: Boolean = false, val message: String = "", val brief: Brief = Brief())

    @Serializable
    private data class Brief(
        val sessions: List<Session> = emptyList(),
        val decisions: List<Decision> = emptyList(),
    )

    @Serializable
    private data class Session(
        @SerialName("decision_id") val decisionId: String = "",
        val agent: String = "",
        val project: String = "",
    )

    @Serializable
    private data class Decision(
        val id: String,
        val title: String = "",
        val horizons: Horizons = Horizons(),
        val options: List<Option> = emptyList(),
    )

    @Serializable
    private data class Horizons(val micro: String = "")

    @Serializable
    private data class Option(val id: String, val label: String, val detail: String = "", val risk: String = "irreversible")
}
