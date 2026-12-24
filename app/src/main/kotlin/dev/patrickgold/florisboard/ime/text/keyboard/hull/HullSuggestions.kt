package dev.patrickgold.florisboard.ime.text.keyboard.hull

import dev.patrickgold.florisboard.ime.nlp.SuggestionCandidate

/**
 * The three suggestion slots, arranged so the middle one is always the word space is about to
 * commit.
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
