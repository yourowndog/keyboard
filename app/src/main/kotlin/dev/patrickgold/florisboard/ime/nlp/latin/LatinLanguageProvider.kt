/*
 * Copyright (C) 2022-2025 The FlorisBoard Contributors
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

package dev.patrickgold.florisboard.ime.nlp.latin

import android.content.Context
import android.util.Log
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.appContext
import dev.patrickgold.florisboard.ime.core.Subtype
import dev.patrickgold.florisboard.ime.editor.EditorContent
import dev.patrickgold.florisboard.ime.nlp.NeuralScorer
import dev.patrickgold.florisboard.ime.nlp.gate.CorrectionGate
import dev.patrickgold.florisboard.ime.nlp.gate.CorrectionGateAsset
import dev.patrickgold.florisboard.ime.nlp.gate.GateTap
import dev.patrickgold.florisboard.ime.nlp.SuggestionRequest
import dev.patrickgold.florisboard.ime.nlp.SpellingProvider
import dev.patrickgold.florisboard.ime.nlp.SmolLMClient
import dev.patrickgold.florisboard.ime.nlp.SymSpellManager

import dev.patrickgold.florisboard.ime.nlp.SpellingResult
import dev.patrickgold.florisboard.ime.nlp.SuggestionCandidate
import dev.patrickgold.florisboard.ime.nlp.SuggestionProvider
import dev.patrickgold.florisboard.ime.nlp.WordSuggestionCandidate
import dev.patrickgold.florisboard.ime.nlp.shared.BigramTable
import dev.patrickgold.florisboard.ime.nlp.shared.CandidateProvenance
import dev.patrickgold.florisboard.ime.nlp.shared.CommitCandidateEvidence
import dev.patrickgold.florisboard.ime.nlp.shared.CommitPolicy
import dev.patrickgold.florisboard.ime.nlp.shared.CommitRequestEvidence
import dev.patrickgold.florisboard.ime.nlp.shared.CorrectionDecision
import dev.patrickgold.florisboard.ime.nlp.shared.FallbackCorrection
import dev.patrickgold.florisboard.ime.nlp.shared.NeuralEvidence
import dev.patrickgold.florisboard.ime.nlp.shared.ShortcutCorrection
import dev.patrickgold.florisboard.ime.nlp.shared.TypedLexicalStatus
import dev.patrickgold.florisboard.ime.nlp.shared.PersonalLexicon
import dev.patrickgold.florisboard.ime.nlp.shared.ComposingTouchTrace
import dev.patrickgold.florisboard.ime.nlp.shared.WordSegmentation
import dev.patrickgold.florisboard.lib.devtools.flogDebug
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class LatinLanguageProvider(context: Context) : SpellingProvider, SuggestionProvider {
    companion object {
        // Default user ID used for all subtypes, unless otherwise specified.
        // See `ime/core/Subtype.kt` Line 210 and 211 for the default usage
        const val ProviderId = "org.florisboard.nlp.providers.latin"

        /** Logcat tag answering "which engine path ran?" for live diagnosis. */
        private const val AUTOCORRECT_PATH_TAG = "AutocorrectPath"

        private const val ENGINE_RECOVERY_COOLDOWN_MS = 30_000L
    }

    private val appContext by context.appContext()
    private val prefs by FlorisPreferenceStore


    private var ngramEngine: dev.patrickgold.florisboard.ime.nlp.NgramSuggestionEngine? = null
    private var neuralScorer: NeuralScorer? = null
    @Volatile private var correctionGate: CorrectionGate? = null
    private var correctionGateLoadAttempted = false
    private val gateGeneration = java.util.concurrent.atomic.AtomicLong()
    private val gateExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "CorrectionGate").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }

    /**
     * Rate limit for re-attempting the engine load from suggest() after a
     * failed init. A session whose preload threw (install churn, memory
     * pressure) would otherwise stay silently in the SymSpell-only fallback
     * until the next subtype switch or app restart.
     */
    private var lastEngineRecoveryAttemptMs = 0L

    /**
     * Last neural shadow decision + ngram top pick, exposed for NlpManager to persist
     * to JSONL through the privacy-safe (editor-aware) harvest path.
     * Cleared after each read to avoid stale repeats.
     */
    data class NeuralSnapshot(
        val typed: String,
        val prevWord: String?,
        val ngramTop: String?,
        val decision: NeuralScorer.Decision,
        val policyBlockers: List<String>,
    )
    @Volatile var lastNeuralSnapshot: NeuralSnapshot? = null
        private set

    /** Consume the snapshot (returns it and clears). */
    fun consumeNeuralSnapshot(): NeuralSnapshot? {
        val snap = lastNeuralSnapshot
        lastNeuralSnapshot = null
        return snap
    }

    fun isNgramEngineReady(): Boolean = ngramEngine != null
    fun getNgramUnigramCount(): Int = ngramEngine?.unigramLogFreq?.size ?: 0

    override val providerId = ProviderId

    override suspend fun create() {
        // Here we initialize our provider, set up all things which are not language dependent.
    }

    override suspend fun preload(subtype: Subtype) = withContext(Dispatchers.IO) {
        // Here we have the chance to preload dictionaries and prepare a neural network for a specific language.
        // Is kept in sync with the active keyboard subtype of the user, however a new preload does not necessary mean
        // the previous language is not needed anymore (e.g. if the user constantly switches between two subtypes)

        // To read a file from the APK assets the following methods can be used:
        // appContext.assets.open()
        // appContext.assets.reader()
        // appContext.assets.bufferedReader()
        // appContext.assets.readText()
        // To copy an APK file/dir to the file system cache (appContext.cacheDir), the following methods are available:
        // appContext.assets.copy()
        // appContext.assets.copyRecursively()

        // The subtype we get here contains a lot of data, however we are only interested in subtype.primaryLocale and
        // subtype.secondaryLocales.

        // SymSpell handles all suggestions/corrections - legacy dictionary code removed

        // Only unigrams are retained by the engine; bigrams stay in BigramTable.
        // preload() fires on every subtype switch; both loads below are subtype-independent,
        // so load once and keep. Reloading here previously leaked the replaced ONNX session
        // and re-parsed the full unified dictionary each time.
        if (ngramEngine == null) {
            dev.patrickgold.florisboard.ime.nlp.MemProfiler.log("provider:ngram_load_start")
            try {
                // Share the repository's log-frequency map by reference instead of
                // re-parsing the unified dictionary into a second 47MB copy.
                dev.patrickgold.florisboard.ime.nlp.shared.DictionaryRepository.ensureLoaded(appContext)
                ngramEngine = dev.patrickgold.florisboard.ime.nlp.NgramSuggestionEngine(
                    unigramLogFreq = dev.patrickgold.florisboard.ime.nlp.shared.DictionaryRepository.logFrequencies,
                )
                dev.patrickgold.florisboard.lib.devtools.flogInfo { "NgramSuggestionEngine loaded successfully" }
            } catch (e: Exception) {
                dev.patrickgold.florisboard.lib.devtools.flogError { "Failed to load NgramEngine: ${e.message}" }
            }
            dev.patrickgold.florisboard.ime.nlp.MemProfiler.log("provider:ngram_load_done")
        }

        if (!correctionGateLoadAttempted &&
            dev.patrickgold.florisboard.ime.nlp.shared.DictionaryRepository.isLoaded
        ) {
            correctionGateLoadAttempted = true
            correctionGate = CorrectionGateAsset.load(appContext)
        }

        if (neuralScorer == null) {
            neuralScorer = NeuralScorer.load(appContext)
            dev.patrickgold.florisboard.ime.nlp.MemProfiler.log("provider:neural_session_loaded")
        }
    }

    override suspend fun spell(
        subtype: Subtype,
        word: String,
        precedingWords: List<String>,
        followingWords: List<String>,
        maxSuggestionCount: Int,
        allowPossiblyOffensive: Boolean,
        isPrivateSession: Boolean,
    ): SpellingResult {
        return when (word.lowercase()) {
            // Use typo for typing errors
            "typo" -> SpellingResult.typo(arrayOf("typo1", "typo2", "typo3"))
            // Use grammar error if the algorithm can detect this. On Android 11 and lower grammar errors are visually
            // marked as typos due to a lack of support
            "gerror" -> SpellingResult.grammarError(arrayOf("grammar1", "grammar2", "grammar3"))
            // Use valid word for valid input
            else -> SpellingResult.validWord()
        }
    }

    override suspend fun suggest(
        subtype: Subtype,
        content: EditorContent,
        maxCandidateCount: Int,
        allowPossiblyOffensive: Boolean,
        isPrivateSession: Boolean,
    ): List<SuggestionCandidate> {
        val currentWordRaw = content.composingText.toString().trim()
        val textBeforeSelection = content.textBeforeSelection
        val textBeforeCurrentWord = if (textBeforeSelection.endsWith(currentWordRaw)) {
            textBeforeSelection.dropLast(currentWordRaw.length)
        } else {
            textBeforeSelection
        }
        val previousWords = wordsBefore(textBeforeCurrentWord, max = 2)
        val previousWord = previousWords.lastOrNull()
        val previous2Word = if (previousWord == null) null else previousWords.dropLast(1).lastOrNull()
        // If there is no composing text, surface next-word bigram predictions.
        // For single chars like "i", fall through to engine for correction (i -> I).
        if (currentWordRaw.isBlank()) {
            val nextWords = dev.patrickgold.florisboard.ime.nlp.SymSpellManager.nextWordPredictions(previousWord, previous2Word)
            if (nextWords.isNotEmpty()) {
                return nextWords.map { word ->
                    val casedText = SymSpellManager.applyPredictedCasing(
                        typed = currentWordRaw,
                        suggestion = word,
                        textBeforeSelection = textBeforeCurrentWord
                    )
                    WordSuggestionCandidate(
                        text = casedText,
                        secondaryText = null,
                        isEligibleForAutoCommit = false, // Don't auto-commit predictions
                        sourceProvider = this
                    )
                }
            }
            return emptyList()
        }

        // Shortcut resolution and evidence assembly are pure and shared with the
        // asset-backed pipeline tests. Personal vetoes remain real Gate inputs.
        val shortcutIsProtected = dev.patrickgold.florisboard.ime.nlp.PersonalPreferences
            .isProtectedFromAutocorrect(currentWordRaw)
        val shortcut = ShortcutCorrection.resolve(
            typed = currentWordRaw,
            isSentenceStart = dev.patrickgold.florisboard.ime.nlp.shared.CasingUtils
                .isAtSentenceStart(textBeforeCurrentWord),
            typedLexicalStatus = lexicalStatus(isKnownWord(currentWordRaw)),
            typedIsProtectedVocab = shortcutIsProtected,
            isBlockedCorrection = { candidate ->
                dev.patrickgold.florisboard.ime.nlp.PersonalPreferences
                    .isAntiCorrection(currentWordRaw, candidate)
            },
        )
        val shouldReturnShortcut = shortcut != null &&
            (shortcut.provenance == CandidateProvenance.CASING_RULE ||
                (!shortcutIsProtected && !shortcut.isBlockedCorrection))
        if (shortcut != null && shouldReturnShortcut) {
            return listOf(
                WordSuggestionCandidate(
                    text = shortcut.casedCandidate,
                    secondaryText = null,
                    isEligibleForAutoCommit = shortcut.decision.shouldCommit,
                    sourceProvider = this,
                ),
            )
        }

        // DELEGATE TO NEW ENGINE (Brain Transplant)
        // 1. Retrieve candidates from SymSpell (The Retriever)
        //    - Prefix candidates: words starting with what user typed (autocomplete)
        //    - Edit-distance candidates: typo corrections
        // Recover one omitted space only when the dictionary and harvested bigram table
        // identify exactly one plausible split. A merely possible pair is not enough
        // evidence to alter typed text.
        val segmented = WordSegmentation.findUniqueHighConfidence(
            input = currentWordRaw,
            isWord = ::isKnownWord,
            hasBigram = { left, right -> BigramTable.get()?.hasHit(left, right) == true },
        ) ?: WordSegmentation.findFromHabit(
            input = currentWordRaw,
            isWord = ::isKnownWord,
            useCount = PersonalLexicon::count,
        )
        if (segmented != null &&
            !dev.patrickgold.florisboard.ime.nlp.PersonalPreferences.isProtectedFromAutocorrect(currentWordRaw)
        ) {
            val casedSegmented = WordSegmentation.applyCasing(
                typed = currentWordRaw,
                segmented = segmented,
                isSentenceStart = dev.patrickgold.florisboard.ime.nlp.shared.CasingUtils.isAtSentenceStart(textBeforeCurrentWord),
            )
            val isBlocked = dev.patrickgold.florisboard.ime.nlp.PersonalPreferences.isAntiCorrection(
                currentWordRaw,
                casedSegmented,
            )
            val neuralIsLive = prefs.suggestion.useNeuralScorer.get()
            val requestEvidence = CommitRequestEvidence(
                typed = currentWordRaw,
                typedLexicalStatus = TypedLexicalStatus.NOT_KNOWN_WORD,
                typedIsProtectedVocab = false,
                // The model was not trained on multi-word candidates. If the Gate is live,
                // show this candidate for tapping without bypassing its veto.
                neuralEvidence = if (neuralIsLive) {
                    NeuralEvidence.UnsupportedCandidate
                } else {
                    NeuralEvidence.Disabled
                },
            )
            val decision = CorrectionDecision.evaluate(
                request = requestEvidence,
                candidate = CommitCandidateEvidence(
                    raw = segmented,
                    cased = casedSegmented,
                    provenance = CandidateProvenance.SEGMENTATION,
                    isBlockedCorrection = isBlocked,
                ),
            )
            return listOf(
                WordSuggestionCandidate(
                    text = casedSegmented,
                    secondaryText = null,
                    isEligibleForAutoCommit = decision.shouldCommit,
                    sourceProvider = this,
                )
            )
        }

        val prefixCandidates = dev.patrickgold.florisboard.ime.nlp.SymSpellManager.findPrefixCandidates(
            currentWordRaw, previousWord, limit = 10
        ).filterNot { candidate ->
            dev.patrickgold.florisboard.ime.nlp.PersonalPreferences.isAntiCorrection(
                currentWordRaw,
                candidate.term,
            )
        }
        val editCandidates = dev.patrickgold.florisboard.ime.nlp.SymSpellManager
            .findCandidates(currentWordRaw)
            .filterNot { candidate ->
                dev.patrickgold.florisboard.ime.nlp.PersonalPreferences.isAntiCorrection(
                    currentWordRaw,
                    candidate.term,
                )
            }
        
        // Merge and deduplicate by term. Edit candidates FIRST: prefix candidates carry
        // distance = 0 ("perfect prefix match"), so if the prefix copy of a word survives
        // dedup it enters the ranker posing as an exact match and junk completions beat
        // real corrections (dure -> Durex over sure). The edit copy has the true distance.
        val seenTerms = mutableSetOf<String>()
        val rawCandidates = (editCandidates + prefixCandidates).filter { candidate ->
            seenTerms.add(candidate.term.lowercase())
        }
        // Completions are predictions, not corrections: they may be shown (and tapped),
        // but only edit-distance candidates may ever auto-commit (iOS/Gboard behavior).
        val editTerms = editCandidates.mapTo(mutableSetOf()) { it.term.lowercase() }
        
        // 2. Rank using NgramEngine (The Judge)
        if (ngramEngine == null) {
            val now = System.currentTimeMillis()
            if (now - lastEngineRecoveryAttemptMs >= ENGINE_RECOVERY_COOLDOWN_MS) {
                lastEngineRecoveryAttemptMs = now
                android.util.Log.w(AUTOCORRECT_PATH_TAG, "ngramEngine null at suggest(); retrying engine load")
                preload(subtype)
            }
        }
        val engine = ngramEngine
        if (engine != null) {
            // Map SymSpell items to (Term, Distance) pairs
            val mappedCandidates = rawCandidates.map { candidate -> candidate.term to candidate.distance }
            val ngramRanked = engine.rank(
                mappedCandidates,
                currentWordRaw,
                previousWord,
                touches = ComposingTouchTrace.snapshotFor(currentWordRaw),
            )
            val editOnlyCandidates = editCandidates.map { candidate -> candidate.term to candidate.distance }
            val neuralDecision = neuralScorer?.scoreCandidates(
                typed = currentWordRaw,
                prevWord = previousWord,
                prev2Word = previous2Word,
                candidates = neuralCandidates(
                    typed = currentWordRaw,
                    rawCandidates = editOnlyCandidates,
                    engine = engine,
                    prevWord = previousWord,
                ),
                threshold = prefs.suggestion.neuralThreshold.get(),
            )
            val ngramTopStr = ngramRanked.firstOrNull()?.text?.toString()
            if (prefs.suggestion.neuralScorerShadow.get() && neuralDecision != null) {
                logNeuralShadow(
                    typed = currentWordRaw,
                    previousWord = previousWord,
                    currentTop = ngramTopStr,
                    decision = neuralDecision,
                )
            }
            
            // DISABLED: SmolLM neural reranking causes multi-second lag due to blocking HTTP calls
            // TODO: Implement async reranking - show n-gram results instantly, update after SmolLM responds
            // val candidateTexts = ngramRanked.take(5).mapNotNull { 
            //     (it as? WordSuggestionCandidate)?.text?.toString() 
            // }
            // val contextPrefix = "$textBeforeCurrentWord$currentWordRaw".takeLast(50).let {
            //     if (it.endsWith(currentWordRaw)) it.dropLast(currentWordRaw.length) else it
            // }
            // val neuralRanked = SmolLMClient.rerank(contextPrefix, candidateTexts)
            
            // "Valid Word Immunity": Check if the user's raw input is already a valid dictionary word.
            // If it is, we should be VERY conservative about auto-correcting it to something else 
            // (e.g., don't change "baby" -> "Babylon").
            val isInputValidWord = ngramRanked.any {
                it.text.toString().equals(currentWordRaw, ignoreCase = true)
            } || PersonalLexicon.isKnown(currentWordRaw)
            val liveNeuralDecision = neuralDecision.takeIf { prefs.suggestion.useNeuralScorer.get() }
            val requestEvidence = CommitRequestEvidence(
                typed = currentWordRaw,
                typedLexicalStatus = lexicalStatus(isInputValidWord),
                typedIsProtectedVocab = dev.patrickgold.florisboard.ime.nlp.PersonalPreferences
                    .isProtectedFromAutocorrect(currentWordRaw),
                neuralEvidence = liveNeuralDecision?.let { decision ->
                    NeuralEvidence.Evaluated(
                        CommitPolicy.NeuralVerdict(
                            shouldFire = decision.shouldFire,
                            topTerm = decision.top.term,
                        ),
                    )
                } ?: NeuralEvidence.Disabled,
            )
            val rankedSuggestions = ngramRanked
            
            var topPolicyBlockers = emptyList<String>()
            return rankedSuggestions.mapIndexed { index, candidate ->
                if (candidate is WordSuggestionCandidate) {
                    // Use SymSpellManager's casing logic which handles i→I, proper nouns, sentence start
                    val casedText = SymSpellManager.applyPredictedCasing(
                        typed = currentWordRaw,
                        suggestion = candidate.text.toString(),
                        textBeforeSelection = textBeforeCurrentWord
                    )
                    
                    val decision = CorrectionDecision.evaluate(
                        request = requestEvidence,
                        candidate = CommitCandidateEvidence(
                            raw = candidate.text.toString(),
                            cased = casedText,
                            provenance = if (candidate.text.toString().lowercase() in editTerms) {
                                CandidateProvenance.EDIT_DISTANCE
                            } else {
                                CandidateProvenance.PREFIX_COMPLETION
                            },
                            // Defense in depth for candidates produced by non-general paths.
                            isBlockedCorrection = dev.patrickgold.florisboard.ime.nlp.PersonalPreferences
                                .isAntiCorrection(currentWordRaw, casedText),
                        ),
                    )
                    if (index == 0) {
                        topPolicyBlockers = decision.blockers.map { it.name }
                    }

                    // DEBUG: Uncomment to trace commit decisions
                    // android.util.Log.d("LatinProvider", "Input: '$currentWordRaw' | Cand: '$casedText' | Blockers: ${CommitPolicy.blockers(...)}")

                    candidate.copy(
                        text = casedText,
                        isEligibleForAutoCommit = decision.shouldCommit,
                        sourceProvider = this
                    )
                } else {
                    candidate
                }
            }.let { suggestions ->
                if (prefs.suggestion.neuralScorerShadow.get() && neuralDecision != null) {
                    // Surface complete counterfactual evidence for NlpManager's privacy-safe logger.
                    lastNeuralSnapshot = NeuralSnapshot(
                        typed = currentWordRaw,
                        prevWord = previousWord,
                        ngramTop = ngramTopStr,
                        decision = neuralDecision,
                        policyBlockers = topPolicyBlockers,
                    )
                }
                if (!isPrivateSession) {
                    correctionGate?.let { gate ->
                        logGateShadow(gate, currentWordRaw, previousWord, suggestions)
                    }
                }
                // iOS/Gboard style: Always show typed word as first suggestion
                // When user picks this, it signals they want this exact word (INSISTED)
                val typedWordCandidate = WordSuggestionCandidate(
                    text = currentWordRaw,
                    secondaryText = null,
                    isEligibleForAutoCommit = false,  // Never auto-commit the typed word
                    isEligibleForUserRemoval = false,
                    sourceProvider = this
                )
                // Only add if typed word isn't already in suggestions
                val alreadyPresent = suggestions.any { 
                    it.text.toString().equals(currentWordRaw, ignoreCase = true) 
                }
                if (alreadyPresent || currentWordRaw.isBlank()) {
                    suggestions
                } else {
                    listOf(typedWordCandidate) + suggestions
                }
            }
        }

        // Fallback to old logic if engine failed to load
        android.util.Log.w(
            AUTOCORRECT_PATH_TAG,
            "fallback active: ngramEngine unavailable, SymSpell-only suggestions (len=${currentWordRaw.length})",
        )
        val fallbackCandidates = dev.patrickgold.florisboard.ime.nlp.SymSpellManager.suggest(
            input = currentWordRaw,
            previousWord = previousWord,
        )
        val upperCount = currentWordRaw.count { it.isUpperCase() }
        val typedLexicalStatus = lexicalStatus(isKnownWord(currentWordRaw))
        val typedIsProtectedVocab = dev.patrickgold.florisboard.ime.nlp.PersonalPreferences
            .isProtectedFromAutocorrect(currentWordRaw)

        return fallbackCandidates.map { candidate ->
            // Route each candidate's real evidence (provenance, edit distance,
            // contraction license, engine mode) through the shared Gate. Neural
            // scoring is recorded as bypassed because the engine is unavailable,
            // never fabricated as evaluated or approved.
            val outcome = FallbackCorrection.resolve(
                typed = currentWordRaw,
                candidate = candidate,
                typedLexicalStatus = typedLexicalStatus,
                typedIsProtectedVocab = typedIsProtectedVocab,
                isBlockedCorrection = dev.patrickgold.florisboard.ime.nlp.PersonalPreferences
                    .isAntiCorrection(currentWordRaw, candidate.casedCandidate),
            )
            WordSuggestionCandidate(
                text = candidate.casedCandidate,
                secondaryText = null,
                // Preserve the uppercase-heavy guard while routing every other fallback
                // decision through the same Gate as the primary engine.
                isEligibleForAutoCommit = upperCount < 2 && outcome.decision.shouldCommit,
                sourceProvider = this
            )
        }
    }

    override suspend fun notifySuggestionAccepted(subtype: Subtype, candidate: SuggestionCandidate) {
        // We can use flogDebug, flogInfo, flogWarning and flogError for debug logging, which is a wrapper for Logcat
        flogDebug { candidate.toString() }
    }

    override suspend fun notifySuggestionReverted(subtype: Subtype, candidate: SuggestionCandidate) {
        flogDebug { candidate.toString() }
    }

    override suspend fun removeSuggestion(subtype: Subtype, candidate: SuggestionCandidate): Boolean {
        flogDebug { candidate.toString() }
        return false
    }

    override suspend fun getListOfWords(subtype: Subtype): List<String> {
        // Use the ngram engine's word list (already loaded in memory)
        val engine = ngramEngine ?: return SymSpellManager.getAllWords(appContext)
        return engine.unigramLogFreq.keys.toList()
    }

    override suspend fun getFrequencyForWord(subtype: Subtype, word: String): Double {
        // Query the live ngram engine which has AOSP unigram frequencies loaded
        val engine = ngramEngine ?: return 0.0
        return engine.unigramLogFreq[word.lowercase()] ?: 0.0
    }

    override suspend fun scoreWord(subtype: Subtype, word: String, prevWord: String?, editDistance: Double): Double {
        val engine = ngramEngine ?: return 0.0
        return engine.scoreWord(word, prevWord, editDistance)
    }

    override suspend fun destroy() {
        // Here we have the chance to de-allocate memory and finish our work. However this might never be called if
        // the app process is killed (which will most likely always be the case).
        neuralScorer?.close()
        neuralScorer = null
    }

    /**
     * A word is known when the packaged dictionary has it or this person has made it theirs
     * (see [PersonalLexicon]); either way valid-word immunity protects it.
     */
    private fun isKnownWord(word: String): Boolean =
        SymSpellManager.hasWord(word) || PersonalLexicon.isKnown(word)

    private fun lexicalStatus(isKnownWord: Boolean): TypedLexicalStatus =
        if (isKnownWord) TypedLexicalStatus.KNOWN_WORD else TypedLexicalStatus.NOT_KNOWN_WORD

    private fun wordsBefore(text: String, max: Int): List<String> {
        if (text.isBlank()) return emptyList()
        return Regex("[A-Za-z']+")
            .findAll(text)
            .map { it.value.lowercase() }
            .toList()
            .takeLast(max)
    }

    private fun neuralCandidates(
        typed: String,
        rawCandidates: List<Pair<String, Double>>,
        engine: dev.patrickgold.florisboard.ime.nlp.NgramSuggestionEngine,
        prevWord: String?,
    ): List<NeuralScorer.Candidate> {
        val typedLower = typed.lowercase()
        val normalized = buildList {
            add(typedLower to 0.0)
            rawCandidates.forEach { (term, distance) ->
                if (!term.equals(typedLower, ignoreCase = true)) {
                    add(term.lowercase() to distance)
                }
            }
        }.distinctBy { it.first }.take(NeuralScorer.MAX_CANDIDATES)

        val bigramTable = BigramTable.get()
        return normalized.map { (term, distance) ->
            NeuralScorer.Candidate(
                term = term,
                editDistance = distance,
                lnFreq = engine.unigramLogFreq[term] ?: 0.0,
                bigramCount = if (prevWord == null) 0 else bigramTable?.getFrequency(prevWord, term) ?: 0,
            )
        }
    }

    /**
     * Watch-only: ask the correction gate what it would commit for this word and record it on
     * the harvest slot next to what the engine will commit. Never changes a suggestion or a
     * commit. Live data then decides whether the gate replaces the engine's decision
     * (docs/autocorrect/correction-gate.md).
     */
    private fun logGateShadow(
        gate: CorrectionGate,
        typed: String,
        previousWord: String?,
        suggestions: List<SuggestionCandidate>,
    ) {
        val trace = ComposingTouchTrace.snapshotFor(typed) ?: return
        val taps = typed.mapIndexed { i, ch ->
            val sample = trace.getOrNull(i)
            GateTap(ch.lowercaseChar(), sample?.dx?.toDouble(), sample?.dy?.toDouble())
        }
        val enginePick = suggestions.firstOrNull { it.isEligibleForAutoCommit }?.text?.toString() ?: typed
        val app = dev.patrickgold.florisboard.ime.nlp.HarvestV4.currentPackageName()
        // The decision costs ~10 ms (a full two-edit dictionary scan plus the touch channel),
        // so it runs off the suggestion path. Only the newest keystroke's request is scored;
        // HarvestV4.gate drops a verdict whose word has moved on.
        val generation = gateGeneration.incrementAndGet()
        gateExecutor.execute {
            if (gateGeneration.get() != generation) return@execute
            try {
                val start = System.nanoTime()
                val decision = gate.decide(
                    typedRaw = typed,
                    taps = taps,
                    prevRaw = previousWord,
                    app = app,
                    enginePickRaw = enginePick,
                    dictionaryWithinTwo = { word ->
                        dev.patrickgold.florisboard.ime.nlp.shared.DictionaryRepository
                            .findWithinTwoEdits(word, maxResults = Int.MAX_VALUE)
                            .map { it.term }
                    },
                ) ?: return@execute
                val micros = (System.nanoTime() - start) / 1000
                dev.patrickgold.florisboard.ime.nlp.HarvestV4.gate(
                    typed,
                    linkedMapOf(
                        "v" to gate.contract,
                        "built" to gate.built,
                        "typed" to typed.lowercase(),
                        "pick" to decision.pick,
                        "engine" to decision.engine,
                        "agrees" to decision.agreesWithEngine,
                        "cands" to decision.candidates,
                        "margins" to decision.margins.map { Math.round(it * 1000) / 1000.0 },
                        "us" to micros,
                    ),
                )
            } catch (e: Exception) {
                Log.w("CorrectionGate", "shadow decision failed for '$typed'", e)
            }
        }
    }

    private fun logNeuralShadow(
        typed: String,
        previousWord: String?,
        currentTop: String?,
        decision: NeuralScorer.Decision,
    ) {
        val neuralTop = decision.top.term
        val agrees = currentTop?.equals(neuralTop, ignoreCase = true) == true
        Log.i(
            "NeuralShadow",
            "model=v1 typed='$typed' prev='$previousWord' current='$currentTop' neural='$neuralTop' " +
                "typedP=${decision.typedProbability} topP=${decision.top.probability} " +
                "margin=${decision.margin} wouldFire=${decision.shouldFire} agrees=$agrees"
        )
    }


}
