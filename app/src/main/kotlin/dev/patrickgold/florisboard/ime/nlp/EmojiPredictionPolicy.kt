/*
 * Copyright (C) 2026 OmniBoard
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

/**
 * Where a smart bar emoji prediction comes from and where it sits on the strip.
 *
 * The word is the one being typed, or the word just finished when the cursor sits right after
 * it and one space. The emoji takes the third slot so the typed word and the top correction
 * keep the first two, and it is never the autocorrect pick.
 */
object EmojiPredictionPolicy {
    const val Slot = 2

    fun wordFor(composing: CharSequence, textBefore: CharSequence): String? {
        val typed = composing.toString()
        if (typed.isNotBlank()) return typed.trim()
        val before = textBefore.toString()
        // Only straight after "word " (one space): later on the emoji would be a non sequitur.
        if (before.length < 2 || before.last() != ' ' || before[before.length - 2].isWhitespace()) return null
        val word = before.dropLast(1).takeLastWhile { !it.isWhitespace() }
        return word.takeIf { it.isNotEmpty() }
    }

    fun <T> insert(candidates: List<T>, prediction: T, leading: Int = 0): List<T> {
        val at = (leading + Slot).coerceAtMost(candidates.size)
        return candidates.toMutableList().apply { add(at, prediction) }
    }
}
