package dev.patrickgold.florisboard.ime.text.keyboard.hull

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.patrickgold.florisboard.ime.nlp.SuggestionCandidate
import kotlin.math.roundToInt

/**
 * The three suggestion slots, arranged so the middle one is always the word space is about to
 * commit. The commit line and the window in the space bar show the same word.
 */
internal data class HullSuggestions(
    val left: SuggestionCandidate?,
    val middle: SuggestionCandidate?,
    val right: SuggestionCandidate?,
    /** What space commits; empty when there is no word yet. */
    val commits: String,
    /** Space will replace the typed word with [commits]. */
    val willFix: Boolean,
) {
    companion object {
        fun of(candidates: List<SuggestionCandidate>, typed: String): HullSuggestions {
            if (typed.isBlank()) {
                // Predictions for the next word: the best one in the middle, none of them committed.
                return HullSuggestions(
                    candidates.getOrNull(1), candidates.getOrNull(0), candidates.getOrNull(2), "", false,
                )
            }
            val own = candidates.firstOrNull { it.text.toString() == typed }
            val fix = candidates.firstOrNull { it.isEligibleForAutoCommit && it.text.toString() != typed }
            val middle = fix ?: own
            // A fix keeps the typed word on the left, one tap away.
            val sides = (if (fix != null) listOfNotNull(own) else emptyList()) +
                candidates.filter { it !== own && it !== fix }
            return HullSuggestions(
                left = sides.getOrNull(0),
                middle = middle,
                right = sides.getOrNull(1),
                commits = fix?.text?.toString() ?: typed,
                willFix = fix != null,
            )
        }
    }
}

/**
 * The hull's live instruments: typing speed, the rhythm of the last eight taps, and how high or low
 * on its key the last tap landed. Measured from touches as they happen, kept in memory only.
 */
internal object HullReadout {
    const val BEATS = 8
    private const val WINDOW = 24
    private const val PAUSE_MS = 3_000L

    private val taps = ArrayDeque<Long>()

    /** Words per minute over the last [WINDOW] characters, or null before enough were typed. */
    var wpm by mutableStateOf<Int?>(null)
        private set

    /** Lit dots (0 to 5) for each of the last [BEATS] characters, newest last: quicker lights more. */
    var beats by mutableStateOf(List(BEATS) { 0 })
        private set

    /** Where the last tap landed on its key: -1 at the top edge, 1 at the bottom. */
    var drift by mutableStateOf(0f)
        private set

    fun onCharacterDown(drift: Float, now: Long = SystemClock.uptimeMillis()) {
        this.drift = drift.coerceIn(-1f, 1f)
        val gap = taps.lastOrNull()?.let { now - it }
        if (gap != null && gap > PAUSE_MS) taps.clear()
        taps.addLast(now)
        if (taps.size > WINDOW) taps.removeFirst()
        beats = beats.drop(1) + beatFor(gap)
        wpm = wordsPerMinute(taps) ?: wpm
    }

    /** Pure, for tests. */
    fun beatFor(gapMs: Long?): Int = if (gapMs == null) 1 else (630f / (gapMs + 60)).roundToInt().coerceIn(1, 5)

    /** Pure, for tests: five characters are a word. */
    fun wordsPerMinute(taps: List<Long>): Int? {
        if (taps.size < 5) return null
        val minutes = (taps.last() - taps.first()) / 60_000f
        if (minutes <= 0f) return null
        return ((taps.size - 1) / 5f / minutes).roundToInt().coerceAtMost(199)
    }
}
