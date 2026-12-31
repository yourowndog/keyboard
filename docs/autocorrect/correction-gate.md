# Correction gate

> Status: Canonical
> Last verified: 2026-12-31
> Verified against: `ime/nlp/gate/CorrectionGate.kt`, `LatinLanguageProvider.logGateShadow`,
> `HarvestV4.gate`, `training/correction_gate/`, `CorrectionGateTest`

A boosted-tree model (XGBoost, 300 trees of depth 4) that answers, for the word
just typed, "keep it, or replace it with which candidate?". It was the first
learned model to beat the shipped engine on every bench category
(`personal-lm-bench`, 2026-11-13), and this is its port to the phone.

**Authority today: none. It is watch-only.** It never changes a suggestion or a
commit. On every suggestion pass it records what it would commit on the open
harvest slot, under `shadow.gate`, next to what the engine commits. The
decision takes about 10 ms (median on icarion, mostly the full two-edit
dictionary scan), so it runs on its own low-priority thread, scores only the
newest keystroke, and never delays the suggestion bar. The flip to
live is decided from that log (roadmap D15), not from the offline bench.

## What it looks at

For each word the gate builds a short candidate list: the typed word, the
decoder's top three, and the engine's pick. Each candidate gets the features
named in `gate_features.FEATURES`:

| group | features |
|---|---|
| identity | is the literal, is the engine's pick, decoder rank |
| shape | edit distance, lengths, apostrophe |
| vocabulary | typed/candidate known (dictionary or personal), log dictionary frequency, log personal frequency |
| touch | noisy-channel cost of the taps against the candidate, and its difference from the literal's |
| context | personal bigram log-probability difference and the literal's own, no previous word |
| app | one-hot over the twelve most-typed-in apps |

The decoder is the touch-aware noisy channel from the 2026-11 bench: a per-key
Gaussian on tap offsets (with each key's mean offset as bias), insert, delete
and transpose arcs, scored with a personal unigram+bigram language model.

The 2026-11 gate also used the LSTM language model. Dropping it moved test
results by less than a point (`gate_ablate.py` on Titan), so the phone version
leaves it out and needs no neural runtime. The personal bigram table and the
touch channel do matter: removing either costs 2 to 4 points of fixes.

## Contract

`training/correction_gate/gate_features.py` defines every number. The Kotlin
port must match it exactly: `CorrectionGateTest` replays golden vectors from a
synthetic fixture (`make_fixture.py`, committed under
`app/src/test/resources/correction_gate/`) and compares the channel cost, LM,
decoder order, features, tree margins and pick. A feature change needs both
sides, a new fixture, a `CONTRACT_VERSION` bump and a retrain; the runtime
refuses an asset whose contract differs.

## Asset

`private-assets/ime/personal/gate/` (gitignored, personal data):

- `gate.json`: contract, parameters, tap bias, app list, flattened trees,
  base margin, literal bias, build time.
- `unigrams.tsv`: `word count personal_flag`, dictionary words with Sam's
  counts plus non-dictionary words that pass the vocabulary test.
- `bigrams.tsv`: `prev word count`, pairs seen at least twice.

About 1 MB in all. A build without the directory has no gate and logs
`no ime/personal/gate in this build`.

## Training

The [nightly run](nightly-learning.md) retrains it from the keylog dataset
(`~/datasets/sam-keylog/derived/current`) and keeps the new version if it scores
well enough. To train one by hand on Titan:

```
~/omniboard-training/.venv/bin/python training/correction_gate/build_gate.py \
  --dataset ~/datasets/sam-keylog/derived/current --out ~/omniboard-gate/runs/<name>
```

It trains twice. The first pass learns only from days before the last 21 typing
days and is scored on those; the second refits on every day and is what ships.
Personal counts for an example exclude that example's own day, so a word does
not vouch for itself.

"The engine's pick" comes from `tools/personal_model/engine.py`, which matches
the picks the phone logged on 99.3% of words. The 2026-12-12 model was trained
on a looser port and lost several real fixes because of it.

Examples are words typed through (`KEEP`), corrections left alone (`STUCK`),
and Sam's own answers, which count double: undone and kept (`KEPT`), undone and
rewritten (`REWORK`), and typos he fixed by hand (`SELF_FIX`). Undone
corrections are read from the `REVERTED` events, not from the slot's `reverted`
flag, which keyboards before 2026-12-30 set on fewer than a third of them.

## Result, 2026-12-31 (test = December 10 to 31)

| case | engine | gate |
|---|---|---|
| known words wrongly changed (12,300) | 0 | 2 |
| unknown words left alone (147) | 96 | 95 |
| corrections he let stand, repeated (1,291) | 1,239 | 1,226 |
| undone and kept: word left alone (105) | 48 | 44 |
| undone and rewritten: right answer (44) | 4 | 11 |
| fixed by hand: right answer (220) | 40 | 47 |

Better at finding the word Sam meant, slightly behind at leaving things alone. It
stays watch-only until the log of this version on the phone says the same.

## Reading the shadow log

`shadow.gate` on a v4 `WORD_SLOT` (carried into `typing_slots.jsonl.gz` as
`gate`): `typed`, `pick`, `engine`, `agrees`, `cands`, `margins`, `us`
(microseconds), `v`, `built`. It is the verdict at the last suggestion pass, so
compare `typed` with the slot's typed word before scoring it. The questions for
going live: on slots where the gate and engine disagree, which one matched the
word Sam ended up with, and does the gate ever change a word Sam kept.
