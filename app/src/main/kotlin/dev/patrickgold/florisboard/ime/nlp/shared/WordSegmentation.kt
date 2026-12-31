package dev.patrickgold.florisboard.ime.nlp.shared

import dev.patrickgold.florisboard.ime.core.KeyboardLayout
import kotlin.math.ln

/**
 * Conservative recovery for a single missing space, covering both ways one goes
 * missing: omitted entirely (`inthe` -> `in the`) and *replaced* by a letter
 * (`whatnis` -> `what is`, where the spacebar was missed and a neighbouring key
 * registered instead).
 *
 * The substituted case is not a special rule for particular letters. It is
 * licensed by the same spatial model that governs every other fat-finger: the
 * dropped character must be a plausible mis-hit of the spacebar per
 * [KeyboardLayout]. Missing space and mistyped space are one error class.
 */
object WordSegmentation {
    private const val MIN_JOINED_LENGTH = 5
    private const val MAX_JOINED_LENGTH = 24
    private const val MIN_PART_LENGTH = 2
    private const val HABIT_MIN_USES = 30
    private const val HABIT_MIN_USES_SHORT = 100
    private const val LONE_I_USES = 10_000
    private const val RIVAL_MIN_USES = 5
    private const val HABIT_MARGIN = 5.0

    /**
     * Returns a correction only when exactly one split is supported by both the dictionary
     * and observed bigram data. Ambiguous or merely possible splits are intentionally ignored.
     */
    fun findUniqueHighConfidence(
        input: String,
        isWord: (String) -> Boolean,
        hasBigram: (String, String) -> Boolean,
    ): String? {
        if (input.length !in MIN_JOINED_LENGTH..MAX_JOINED_LENGTH || input.any { !it.isLetter() }) {
            return null
        }

        val normalized = input.lowercase()
        if (isWord(normalized)) return null

        val supported = buildList {
            // The space was omitted: every typed character is kept.
            for (splitAt in MIN_PART_LENGTH..normalized.length - MIN_PART_LENGTH) {
                val left = normalized.substring(0, splitAt)
                val right = normalized.substring(splitAt)
                if (isWord(left) && isWord(right) && hasBigram(left, right)) {
                    add("$left $right")
                }
            }
            // The space was mistyped: one character is dropped, but only where
            // that character is a credible mis-hit of the spacebar.
            for (glueAt in MIN_PART_LENGTH..normalized.length - MIN_PART_LENGTH - 1) {
                if (!KeyboardLayout.isAdjacent(normalized[glueAt], ' ')) continue
                val left = normalized.substring(0, glueAt)
                val right = normalized.substring(glueAt + 1)
                if (right.length < MIN_PART_LENGTH) continue
                if (isWord(left) && isWord(right) && hasBigram(left, right)) {
                    add("$left $right")
                }
            }
        }.distinct()

        // Still exactly one reading, or nothing. Adding a second way for a space
        // to go missing must not become a second way to guess wrong.
        return supported.singleOrNull()
    }

    /**
     * Second chance for a missed space when the packaged word pairs have never seen the pair:
     * both halves are words this person uses all the time (`lunchor` -> `lunch or`,
     * `lolhow` -> `lol how`). In the 2026-12 harvest these were left joined or, worse,
     * "corrected" to one half or a stranger (`lunch`, `follow`).
     *
     * [useCount] is the personal count. A half needs [HABIT_MIN_USES], or
     * [HABIT_MIN_USES_SHORT] when either half has two letters; a lone trailing `i` counts as
     * habitual. A split is refused when the token is one edit from a word in regular use
     * (`nother` is mother, not "not her"), and when two splits are about as likely.
     */
    fun findFromHabit(
        input: String,
        isWord: (String) -> Boolean,
        useCount: (String) -> Int,
    ): String? {
        if (input.length !in MIN_JOINED_LENGTH..MAX_JOINED_LENGTH || input.any { !it.isLetter() }) return null
        val typed = input.lowercase()
        if (isWord(typed)) return null

        var best: String? = null
        var bestScore = 0.0
        var secondScore = 0.0
        for (splitAt in MIN_PART_LENGTH until typed.length) {
            val left = typed.substring(0, splitAt)
            val right = typed.substring(splitAt)
            if (right.length == 1 && right != "i") continue
            val leftUses = useCount(left)
            val rightUses = if (right == "i") LONE_I_USES else useCount(right)
            val need = if (left.length == 2 || right.length == 2) HABIT_MIN_USES_SHORT else HABIT_MIN_USES
            if (minOf(leftUses, rightUses) < need) continue
            if (!isWord(left) || (right != "i" && !isWord(right))) continue
            val score = ln(leftUses.toDouble()) + ln(rightUses.toDouble())
            if (score > bestScore) {
                secondScore = bestScore
                bestScore = score
                best = "$left $right"
            } else {
                secondScore = maxOf(secondScore, score)
            }
        }
        if (best == null || bestScore - secondScore < ln(HABIT_MARGIN)) return null

        val droppedSpaceBeforeI = typed.endsWith("i") && useCount(typed.dropLast(1)) >= HABIT_MIN_USES
        if (!droppedSpaceBeforeI &&
            PersonalLexiconState.oneEditVariants(typed).any { useCount(it) >= RIVAL_MIN_USES }
        ) return null
        return best
    }

    fun applyCasing(typed: String, segmented: String, isSentenceStart: Boolean): String {
        return when {
            typed.all { !it.isLetter() || it.isUpperCase() } -> segmented.uppercase()
            isSentenceStart || typed.firstOrNull()?.isUpperCase() == true ->
                segmented.replaceFirstChar { it.titlecase() }
            else -> segmented
        }
    }
}
