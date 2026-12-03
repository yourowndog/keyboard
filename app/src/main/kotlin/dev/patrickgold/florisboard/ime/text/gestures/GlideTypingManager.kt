/*
 * Copyright (C) 2025 The FlorisBoard Contributors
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

package dev.patrickgold.florisboard.ime.text.gestures

import android.content.Context
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.ime.editor.FieldPolicy
import dev.patrickgold.florisboard.ime.nlp.WordSuggestionCandidate
import dev.patrickgold.florisboard.ime.nlp.shared.CasingUtils
import dev.patrickgold.florisboard.ime.text.keyboard.TextKey
import dev.patrickgold.florisboard.editorInstance
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.florisboard.nlpManager
import dev.patrickgold.florisboard.subtypeManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.math.min

/**
 * Handles the [GlideTypingClassifier]. Basically responsible for linking [GlideTypingGesture.Detector]
 * with [GlideTypingClassifier].
 *
 * Concurrency model: gesture points are collected in a [GlideGestureFence], never directly in the
 * classifier. Each decode (preview or final) takes an immutable snapshot, runs on one dedicated
 * decode thread (so decodes are strictly ordered and the classifier's own buffer is only touched
 * there), and re-validates generation, layout and editor session on the main thread before it may
 * show suggestions or commit a word.
 */
class GlideTypingManager(context: Context) : GlideTypingGesture.Listener {
    companion object {
        private const val MAX_SUGGESTION_COUNT = 8
    }

    private val prefs by FlorisPreferenceStore
    private val editorInstance by context.editorInstance()
    private val keyboardManager by context.keyboardManager()
    private val nlpManager by context.nlpManager()
    private val subtypeManager by context.subtypeManager()

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    // Single thread: decodes never overlap and never interleave with a point buffer reload.
    private val decodeDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "glide-decode").apply { isDaemon = true }
    }.asCoroutineDispatcher()
    private var glideTypingClassifier = FutoGlideTypingClassifier(context)
    private val fence = GlideGestureFence<GlideTypingGesture.Detector.Position>()
    private var previewJob: Job? = null
    private var lastTime = System.currentTimeMillis()

    /** Monotonic generation of the in-progress gesture; bumped on complete, cancel and layout change. */
    val gestureGeneration: Long
        get() = fence.currentGeneration()

    override fun onGlideComplete(data: GlideTypingGesture.Detector.PointerData) {
        // Stale previews of this gesture must not land after the final result.
        previewJob?.cancel()
        previewJob = null
        val snapshot = fence.complete(
            finalPoints = data.positions.map { GlideTypingGesture.Detector.Position(it.x, it.y, it.t) },
            editorGeneration = editorInstance.currentSessionGeneration(),
        )
        decodeAsync(snapshot, MAX_SUGGESTION_COUNT, commit = true)
    }

    override fun onGlideCancelled() {
        previewJob?.cancel()
        previewJob = null
        fence.cancel()
    }

    override fun onGlideAddPoint(point: GlideTypingGesture.Detector.Position) {
        val normalized = GlideTypingGesture.Detector.Position(point.x, point.y, point.t)
        fence.addPoint(normalized, editorInstance.currentSessionGeneration())

        val time = System.currentTimeMillis()
        if (prefs.glide.showPreview.get() && time - lastTime > prefs.glide.previewRefreshDelay.get()) {
            // Coalesce: never queue a second preview behind one that is still decoding.
            if (previewJob?.isActive != true) {
                fence.previewSnapshot()?.let { snapshot ->
                    previewJob = decodeAsync(snapshot, 1, commit = false)
                }
            }
            lastTime = time
        }
    }

    /**
     * Change the layout of the internal gesture classifier
     */
    fun setLayout(keys: List<TextKey>) {
        if (keys.isNotEmpty()) {
            // Anything decoded against the old layout is void, including a pending final result.
            previewJob?.cancel()
            previewJob = null
            fence.onLayoutChanged()
            glideTypingClassifier.setLayout(keys, subtypeManager.activeSubtype)
        }
    }

    /**
     * Decodes [snapshot], then (back on the main thread, after re-validating it) passes the
     * suggestions on to the smartbar. Also commits the most confident suggestion if [commit] is set.
     * NB: only fetches [MAX_SUGGESTION_COUNT] suggestions.
     *
     * @return the launched job, or null if the classifier is not ready.
     */
    private fun decodeAsync(
        snapshot: GlideGestureFence.Snapshot<GlideTypingGesture.Detector.Position>,
        maxSuggestionsToShow: Int,
        commit: Boolean,
    ): Job? {
        if (!glideTypingClassifier.ready) return null

        return scope.launch(decodeDispatcher) {
            val suggestions = decode(snapshot, gestureCompleted = commit)

            withContext(Dispatchers.Main) {
                val editorGeneration = editorInstance.currentSessionGeneration()
                val isCurrent = if (commit) {
                    fence.isCompletionCurrent(snapshot, editorGeneration)
                } else {
                    fence.isPreviewCurrent(snapshot, editorGeneration)
                }
                if (!isCurrent) return@withContext

                val content = editorInstance.activeContent
                // Get text before selection for context-aware casing (sentence start detection)
                val textBefore = content.textBeforeSelection.toString()

                // Email, URL, password fields and address-shaped tokens are literal: a swiped word
                // must never be typed (or even suggested) there.
                val fieldKind = FieldPolicy.kindOf(editorInstance.activeInfo.inputAttributes.variation)
                if (FieldPolicy.isLiteral(fieldKind, textBefore)) return@withContext

                val suggestionList = buildList {
                    suggestions.subList(
                        1.coerceAtMost(min(commit.compareTo(false), suggestions.size)),
                        maxSuggestionsToShow.coerceAtMost(suggestions.size)
                    ).map { word ->
                        // Use shared CasingUtils for consistent sentence-start/proper noun handling
                        CasingUtils.applyPredictedCasing(
                            typed = word,
                            suggestion = word,
                            textBeforeSelection = textBefore
                        )
                    }.forEach {
                        add(WordSuggestionCandidate(it, confidence = 1.0))
                    }
                }

                nlpManager.suggestDirectly(suggestionList)
                if (commit && suggestions.isNotEmpty()) {
                    // Apply casing to the committed word too
                    val casedFirst = CasingUtils.applyPredictedCasing(
                        typed = suggestions.first(),
                        suggestion = suggestions.first(),
                        textBeforeSelection = textBefore
                    )
                    keyboardManager.commitGesture(casedFirst)
                }
            }
        }
    }

    /** Loads [snapshot] into the classifier and decodes it. Runs only on [decodeDispatcher]. */
    private fun decode(
        snapshot: GlideGestureFence.Snapshot<GlideTypingGesture.Detector.Position>,
        gestureCompleted: Boolean,
    ): List<String> {
        glideTypingClassifier.clear()
        return try {
            snapshot.points.forEach { glideTypingClassifier.addGesturePoint(it) }
            glideTypingClassifier.getSuggestions(MAX_SUGGESTION_COUNT, gestureCompleted)
        } finally {
            glideTypingClassifier.clear()
        }
    }
}
