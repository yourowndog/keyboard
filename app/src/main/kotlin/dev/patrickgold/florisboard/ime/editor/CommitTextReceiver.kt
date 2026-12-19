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

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.patrickgold.florisboard.FlorisImeService
import dev.patrickgold.florisboard.editorInstance
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.florisboard.ime.nlp.HarvestRoute

/** Outcome of an external commit request, reported back as the ordered-broadcast result. */
enum class CommitTextOutcome(val resultCode: Int, val reason: String) {
    OK(1, "ok"),
    NO_FIELD(2, "no_field"),
    ERROR(3, "error"),
}

/**
 * Pure decision core of [CommitTextReceiver], kept free of Android types so it is unit-testable.
 * [commit] runs only when a live field exists and [text] is non-empty.
 */
internal fun decideCommitText(text: String?, hasField: Boolean, commit: (String) -> Boolean): CommitTextOutcome {
    if (text.isNullOrEmpty()) return CommitTextOutcome.ERROR
    if (!hasField) return CommitTextOutcome.NO_FIELD
    return try {
        if (commit(text)) CommitTextOutcome.OK else CommitTextOutcome.NO_FIELD
    } catch (_: Exception) {
        CommitTextOutcome.ERROR
    }
}

/** Result of a watch voice request: [resultCode] 1 ok, 2 no_field, 3 error; [data] is the voice state or reason. */
data class VoiceToggleOutcome(val resultCode: Int, val data: String)

/**
 * Pure core of the VOICE_TOGGLE / VOICE_STATUS actions. [toggle] runs the mic-key path and returns
 * the state afterwards; [status] reads the state only. A toggle needs a live input connection
 * (the IME must be running with a focused field); a status read does not.
 */
internal fun decideVoice(
    toggling: Boolean,
    hasField: Boolean,
    toggle: () -> String,
    status: () -> String,
): VoiceToggleOutcome {
    if (toggling && !hasField) return VoiceToggleOutcome(2, "no_field")
    return try {
        VoiceToggleOutcome(1, if (toggling) toggle() else status())
    } catch (_: Exception) {
        VoiceToggleOutcome(3, "error")
    }
}

/**
 * Commits already-transcribed text into the focused field, for the watch dictation route.
 *
 * Guarded by the signature permission [PERMISSION], so only apps signed with the same key (Wrist
 * Bridge) can send it. Runs on the main thread (receivers do), which is where the IME service and
 * its InputConnection live, so no goAsync hop is needed; the result is set synchronously for
 * ordered broadcasts: 1 = ok, 2 = no_field, 3 = error, with a short reason as result data. Does
 * not touch the voice state machine.
 */
class CommitTextReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION = "com.brokentooth.omniboard.action.COMMIT_TEXT"
        const val PERMISSION = "com.brokentooth.omniboard.permission.COMMIT_TEXT"
        const val EXTRA_TEXT = "text"
        const val EXTRA_ID = "id"
        const val ACTION_VOICE_TOGGLE = "com.brokentooth.omniboard.action.VOICE_TOGGLE"
        const val ACTION_VOICE_STATUS = "com.brokentooth.omniboard.action.VOICE_STATUS"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_VOICE_TOGGLE || intent.action == ACTION_VOICE_STATUS) {
            onVoice(context, intent.action == ACTION_VOICE_TOGGLE)
            return
        }
        if (intent.action != ACTION) return
        val outcome = try {
            val editor = context.editorInstance().value
            // Capture the generation now; the commit is rejected if the field session changes first.
            val generation = editor.currentSessionGeneration()
            decideCommitText(
                text = intent.getStringExtra(EXTRA_TEXT),
                hasField = FlorisImeService.currentInputConnection() != null,
            ) { text -> editor.commitTextIfSessionMatches(generation, text, HarvestRoute.VOICE) }
        } catch (_: Exception) {
            CommitTextOutcome.ERROR
        }
        if (isOrderedBroadcast) setResult(outcome.resultCode, outcome.reason, null)
    }

    /** Runs on the main thread, where the keyboard manager and its voice state live. */
    private fun onVoice(context: Context, toggling: Boolean) {
        val outcome = try {
            val km = context.keyboardManager().value
            decideVoice(
                toggling = toggling,
                hasField = FlorisImeService.currentInputConnection() != null,
                toggle = { km.toggleVoiceFromExternal() },
                status = { km.voiceStateName() },
            )
        } catch (_: Exception) {
            VoiceToggleOutcome(3, "error")
        }
        if (isOrderedBroadcast) setResult(outcome.resultCode, outcome.data, null)
    }
}
