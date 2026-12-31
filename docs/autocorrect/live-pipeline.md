# Live Autocorrect Pipeline

> Status: Canonical  
> Last verified: 2026-12-31
> Verified against: `NlpManager.kt`, `LatinLanguageProvider.kt`,
> `SymSpellManager.kt`, `DictionaryRepository.kt`, `SuggestionEngine.kt`,
> `CandidateScorer.kt`, `ContextualEvidence.kt`, `ContractionRules.kt`,
> `CorrectionDecision.kt`, `CommitPolicy.kt`, `KeyboardLayout.kt`, and editor
> commit/revert hooks

## Initialization

The current English path loads:

- `ime/dict/unified_dictionary.tsv` through the shared dictionary repository.
- `ime/dict/final_mobile_bigrams.tsv` for context and prediction.
- `ime/personal/next_words.tsv` for prediction from Sam's own typing, when the
  build has it.
- `ime/dict/personal_phrases.tsv` for phrase continuation when present.
- `ime/nn/autocorrect_v1.int8.onnx` for neural scoring when it can be loaded.

Earlier `frequency_dictionary_en.txt`, `frequency_bigram_en.txt`, and MediaPipe
model references are historical.

If the n-gram engine is null when a suggestion request arrives, the provider
retries engine preload subject to a recovery cooldown and logs the attempt under
the `AutocorrectPath` tag. If recovery still leaves the engine unavailable, the
provider logs that the SymSpell-only fallback is active (including only the
typed-token length, not its contents). `SymSpellManager.suggest` returns
structured `FallbackCandidate`s that retain each candidate's true provenance
(`EDIT_DISTANCE` with its real edit distance, `CONTRACTION_RULE` with any exact
static license, or `LEGACY_FALLBACK` for a verbatim typed word the engine could
not correct) plus its `FallbackEngineMode`. The provider passes that real
evidence through the shared `FallbackCorrection` adapter into
`CorrectionDecision` and `CommitPolicy` — the same Gate the primary path uses —
so a candidate with no correction provenance cannot auto-commit on ranking
alone. The fallback preserves its uppercase-heavy guard and records the named
neural bypass reason `ENGINE_UNAVAILABLE`; it does not pretend that the neural
model approved the fallback candidate.

## Context extraction

`LatinLanguageProvider` separates the composing word from preceding editor text
and extracts up to two prior words. The immediate previous word informs
heuristic bigram scoring; both previous words are available to the neural model.

Blank composing text produces next-word suggestions. It does not enter the
ordinary typo-correction path. `NextWords` ranks what Sam usually types after
the last two words, then after the last word, and the packaged pairs fill what
is left. The right word was among the three on the bar 23.0% of the time in the
December 2026 test, against 19.1% with packaged pairs alone.

## Shortcuts

Before general retrieval, the provider handles selected high-confidence cases:
single `i` casing and explicit static contraction shortcuts. These paths
assemble their evidence through the shared, pure `ShortcutCorrection` seam,
then route commit eligibility through `CorrectionDecision` and `CommitPolicy`.
Contraction shortcuts also pass through personal-vocabulary and typed→candidate
anti-correction protections.

Static forms such as `dont` → `don't` carry an opaque rule license bound to the
normalized typed form, exact raw candidate, and `CONTRACTION_RULE` provenance.
`CorrectionDecision` revalidates that binding before it can waive valid-word
immunity or missing edit-retrieval provenance. A missing, mismatched, reused, or
wrong-provenance license fails closed.

Ambiguous valid words such as `were` and `its` have no shortcut license. Left
context alone never auto-commits `we're` or `it's`; those forms continue through
normal retrieval and may remain visible suggestions, while valid-word immunity
preserves the literal text. Sentence-start state is used only to case an
already-licensed static output such as `Dont` → `Don't`, not as grammar evidence.

These shortcut paths run before neural candidate scoring and record named bypass
reasons: `CASING_FAST_PATH` or `LICENSED_CONTRACTION_FAST_PATH`. This is an
explicit orchestration choice, not evidence that the neural model evaluated or
approved the shortcut. Any change to shortcut neural behavior must choose and
test whether the shortcut is evaluated, vetoed, or deliberately exempted.

## Neural evidence at the decision boundary

`CorrectionDecision` keeps neural state explicit until the final adaptation to
the low-level `CommitPolicy` input:

| Orchestration state | `NeuralEvidence` | Decision behavior |
| --- | --- | --- |
| Normal path, model evaluated | `Evaluated(verdict)` | Forwards the verdict unchanged; a rejection or different top candidate remains an authoritative neural veto. |
| Normal path, neural scorer disabled or unavailable | `Disabled` | Records that no evaluation occurred; the adapter supplies no low-level neural veto. |
| Casing, licensed-contraction, or engine-unavailable fallback path | `Bypassed(reason)` | Preserves the named reason; the adapter supplies no low-level neural veto. |
| Candidate unsupported by the model | `UnsupportedCandidate` | Produces a rejecting low-level verdict, so the candidate remains suggestion-only. |

Only `CorrectionDecision` translates `Disabled` and `Bypassed` into the absence
of a low-level neural veto. Callers do not pass an ambiguous null verdict.

## Retrieval

Candidate retrieval combines:

- edit-distance candidates from SymSpell
- prefix candidates for completion

Candidates are deduplicated case-insensitively. The provider retains knowledge
of which candidates came from edit retrieval because automatic correction must
not fire merely because a completion ranked highly.

Typed→candidate anti-correction pairs are excluded before general ranking.
Protected vocabulary is different: alternatives may still receive ordinary
scores and appear for manual selection, but `CommitPolicy` forbids replacing
the protected typed form automatically.

Before general retrieval, `WordSegmentation` can recover one omitted space in a
joined token such as `inthe`. A split is accepted only when the joined form is
not itself a dictionary word, both halves are dictionary words, exactly one
split survives, and the pair has observed bigram evidence. Ambiguous and
unsupported splits are left unchanged.

When no packaged pair supports a split, `findFromHabit` tries Sam's own word
counts (`lunchor` → `lunch or`, `lolhow` → `lol how`; these used to become
`lunch` and `follow`). Both halves need 30 personal uses, or 100 when either has
two letters; a trailing `i` counts as habitual. It gives up when the token is
one edit from a word he uses (`nother`) or when a second split is nearly as
likely. In the December test it changed 33 words, about 28 of them rightly.

The ordinary personal-vocabulary,
anti-correction, casing, and commit-policy safeguards still apply. When the
neural Gate is live, segmentation is suggestion-only because the current model
was not trained on multi-word candidates.

## Heuristic ranking

`NgramSuggestionEngine.rank()` delegates penalty calculation to
`CandidateScorer`. Lower penalties become higher confidence.

Signals currently include:

- edit distance
- physical QWERTY distance and transposition handling
- word frequency
- previous-word bigram evidence
- contraction/apostrophe handling
- soft grammar, bigram-conflict, and `id` ambiguity evidence supplied by
  `ContextualEvidence`
- where the finger landed: `ComposingTouchTrace` keeps one `TouchSample`
  (key-unit offset from the registered key's centre) per letter of the word
  being composed, fed from `TextKeyboardLayout`. At a substitution position the
  spatial cost becomes the distance from the touch point to the intended key's
  centre minus the distance to the typed key's centre, clamped to `[0.1, 2.0]`,
  so a border tap toward the intended key is cheap and a centred tap is not.
  The trace is dropped (plain key distance) when it does not spell the word,
  e.g. after a paste or cursor move. This changes which candidate wins, never
  whether one fires.

`CandidateScorer` contains numerical evidence only. `ContractionRules` owns the
shortcut tables and the set of licensed contraction forms. Large
apostrophe bonuses require membership in that set; an arbitrary dictionary
possessive such as `La's` or `function's` receives only ordinary ranking
evidence. Anti-corrections are pair exclusions before ranking, and protected
vocabulary is principally a Gate veto. Document changes to these rules with
evidence; do not present them as a general linguistic model.

## Automatic commit eligibility

The top displayed ranking is not automatically committed merely because it is
first. The provider checks, among other things:

- whether the result differs from the typed text
- whether the typed form is already valid
- whether the change is a casing fix
- whether the candidate came from correction retrieval
- protected-vocabulary and defense-in-depth anti-correction blocks
- whether a digit-bearing token is the one narrowly allowed number-row slip:
  exactly one digit in a token of at least three characters, a same-length
  alphabetic candidate, no other differing position, and a replacement letter
  adjacent to the digit in the fixed keyboard model
- minimum input length
- `SINGLE_LETTER_DESTINATION`: a token of two or more characters never becomes
  a single letter (casing `i`→`I` excepted); 42% of these were undone in the
  2026-11 harvest
- `ACRONYM_DESTINATION`: a word with letters, not typed in capitals, never
  becomes a different all-caps acronym (`uh`→`UHF`); 37% were undone
- the explicit neural evidence state and, when evaluated, its authoritative
  verdict

All other changed digit-bearing forms remain blocked from automatic commit,
including numeric values, mixed identifiers, versions, decimal-like strings,
chemical-style forms, and hash-like data. The exception classifies the relation
between typed text and one candidate; merely looking word-like or containing a
single digit is not enough.

The typed word is added to the suggestions when it is not already present and
is never itself marked for auto-commit.

### Undo

Backspace at a corrected word puts back what was typed. The undo is tied to the
corrected word's position in the field, not just its text, so it still works
after backspacing through the next word but never touches a later word with the
same letters. Before 2026-12-30 it matched text alone, and an old correction of
`teh` could turn a correctly typed `the` back into `teh` (29 likely cases in
the September to December 2026 logs).

An undo is final for that word. `AbstractEditorInstance.restoredWord` holds the
restored text and its position, and `NlpManager.suggest` marks every candidate
for it as not eligible for auto-commit, so backspacing to the word and typing a
separator again does not repeat the refused correction. It lasts for one word in
one field session and is not learning: the same letters elsewhere are corrected.

A correction triggered by a symbol key (`-`, `:`, `/`, ...) adds no space of its
own: `teh-` becomes `the-`, and one backspace gives `teh-`. Before 2026-12-31 it
became `the -`, the undo needed two presses and left a space nobody typed, and
the next `-` corrected the word again. Only a tap on the suggestion bar, or a
multi-character operator such as `!=`, appends a space.

## Field gating

`FieldPolicy` (`ime/editor/FieldPolicy.kt`) decides when prose rules may touch
text. Prose rules are autocorrect, word suggestions and phrase predictions,
auto-space after punctuation, eating the space before punctuation, phantom
space and the double-space period.

- Password, email and URI variations are always literal.
- In any other field, the token ending at the cursor is literal once it is
  address-shaped: `name@host` (something before the `@`, so a Slack `@sam`
  mention is still prose), `scheme://` or `www.`. A space ends the token.

`NlpManager.getAutoCommitCandidate` returns nothing for literal input, which
covers every autocorrect path (space, punctuation, hardware space, Termux raw
path). Before this gate, only the `noSuggestions` override checked the
variation, so a URI field that asked for `autoCorrect` turned `https` into
`Http`, and an email field turned `sam.` into `Sam. `.

In literal input the strip shows address chips instead of words
(`AddressChipCandidate`, inserted at the cursor): whole mail hosts
(`@gmail.com`) for an email local part, host completions after `@`, and
`.com .io .net .org .dev .ai` while typing a host, completing the top-level
domain after the last dot. URLs get no chips once the path starts.

Elsewhere a field that sets
`TYPE_TEXT_FLAG_AUTO_CORRECT` gets correction even if it also sets
`noSuggestions` (the Google search box does both); see
`AbstractEditorInstance.autoCorrectOverridesNoSuggestions`. In the Termux raw
path, an apostrophe between two letters is ignored by the command-line shape
check, so `don't` no longer makes a prose line look like shell syntax.

## Personal lexicon

Nothing is learned on the device (roadmap invariant 1). `PersonalLexicon`
(`nlp/shared/PersonalLexicon.kt`) is a read-only asset built from the harvest
and packed into the APK, so every install starts out knowing the person and a
reinstall loses nothing. It is consulted as vocabulary by valid-word immunity,
the typed-word lexical status and word segmentation, and its refused pairs join
the anti-corrections.

- The [nightly run](nightly-learning.md) writes
  `private-assets/ime/personal/lexicon.tsv`, which the build adds to the
  assets as `ime/personal/lexicon.tsv`. `private-assets/` is gitignored; the
  asset is personal data and never enters the repo. A build without it has an
  empty lexicon.
- Lines: `c<TAB>word<TAB>count` (committed uses), `l<TAB>word` (an undone
  correction or a bar pick of the typed form), `r<TAB>typed<TAB>rejected` (an
  undone correction pair), `p<TAB>word` (proven).
- A word committed three times, or marked `l`, is known.
- The rival test overrides both: a form that has a one-edit (Damerau)
  neighbour committed at least five times as often is typo-shaped and is never
  known or protected (`thst` beside `that`, `tbe` beside `the`). In the
  2026-11 harvest 722 of 978 undone corrections were real typos restored by a
  backspace while fixing something else.
- A proven word (`p`) is exempt from the rival test and always known. It was
  undone and then left alone on at least two days, clearly more often than it
  was a slip. That is how `sams`, `btc` and `ur` stop being corrected although
  `same` and `it` are far more common.

## Field recall

Some fields get the same whole entry every time: in Samsara Driver the vehicle
and trailer fields (`VVM2589`, `VGX1002`, `WWF3701`), the yard (`Denison`), the
vehicle search (`124`, `199`) and the DVIR comment (`No cams`). Word suggestions
cannot help there, so `FieldRecall` (`nlp/shared/FieldRecall.kt`) offers the
whole entry as a chip. Like the lexicon it is a read-only build-time asset; the
phone learns nothing.

- `tools/keylog_archive/field_recall.py --build <dataset build> --out ...`
  writes the TSV, and `harvest.py` writes it into every harvest folder as
  `field_recall.tsv`; the nightly run delivers it to
  `private-assets/ime/personal/field_recall.tsv`. Lines: `app<TAB>hint<TAB>entry<TAB>weight`; hint `*` holds an
  app's entries from all its fields.
- The builder rebuilds each field visit (session, input session, field id,
  hint) from v4 `WORD_SLOT` events. An abandoned slot with no commit char
  continues the same word, because Samsara drops the composing text after the
  first letter (`D` + `enison`); other slots without one get a space. A recall
  pick logs a space between the entry's words so it rebuilds unchanged. An entry must come back on two
  different days; weight is the number of days, halved every 60 days of age.
  Visits with several dictated words are skipped (they arrive unordered), and
  so are email/URL/password fields, secret-shaped hints, address-shaped text,
  8+ digit runs and single plain words under five letters.
- A single token of letters and digits (a plate or unit code) is stored in
  capitals: Sam types `vvm2589`, the vehicle reads `VVM2589`.
- Only apps in `DEFAULT_APPS` get recall (Samsara Driver and Slack). The chips
  show the moment a field opens, and other apps' search boxes hold history that
  should not be offered on screen; add an app when Sam asks for it.
- Fields are matched by package and hint text, not field id: React Native apps
  renumber fields on every screen.
- `NlpManager.recallCandidates` puts up to three chips ahead of the word
  suggestions in an empty field, two once typing has started. A chip matches
  the text typed since the field start or the last sentence end, ignoring case,
  and replaces it (`vv` becomes `Vvm2589`) with no trailing space. Nothing is
  offered in incognito, `noPersonalizedLearning` fields, literal fields or with
  a selection. Long-pressing a chip does nothing (it is not a dictionary word).

## Phrase prediction

When composing text is blank, `NlpManager` separately creates phrase candidates:

1. Personal `PhraseTable` continuations using two-word context.
2. `BigramTable` beam-search phrases to fill remaining slots.

At most three are exposed through `phraseCandidatesFlow`. The smartbar phrase
row displays them when enabled. They are never eligible for automatic commit.

## Feedback

Editor commit and revert paths notify the NLP system and harvesting layer.
Acceptance in a log is not necessarily proof that a correction was desired;
sequence-aware review is required to distinguish accepted fixes, immediate
reverts, manual fixes, insistence, and unresolved events.

## Forensic provenance

The [autocorrect regression forensic record](autocorrect-regression-forensic-record.md)
remains a historical investigation frozen at its stated revision. Subsequent
source changes narrowly repaired the digit classifier (`f0ed5e0e`), licensed
apostrophe evidence (`91788123`), and added engine recovery/fallback logging
(`5bdad2d9`). Those implementation facts are **Confirmed from source**. The
record's questions marked **Unresolved** about which path, model state, or APK
ran during the observed device session remain **Unresolved**; these source fixes
do not retroactively establish device behavior.
