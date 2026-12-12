/*
 * Copyright (C) 2026 The OmniBoard Contributors
 *
 * Whole entries the person keeps typing into the same app field (Samsara unit numbers and
 * plates, a yard name, "No cams"), built offline from the keystroke harvest and packed into the
 * APK. Nothing here is learned or written on the device.
 */
package dev.patrickgold.florisboard.ime.nlp.shared

import android.content.Context
import java.util.Locale

/** One recall chip: [entry] replaces the last [replaceLength] characters before the cursor. */
data class RecallMatch(val entry: String, val replaceLength: Int)

/**
 * Pure, Android-free view of the field recall asset built by
 * `tools/keylog_archive/field_recall.py`.
 *
 * Fields are named by app package and hint text: React Native apps such as Samsara Driver give a
 * field a new id on every screen, so the hint is the only stable name it has. An app's `*` rows
 * are its entries from every field, offered after the focused field's own.
 *
 * What the chip replaces is the text typed since the start of the field or the last sentence
 * end, so a chip offered while "vv" is typed turns it into "Vvm2589" instead of appending to
 * it. In an empty field the best entries show straight away; that is the one-tap case.
 */
class FieldRecallState {
    private val byField = HashMap<String, MutableList<Pair<String, Double>>>()

    @Synchronized
    fun size(): Int = byField.values.sumOf { it.size }

    /** Line format: `app<TAB>hint<TAB>entry<TAB>weight`; `#` lines are comments. */
    @Synchronized
    fun merge(lines: Sequence<String>) {
        for (line in lines) {
            if (line.isBlank() || line.startsWith("#")) continue
            val p = line.split('\t')
            if (p.size < 3) continue
            val app = p[0].trim()
            val hint = p[1].trim()
            val entry = p[2].trim()
            if (app.isEmpty() || entry.isEmpty()) continue
            val weight = p.getOrNull(3)?.trim()?.toDoubleOrNull() ?: 1.0
            byField.getOrPut(key(app, hint)) { ArrayList() } += entry to weight
        }
        for (list in byField.values) list.sortByDescending { it.second }
    }

    /**
     * Entries for the field ([app], [hint]) whose start matches what was typed in it so far
     * ([textBeforeCursor]), best first, at most [limit]. An entry already typed out in full is
     * not offered again.
     */
    @Synchronized
    fun lookup(app: String?, hint: String?, textBeforeCursor: CharSequence, limit: Int = 3): List<RecallMatch> {
        if (app.isNullOrEmpty() || limit <= 0) return emptyList()
        val segment = currentSegment(textBeforeCursor.toString())
        // Only the start of a field or of a sentence: a recall chip in the middle of a
        // sentence would fight the word suggestions for no gain.
        if (segment == null) return emptyList()
        val typed = segment.trimStart()
        val needle = normalize(typed)
        val out = ArrayList<RecallMatch>(limit)
        val seen = HashSet<String>()
        val lists = listOfNotNull(byField[key(app, hint?.trim().orEmpty())], byField[key(app, ALL_FIELDS)])
        for (list in lists) {
            for ((entry, _) in list) {
                val low = normalize(entry)
                if (!seen.add(low)) continue
                if (!low.startsWith(needle) || low == needle) continue
                out += RecallMatch(entry, typed.length)
                if (out.size >= limit) return out
            }
        }
        return out
    }

    companion object {
        const val ALL_FIELDS = "*"
        private const val MAX_SEGMENT = 80
        private val SENTENCE_END = charArrayOf('.', '!', '?', '\n')

        private fun key(app: String, hint: String) = app + '\u0000' + hint

        private fun normalize(s: String): String =
            s.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

        /**
         * The text typed since the field start or the last sentence end, or null when that is
         * too long to be the start of an entry. Leading spaces are kept so the caller can
         * measure what to replace; a segment of only spaces counts as empty.
         */
        fun currentSegment(textBeforeCursor: String): String? {
            val cut = textBeforeCursor.lastIndexOfAny(SENTENCE_END)
            val segment = if (cut >= 0) textBeforeCursor.substring(cut + 1) else textBeforeCursor
            if (segment.isBlank()) return ""
            // An empty field after a sentence end still needs the space before the next word.
            if (cut >= 0 && textBeforeCursor[cut] != '\n' && !segment.first().isWhitespace()) return null
            val trimmed = segment.trimStart()
            if (trimmed.length > MAX_SEGMENT) return null
            return trimmed
        }
    }
}

/**
 * Process-wide, read-only recall asset loaded from [ASSET_PATH]. The asset is written by
 * `tools/keylog_archive/field_recall.py` into the gitignored `private-assets/` folder. Without
 * it nothing is offered and the keyboard behaves as it would for anyone.
 */
object FieldRecall {
    const val ASSET_PATH = "ime/personal/field_recall.tsv"

    @Volatile
    var state: FieldRecallState = FieldRecallState()
        private set

    fun init(context: Context) {
        val appContext = context.applicationContext ?: context
        Thread({
            runCatching {
                val fresh = FieldRecallState()
                appContext.assets.open(ASSET_PATH).bufferedReader().useLines { fresh.merge(it) }
                state = fresh
                android.util.Log.i("FieldRecall", "loaded ${fresh.size()} entries from $ASSET_PATH")
            }.onFailure {
                if (it is java.io.FileNotFoundException) {
                    android.util.Log.i("FieldRecall", "no $ASSET_PATH in this build")
                } else {
                    android.util.Log.e("FieldRecall", "load failed", it)
                }
            }
        }, "FieldRecall").apply { isDaemon = true }.start()
    }

    fun lookup(app: String?, hint: String?, textBeforeCursor: CharSequence, limit: Int = 3): List<RecallMatch> =
        state.lookup(app, hint, textBeforeCursor, limit)
}
