package dev.patrickgold.florisboard.ime.nlp.shared

import android.content.Context
import java.util.Locale

/**
 * What this person says next, from their own typing: ranked followers of the last two words,
 * then of the last word. Read-only; the nightly run on Titan writes it (invariant 1: nothing
 * is learned on the device).
 *
 * Line format: `context<TAB>next next next`, best first, where context is one or two words.
 */
class NextWordsState {
    private val followers = HashMap<String, List<String>>()

    fun size(): Int = followers.size

    fun merge(lines: Sequence<String>) {
        for (line in lines) {
            val tab = line.indexOf('\t')
            if (tab <= 0) continue
            val words = line.substring(tab + 1).split(' ').filter { it.isNotBlank() }
            if (words.isNotEmpty()) followers[line.substring(0, tab)] = words
        }
    }

    /**
     * Up to [max] next words. Two words of context beat one, and [fallback] (the packaged
     * word pairs) fills whatever is left.
     */
    fun predict(prev2: String?, prev: String?, max: Int, fallback: List<String>): List<String> {
        val last = prev?.lowercase(Locale.ROOT) ?: return emptyList()
        val pair = prev2?.let { followers["${it.lowercase(Locale.ROOT)} $last"] }.orEmpty()
        return (pair + followers[last].orEmpty() + fallback).distinct().take(max)
    }
}

/** Process-wide [NextWordsState] loaded from [ASSET_PATH]; empty in a build without it. */
object NextWords {
    const val ASSET_PATH = "ime/personal/next_words.tsv"

    @Volatile
    var state: NextWordsState = NextWordsState()
        private set

    fun init(context: Context) {
        val appContext = context.applicationContext ?: context
        Thread({
            runCatching {
                val fresh = NextWordsState()
                appContext.assets.open(ASSET_PATH).bufferedReader().useLines { fresh.merge(it) }
                state = fresh
                android.util.Log.i("NextWords", "loaded ${fresh.size()} contexts from $ASSET_PATH")
            }.onFailure {
                if (it is java.io.FileNotFoundException) {
                    android.util.Log.i("NextWords", "no $ASSET_PATH in this build")
                } else {
                    android.util.Log.e("NextWords", "load failed", it)
                }
            }
        }, "NextWords").apply { isDaemon = true }.start()
    }
}
