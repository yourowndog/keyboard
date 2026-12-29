package dev.patrickgold.florisboard.ime.nlp.shared

import dev.patrickgold.florisboard.ime.core.KeyboardLayout

/**
 * The Gate of the correction pipeline: the single authority on whether the
 * top-ranked candidate may alter the user's typed text.
 *
 * The Retriever produces candidates, the Judge (NgramSuggestionEngine.rank)
 * only orders them, the Caser formats — and this policy alone decides commits.
 * Pure and dependency-free: derived clauses (change, casing fix, length) are
 * computed here; external facts (dictionary validity, personal-vocab
 * protection, blocked corrections, neural verdict) arrive as inputs so every
 * clause is unit-testable without Android or singletons.
 */
object CommitPolicy {

    /** Neural gate verdict, decoupled from NeuralScorer's types. */
    data class NeuralVerdict(
        val shouldFire: Boolean,
        /** The candidate the neural gate considers the intended correction. */
        val topTerm: String,
    )

    /** Low-level Gate input; production orchestration should use [CorrectionDecision]. */
    data class Input(
        /** Raw composing text as typed (trimmed). */
        val typed: String,
        /** Candidate text after the Caser applied casing. */
        val casedCandidate: String,
        /** Candidate text as ranked, before casing. */
        val rawCandidate: String,
        /** Typed word already exists in the dictionary (Valid Word Immunity). */
        val typedIsValidWord: Boolean,
        /**
         * Candidate has correction provenance. The historical name is retained
         * here; [CorrectionDecision] derives it from explicit provenance for
         * edits, segmentation, and the acknowledged legacy fallback.
         */
        val isEditDistanceCandidate: Boolean,
        /** ANTI_CORRECTIONS: user has explicitly blocked typed→candidate. */
        val isBlockedCorrection: Boolean,
        /** PERSONAL_VOCAB: typed word must never be autocorrected. */
        val typedIsProtectedVocab: Boolean,
        /**
         * Null means no low-level neural veto. [CorrectionDecision] preserves
         * whether that came from disabled scoring or a named bypass.
         */
        val neuralVerdict: NeuralVerdict?,
        /**
         * [CorrectionDecision] verified an exact static ContractionRules license
         * for this typed form and raw candidate (for example, dont → don't).
         * The verified license may replace a dictionary-valid token and stands
         * in for edit-distance provenance the shortcut path never had.
         */
        val isLicensedContraction: Boolean = false,
        /** A non-null contraction license was supplied but failed exact validation. */
        val hasInvalidContractionLicense: Boolean = false,
    )

    /** Everything that can veto a commit, in evaluation order. */
    enum class Blocker {
        /** Candidate is byte-identical to the typed text — nothing to commit. */
        NO_CHANGE,
        /** Supplied contraction-license evidence is incoherent or belongs elsewhere. */
        INVALID_CONTRACTION_LICENSE,
        /** Typed word is valid, and the candidate is a different word (not a casing fix). */
        VALID_WORD_IMMUNITY,
        /** Neural gate is live and either declined to fire or backs a different candidate. */
        NEURAL_VETO,
        /** User explicitly blocked this correction (ANTI_CORRECTIONS). */
        ANTI_CORRECTION,
        /** Typed word is protected personal vocabulary. */
        PROTECTED_VOCAB,
        /** Tokens containing digits are identifiers/data, not prose to rewrite. */
        NUMERIC_TOKEN,
        /** Signs alone are not a misspelled word: `__` became `to` once a third one was typed. */
        NO_LETTERS,
        /** Single letters are deliberate; only casing fixes may touch them. */
        TOO_SHORT,
        /** Prefix-only completion — a prediction, not a correction. */
        NOT_A_CORRECTION,
        /**
         * A word of two or more letters would collapse to one letter (`av` → `A`, `ir` → `I`).
         * `I` and `a` sit within two edits of every short slip; in the 2026-11 harvest 42% of
         * these were undone, against 3% for corrections overall.
         */
        SINGLE_LETTER_DESTINATION,
        /**
         * A word not typed in capitals would become a different all-caps acronym
         * (`uh` → `UHF`, `omfg` → `IMF`, `wth` → `ETH`). 37% of these were undone and the rest
         * were mostly wrong too (`mt` → `MTV`, `ur` → `URL`). Pure casing fixes are unaffected.
         */
        ACRONYM_DESTINATION,
    }

    fun shouldCommit(input: Input): Boolean = blockers(input).isEmpty()

    /**
     * Full verdict: empty list means commit. Order matches clause evaluation,
     * so the first entry is the primary reason a commit was withheld
     * ("right order but no auto-commit = Gate bug" starts here).
     */
    fun blockers(input: Input): List<Blocker> {
        val isChange = input.casedCandidate != input.typed
        val isCasingFix = input.casedCandidate.equals(input.typed, ignoreCase = true)
        val neuralAllows = input.neuralVerdict == null ||
            (input.neuralVerdict.shouldFire &&
                input.rawCandidate.equals(input.neuralVerdict.topTerm, ignoreCase = true))

        return buildList {
            if (!isChange) add(Blocker.NO_CHANGE)
            if (input.hasInvalidContractionLicense) add(Blocker.INVALID_CONTRACTION_LICENSE)
            if (input.typedIsValidWord && !isCasingFix && !input.isLicensedContraction) {
                add(Blocker.VALID_WORD_IMMUNITY)
            }
            if (!neuralAllows) add(Blocker.NEURAL_VETO)
            if (input.isBlockedCorrection) add(Blocker.ANTI_CORRECTION)
            if (input.typedIsProtectedVocab) add(Blocker.PROTECTED_VOCAB)
            if (isChange && input.typed.any { it.isDigit() } &&
                !isNumberRowSlip(input.typed, input.rawCandidate)
            ) add(Blocker.NUMERIC_TOKEN)
            if (isChange && input.typed.none { it.isLetterOrDigit() }) add(Blocker.NO_LETTERS)
            if (input.typed.length < 2 && !isCasingFix) add(Blocker.TOO_SHORT)
            if (!input.isEditDistanceCandidate && !isCasingFix && !input.isLicensedContraction) {
                add(Blocker.NOT_A_CORRECTION)
            }
            if (isChange && input.typed.length >= 2 && input.rawCandidate.count { it.isLetter() } == 1) {
                add(Blocker.SINGLE_LETTER_DESTINATION)
            }
            if (isChange && !isCasingFix && input.typed.any { it.isLetter() } &&
                isAcronym(input.rawCandidate) && !isAcronym(input.typed)) {
                add(Blocker.ACRONYM_DESTINATION)
            }
        }
    }

    private fun isAcronym(text: String): Boolean {
        val letters = text.filter { it.isLetter() }
        return letters.length >= 2 && letters.all { it.isUpperCase() }
    }

    /**
     * A single number-row fat-finger inside an otherwise alphabetic word
     * (sugg3stions → suggestions, 5his → this) is a typo, not an identifier.
     * Everything else containing a digit (742, PS2, v2, 3.14, H2O, hashes)
     * stays data. The typed token's shape and its relation to the candidate
     * are derived here from the strings themselves: exactly one digit, at
     * least 3 chars, candidate purely alphabetic and same length, differing
     * only at the digit position, and the replacement letter must sit
     * adjacent to that digit on the keyboard.
     */
    private fun isNumberRowSlip(typed: String, candidate: String): Boolean {
        if (typed.length < 3 || typed.length != candidate.length) return false
        if (typed.count { it.isDigit() } != 1) return false
        if (!candidate.all { it.isLetter() }) return false
        val digitIdx = typed.indexOfFirst { it.isDigit() }
        for (i in typed.indices) {
            if (i == digitIdx) continue
            if (!typed[i].equals(candidate[i], ignoreCase = true)) return false
        }
        return KeyboardLayout.isAdjacent(typed[digitIdx], candidate[digitIdx])
    }
}
