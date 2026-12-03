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

package dev.patrickgold.florisboard.ime.nlp

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

/**
 * Pure (Android-free) arbiter for the word-suggestion list and the phrase-prediction list.
 *
 * `NlpManager.suggest` computes asynchronously, so a slow request can finish after a newer
 * request, a `suggestDirectly` (glide), or a `clearSuggestions` already published. This fence
 * resolves that with a monotonic request sequence instead of wall-clock time (two requests in the
 * same millisecond used to collide, and `SystemClock` is unavailable on the JVM): every request
 * takes a sequence number up front and its results are only applied while that number is newer
 * than the state it would replace. Suggestions and phrases are fenced independently but updated
 * together inside one critical section, so a stale request can overwrite neither.
 *
 * Each accepted suggestion state also records the editor session generation and the composing
 * token it was computed for, so auto-commit can refuse a list that no longer describes the field.
 *
 * @param C candidate type (kept generic so the fence has no dependency on NLP provider classes).
 */
class SuggestionStateFence<C> {
    private val requestSeq = AtomicLong(0L)
    private val lock = Any()

    private var suggestionSeq: Long = 0L
    private var suggestions: List<C> = emptyList()
    private var suggestionEditorGeneration: Long = NO_GENERATION
    private var suggestionSourceComposing: String? = null
    private var suggestionIsDirect: Boolean = false

    private var phraseSeq: Long = 0L
    private val _phraseFlow = MutableStateFlow<List<C>>(emptyList())

    /** Phrase predictions; only ever written inside the fence's critical section. */
    val phraseFlow: StateFlow<List<C>> = _phraseFlow.asStateFlow()

    /** What a request wants done to the phrase row. [Unchanged] leaves it alone. */
    sealed interface PhraseUpdate<out T> {
        data object Unchanged : PhraseUpdate<Nothing>
        data object Clear : PhraseUpdate<Nothing>
        data class Replace<T>(val candidates: List<T>) : PhraseUpdate<T>
    }

    data class CommitResult(val suggestionsApplied: Boolean, val phrasesApplied: Boolean)

    /** Next strictly increasing request number. Never repeats, even within one millisecond. */
    fun nextSeq(): Long = requestSeq.incrementAndGet()

    /**
     * Publishes the results of request [seq]. Suggestions are applied only if no newer request,
     * direct update or clear has been applied; phrases likewise against the phrase row.
     */
    fun commitSuggest(
        seq: Long,
        candidates: List<C>,
        editorGeneration: Long,
        sourceComposing: String,
        phrases: PhraseUpdate<C> = PhraseUpdate.Unchanged,
    ): CommitResult = synchronized(lock) {
        val suggestionsApplied = if (seq > suggestionSeq) {
            applySuggestions(seq, candidates, editorGeneration, sourceComposing, isDirect = false)
            true
        } else false
        val phrasesApplied = if (seq > phraseSeq && phrases !is PhraseUpdate.Unchanged) {
            applyPhrases(seq, if (phrases is PhraseUpdate.Replace) phrases.candidates else emptyList())
            true
        } else false
        CommitResult(suggestionsApplied, phrasesApplied)
    }

    /** Applies only the phrase half of request [seq] (used by the early-out literal-field path). */
    fun commitPhrases(seq: Long, phrases: PhraseUpdate<C>): Boolean = synchronized(lock) {
        if (seq <= phraseSeq || phrases is PhraseUpdate.Unchanged) return false
        applyPhrases(seq, if (phrases is PhraseUpdate.Replace) phrases.candidates else emptyList())
        true
    }

    /**
     * Synchronously installs [candidates] (raw-editor / glide results) as the newest state.
     * Direct candidates are not tied to a composing token, only to [editorGeneration].
     */
    fun suggestDirectly(candidates: List<C>, editorGeneration: Long): Long = synchronized(lock) {
        val seq = nextSeq()
        applySuggestions(seq, candidates, editorGeneration, sourceComposing = null, isDirect = true)
        seq
    }

    /** Clears suggestions and phrases as the newest state; in-flight older requests become stale. */
    fun clearAll(): Long = synchronized(lock) {
        val seq = nextSeq()
        applySuggestions(seq, emptyList(), NO_GENERATION, sourceComposing = null, isDirect = false)
        applyPhrases(seq, emptyList())
        seq
    }

    /** Replaces the phrase row as the newest phrase state. */
    fun setPhrases(candidates: List<C>): Long = synchronized(lock) {
        val seq = nextSeq()
        applyPhrases(seq, candidates)
        seq
    }

    fun clearPhrases(): Long = setPhrases(emptyList())

    fun currentSuggestions(): List<C> = synchronized(lock) { suggestions }

    /** The current suggestion list together with the sequence that produced it, read atomically. */
    fun suggestionSnapshot(): Pair<Long, List<C>> = synchronized(lock) { suggestionSeq to suggestions }

    fun currentSuggestionSeq(): Long = synchronized(lock) { suggestionSeq }

    /**
     * Whether the current suggestion list may drive an auto-commit right now. It must have been
     * computed in the same editor session, and (unless installed directly) for the composing token
     * that is still in the editor.
     */
    fun allowsAutoCommit(currentEditorGeneration: Long, currentComposing: String): Boolean =
        synchronized(lock) {
            if (suggestionEditorGeneration == NO_GENERATION) return false
            if (suggestionEditorGeneration != currentEditorGeneration) return false
            suggestionIsDirect || suggestionSourceComposing == currentComposing
        }

    private fun applySuggestions(
        seq: Long,
        candidates: List<C>,
        editorGeneration: Long,
        sourceComposing: String?,
        isDirect: Boolean,
    ) {
        suggestionSeq = seq
        suggestions = candidates
        suggestionEditorGeneration = editorGeneration
        suggestionSourceComposing = sourceComposing
        suggestionIsDirect = isDirect
    }

    private fun applyPhrases(seq: Long, candidates: List<C>) {
        phraseSeq = seq
        _phraseFlow.value = candidates
    }

    companion object {
        const val NO_GENERATION: Long = Long.MIN_VALUE
    }
}
