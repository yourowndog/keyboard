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

package dev.patrickgold.florisboard.ime.media.emoji

/**
 * Word lookups over the CLDR emoji annotations that ship with FlorisBoard
 * (`assets/ime/media/emoji/<lang>.txt`: name plus keyword list per emoji).
 *
 * Two jobs, both pure so they can be unit tested:
 * - [search] ranks emoji for a typed query on the emoji screen ("piz" finds 🍕).
 * - [predict] finds the emoji for one whole typed word, for the smart bar ("pizza" gives 🍕).
 *   It only takes exact word hits, so a half-typed word or a misspelling shows nothing.
 *
 * Only base emoji are indexed (no skin-tone variants); the caller swaps in the preferred tone.
 */
class EmojiIndex(emojis: List<Emoji>) {
    private class Entry(
        val emoji: Emoji,
        val order: Int,
        val name: String,
        val nameWords: List<String>,
        val keywords: List<String>,
    )

    private val entries: List<Entry> = emojis
        .filter { it.name.isNotBlank() }
        .distinctBy { it.value }
        .mapIndexed { i, emoji ->
            val name = emoji.name.lowercase()
            Entry(
                emoji = emoji,
                order = i,
                name = name,
                nameWords = words(name),
                keywords = emoji.keywords.map { it.lowercase() }.filter { it.isNotBlank() },
            )
        }

    /** Whole-word lookup: word -> entries, best first. Built once, used on every keystroke. */
    private val byWord: Map<String, List<Entry>> = HashMap<String, MutableList<Pair<Int, Entry>>>().also { map ->
        for (entry in entries) {
            val seen = HashSet<String>()
            fun add(word: String, score: Int) {
                if (word.isEmpty() || !seen.add(word)) return
                map.getOrPut(word) { mutableListOf() }.add(score to entry)
            }
            // The emoji *is* the word (🍕 "pizza", 🔥 "fire") beats the word being one of its tags.
            if (entry.nameWords.size == 1) add(entry.name, 3)
            for (kw in entry.keywords) if (!kw.contains(' ')) add(kw, if (kw == entry.name) 3 else 2)
            for (w in entry.nameWords) add(w, 1)
        }
    }.mapValues { (_, list) ->
        list.sortedWith(compareByDescending<Pair<Int, Entry>> { it.first }.thenBy { it.second.order })
            .map { it.second }
    }

    private val byValue: Map<String, Entry> = entries.associateBy { it.emoji.value }

    val size: Int get() = entries.size

    /**
     * Emoji for the query, best first. Every query word must match the start of a word in the
     * emoji's name or keywords. An exact name beats a name that starts with the query, which
     * beats a keyword hit.
     */
    fun search(query: String, limit: Int = 120): List<Emoji> {
        val tokens = words(query.lowercase())
        if (tokens.isEmpty()) return emptyList()
        val phrase = tokens.joinToString(" ")
        return entries.asSequence()
            .mapNotNull { entry ->
                var score = 0
                for (token in tokens) {
                    val s = tokenScore(entry, token)
                    if (s == 0) return@mapNotNull null
                    score += s
                }
                if (entry.name == phrase) score += 100
                else if (entry.name.startsWith(phrase)) score += 20
                if (entry.keywords.any { it == phrase }) score += 10
                entry to score
            }
            .sortedWith(compareByDescending<Pair<Entry, Int>> { it.second }.thenBy { it.first.order })
            .take(limit)
            .map { it.first.emoji }
            .toList()
    }

    private fun tokenScore(entry: Entry, token: String): Int {
        var best = 0
        for (w in entry.nameWords) {
            if (w == token) return 30
            if (w.startsWith(token)) best = maxOf(best, 15)
        }
        for (kw in entry.keywords) {
            for (w in words(kw)) {
                if (w == token) best = maxOf(best, 12)
                else if (w.startsWith(token)) best = maxOf(best, 5)
            }
        }
        return best
    }

    /**
     * Emoji that stand for [word] as typed, best first. Exact words only, with a plain English
     * plural fallback ("cats" -> 🐱). Short words and function words never predict: "on", "it",
     * "up" are CLDR keywords but nobody means 🔛 when typing them.
     */
    fun predict(word: String, limit: Int = 2): List<Emoji> {
        val w = word.lowercase().trim { !it.isLetterOrDigit() }
        if (w.isEmpty() || !w.all { it.isLetter() }) return emptyList()
        val chosen = (ChatWords[w] ?: singular(w)?.let { ChatWords[it] })?.let { byValue[it] }
        if (w.length < MinPredictLength || w in StopWords) return listOfNotNull(chosen?.emoji)
        val hits = byWord[w]
            ?: singular(w)?.let { byWord[it] }
            ?: emptyList()
        return (listOfNotNull(chosen) + hits).distinct().take(limit).map { it.emoji }
    }

    companion object {
        const val MinPredictLength = 3

        /** Common words that are also CLDR keywords but carry no emoji meaning when typed. */
        val StopWords: Set<String> = setOf(
            "the", "and", "for", "you", "are", "was", "but", "not", "can", "all", "any", "out", "off",
            "now", "new", "top", "end", "back", "soon", "free", "next", "with", "from", "this", "that",
            "have", "has", "had", "his", "her", "him", "she", "they", "them", "their", "our", "your",
            "what", "when", "where", "which", "who", "how", "why", "will", "would", "could", "should",
            "just", "like", "get", "got", "let", "may", "one", "two", "ten", "too", "yes", "also",
            "here", "there", "then", "than", "some", "more", "most", "very", "much", "into", "onto",
            "over", "under", "about", "after", "before", "down", "left", "right", "mark", "sign",
            "symbol", "button", "face", "person", "man", "woman", "people", "word", "square",
            "circle", "small", "large", "medium", "light", "dark", "white", "black", "other", "open",
            "closed", "public", "work", "day", "make", "made", "way", "point", "place", "real",
            "type", "number", "letter", "input", "information",
        )

        /**
         * Chat words whose obvious emoji CLDR doesn't rank first ("car" would be a railway car,
         * "love" a love hotel) or doesn't list at all ("lol"). Picked to match what phone
         * keyboards offer; checked before the annotation lookup.
         */
        val ChatWords: Map<String, String> = mapOf(
            "lol" to "😂", "haha" to "😂", "hahaha" to "😂", "lmao" to "🤣", "rofl" to "🤣",
            "love" to "❤️", "heart" to "❤️", "happy" to "😊", "sad" to "😢", "cry" to "😭",
            "crying" to "😭", "ok" to "👌", "okay" to "👌", "yes" to "👍", "good" to "👍",
            "great" to "👍", "nice" to "👌", "thanks" to "🙏", "thank" to "🙏", "please" to "🙏",
            "hi" to "👋", "hey" to "👋", "hello" to "👋", "bye" to "👋", "sorry" to "😔",
            "omg" to "😱", "wow" to "😮", "cool" to "😎", "idk" to "🤷", "shrug" to "🤷",
            "dead" to "💀", "angry" to "😠", "mad" to "😠", "hot" to "🥵", "cold" to "🥶",
            "sick" to "🤒", "tired" to "😴", "sleep" to "😴", "party" to "🎉", "congrats" to "🎉",
            "car" to "🚗", "money" to "💰", "cake" to "🎂", "music" to "🎵", "rain" to "🌧️",
            "snow" to "❄️", "cat" to "🐱", "dog" to "🐶", "eyes" to "👀", "fire" to "🔥",
            "hungry" to "🤤", "beer" to "🍺", "coffee" to "☕", "home" to "🏠", "work" to "💼",
        )

        private val splitter = Regex("[^\\p{L}\\p{N}+']+")

        fun words(text: String): List<String> = text.split(splitter).filter { it.isNotEmpty() }

        private fun singular(w: String): String? = when {
            w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
            w.length > 4 && (w.endsWith("ches") || w.endsWith("shes") || w.endsWith("xes")) -> w.dropLast(2)
            w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
            else -> null
        }
    }
}

/**
 * An [EmojiIndex] for a locale's annotation file, plus the skin-tone sets behind each base
 * emoji so a result can be shown or typed in the preferred tone. Falls back to English when the
 * locale has no annotations (root.txt carries no names).
 */
class LoadedEmojiIndex(data: EmojiData) {
    val setsByBase: Map<String, EmojiSet> = buildMap {
        for ((category, sets) in data.byCategory) {
            if (category == EmojiCategory.RECENTLY_USED) continue
            for (set in sets) putIfAbsent(set.emojis.first().value, set)
        }
    }
    val index = EmojiIndex(setsByBase.values.map { it.emojis.first() })

    fun setFor(emoji: Emoji): EmojiSet = setsByBase[emoji.value] ?: EmojiSet(listOf(emoji))

    companion object {
        private val cache = io.github.reactivecircus.cache4k.Cache.Builder().build<String, LoadedEmojiIndex>()

        suspend fun get(
            context: android.content.Context,
            locale: dev.patrickgold.florisboard.lib.FlorisLocale,
        ): LoadedEmojiIndex {
            return cache.get(locale.languageTag()) {
                val localized = EmojiData.get(context, locale)
                val loaded = LoadedEmojiIndex(localized)
                if (loaded.index.size > 0) loaded
                else LoadedEmojiIndex(EmojiData.get(context, "ime/media/emoji/en.txt"))
            }
        }
    }
}
