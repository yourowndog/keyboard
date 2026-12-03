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

package dev.patrickgold.florisboard.ime.nlp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SuggestionStateFenceTest {

    @Test
    fun `nextSeq is strictly monotonic even across tight same-millisecond bursts`() {
        val fence = SuggestionStateFence<String>()
        var prev = 0L
        repeat(10_000) {
            val seq = fence.nextSeq()
            assertTrue(seq > prev, "seq must strictly increase without same-ms collisions")
            prev = seq
        }
    }

    @Test
    fun `stale async suggest cannot overwrite newer suggest results or phrases`() {
        val fence = SuggestionStateFence<String>()
        val seq1 = fence.nextSeq()
        val seq2 = fence.nextSeq()

        // Newer request finishes first
        val res2 = fence.commitSuggest(
            seq = seq2,
            candidates = listOf("the", "they"),
            editorGeneration = 10L,
            sourceComposing = "th",
            phrases = SuggestionStateFence.PhraseUpdate.Replace(listOf("thank you")),
        )
        assertTrue(res2.suggestionsApplied)
        assertTrue(res2.phrasesApplied)
        assertEquals(listOf("the", "they"), fence.currentSuggestions())
        assertEquals(listOf("thank you"), fence.phraseFlow.value)

        // Older request arrives late
        val res1 = fence.commitSuggest(
            seq = seq1,
            candidates = listOf("stale"),
            editorGeneration = 10L,
            sourceComposing = "t",
            phrases = SuggestionStateFence.PhraseUpdate.Replace(listOf("stale phrase")),
        )
        assertFalse(res1.suggestionsApplied)
        assertFalse(res1.phrasesApplied)
        assertEquals(listOf("the", "they"), fence.currentSuggestions())
        assertEquals(listOf("thank you"), fence.phraseFlow.value)
    }

    @Test
    fun `stale async suggest cannot overwrite newer clearAll`() {
        val fence = SuggestionStateFence<String>()
        val slowSeq = fence.nextSeq()

        // User hit space / switched fields -> clearAll runs before slowSeq completes
        fence.clearAll()
        assertEquals(emptyList(), fence.currentSuggestions())
        assertEquals(emptyList(), fence.phraseFlow.value)

        val late = fence.commitSuggest(
            seq = slowSeq,
            candidates = listOf("zombie"),
            editorGeneration = 5L,
            sourceComposing = "zom",
            phrases = SuggestionStateFence.PhraseUpdate.Replace(listOf("zombie phrase")),
        )
        assertFalse(late.suggestionsApplied)
        assertFalse(late.phrasesApplied)
        assertEquals(emptyList(), fence.currentSuggestions())
        assertEquals(emptyList(), fence.phraseFlow.value)
        assertFalse(fence.allowsAutoCommit(currentEditorGeneration = 5L, currentComposing = "zom"))
    }

    @Test
    fun `stale async suggest cannot overwrite newer suggestDirectly or explicit phrase update`() {
        val fence = SuggestionStateFence<String>()
        val slowSeq = fence.nextSeq()

        fence.suggestDirectly(listOf("glide-word"), editorGeneration = 7L)
        fence.setPhrases(listOf("fresh phrase"))

        val late = fence.commitSuggest(
            seq = slowSeq,
            candidates = listOf("old-word"),
            editorGeneration = 7L,
            sourceComposing = "old",
            phrases = SuggestionStateFence.PhraseUpdate.Clear,
        )
        assertFalse(late.suggestionsApplied)
        assertFalse(late.phrasesApplied)
        assertEquals(listOf("glide-word"), fence.currentSuggestions())
        assertEquals(listOf("fresh phrase"), fence.phraseFlow.value)
    }

    @Test
    fun `session generation mismatch blocks auto-commit`() {
        val fence = SuggestionStateFence<String>()
        val seq = fence.nextSeq()
        fence.commitSuggest(
            seq = seq,
            candidates = listOf("the"),
            editorGeneration = 42L,
            sourceComposing = "teh",
        )

        assertTrue(fence.allowsAutoCommit(currentEditorGeneration = 42L, currentComposing = "teh"))
        assertFalse(
            fence.allowsAutoCommit(currentEditorGeneration = 43L, currentComposing = "teh"),
            "switching editor sessions must block auto-commit even if composing text happens to match",
        )
    }

    @Test
    fun `composing token drift blocks stale auto-commit`() {
        val fence = SuggestionStateFence<String>()
        val seq = fence.nextSeq()
        fence.commitSuggest(
            seq = seq,
            candidates = listOf("the"),
            editorGeneration = 42L,
            sourceComposing = "teh",
        )

        assertTrue(fence.allowsAutoCommit(currentEditorGeneration = 42L, currentComposing = "teh"))
        assertFalse(
            fence.allowsAutoCommit(currentEditorGeneration = 42L, currentComposing = "tehn"),
            "typing another letter must invalidate auto-commit computed for an older prefix",
        )
        assertFalse(
            fence.allowsAutoCommit(currentEditorGeneration = 42L, currentComposing = ""),
            "cleared composing token must not allow stale auto-commit",
        )
    }

    @Test
    fun `suggestDirectly allows auto-commit in same generation regardless of composing text but blocks on session switch`() {
        val fence = SuggestionStateFence<String>()
        fence.suggestDirectly(listOf("hello"), editorGeneration = 99L)

        assertTrue(fence.allowsAutoCommit(currentEditorGeneration = 99L, currentComposing = ""))
        assertTrue(fence.allowsAutoCommit(currentEditorGeneration = 99L, currentComposing = "anything"))
        assertFalse(fence.allowsAutoCommit(currentEditorGeneration = 100L, currentComposing = ""))
    }

    @Test
    fun `suggestionSnapshot returns seq and candidates atomically`() {
        val fence = SuggestionStateFence<String>()
        val seq = fence.nextSeq()
        fence.commitSuggest(seq, listOf("alpha", "beta"), editorGeneration = 1L, sourceComposing = "alp")
        val (snapSeq, snapList) = fence.suggestionSnapshot()
        assertEquals(seq, snapSeq)
        assertEquals(listOf("alpha", "beta"), snapList)
    }
}
