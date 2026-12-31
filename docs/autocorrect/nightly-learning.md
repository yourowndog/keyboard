# Nightly Learning

> Status: Canonical
> Last verified: 2026-12-31
> Verified against: `tools/personal_model/`, `training/correction_gate/build_gate.py`,
> `NextWords.kt`, `PersonalLexicon.kt`, `WordSegmentation.kt`

Every night Titan relearns Sam's typing from the whole keylog dataset and puts
the results where the next build picks them up. The phone itself learns nothing
(roadmap invariant 1): what is learned tonight reaches it with the next install.

## What it learns

| piece | from | what it changes on the phone |
|---|---|---|
| `lexicon.tsv` | every word committed, every undo and what came after it | which words count as real, which corrections are refused, which words are never corrected, and which halves a missed space may be split into |
| `next_words.tsv` | the word that follows each word and each pair of words | next-word predictions on the bar |
| `field_recall.tsv` | whole entries that come back in Samsara and Slack fields | the one-tap chips |
| `gate/` | every correction kept, undone or fixed by hand, with tap positions | nothing yet: the [correction gate](correction-gate.md) is watch-only |

An undo is read together with what Sam did next (`learn.History._undos`):

- **kept**: he typed on, so the word was right as typed (`ur`, `btc`).
- **reworked**: he rewrote it, so it was a typo and the rewrite is the answer
  (`snd` → `end`, undone, → `and`).
- **unclear**: anything else, which teaches nothing about the correction.

The same refusal repeated within 30 seconds counts once, because builds before
PR #139 corrected an undone word again on the next separator. Logs from test
emulators are left out. One undo is weak evidence: an insisted word outside the
dictionary, or a refused correction, is dropped when the correction was accepted
more often than it was undone. `teh` used to be on both lists.

## The night

`omniboard-nightly.timer` (user unit on Titan, 07:15 Titan time, after the
06:30 dataset build) runs `tools/personal_model/nightly.py`:

1. Harvest the last seven days (`harvest.py`).
2. Relearn each piece using only the days before the last 21 typing days.
3. Score it on those 21 days against the engine without the new learning.
   `engine.py` is a Python copy of the shipped pipeline that reads its word
   lists out of the Kotlin sources. Each night it is checked against the engine
   picks the phone logged; under 97% agreement nothing that depends on it is
   replaced. On 2026-12-31 it agreed on 99.3% of 5,738 words.
4. Relearn from every day and publish the pieces that passed. A piece that
   fails keeps last night's version.
5. Copy the result to `private-assets/ime/personal/` in the sisyphus checkout.

A piece passes when:

- lexicon: at least as many of Sam's own answers get better as get worse, and
  it did not shrink by more than 5%.
- next words: the right word is on the bar more often than with the packaged pairs.
- field recall: not empty, and not under 60% of the last one.
- gate: at least the engine's score on Sam's own answers, at least 95% of it on
  corrections he let stand, and no more than 1 in 2,000 words wrongly changed
  beyond the engine. This bar is only for staying the watched version.

Everything is personal data and stays under `~/omniboard-nightly` on Titan:
`runs/<date>/SUMMARY.md` and `report.json` for one night, `history.jsonl` with
one line per night, `current` for the live set. `seed/lexicon.tsv` holds the
history from before the keylog dataset and is merged in every night.

```sh
tools/personal_model/install.sh                    # install or update the timer
systemctl --user start omniboard-nightly.service   # run it now
cat "$(readlink -f ~/omniboard-nightly/current)/../SUMMARY.md"      # last result
```

Titan's checkout is sparse. The job needs `tools/personal_model`,
`tools/keylog_archive`, `tools/harvesting`, `training/correction_gate`,
`app/src/main/assets/ime/dict` and the `ime/nlp` Kotlin directory.
If `engine.py` cannot find a word list the Kotlin moved, it stops: update the
port together with the engine.

## Tried and left out

Scored the same way on 2026-12-31, on December typing:

- **Fresh word pairs in the correction score.** All pairs: 17 words better, 41
  worse. Typed pairs only: 10 better, 17 worse. Most of the worse ones are
  corrections Sam let stand, which is weak evidence; on his own answers it was
  about even. The packaged pairs stay for corrections and the fresh ones drive
  predictions.
- **Moving each key's centre to where Sam's thumb lands**: 2 better, 5 worse.
- **A bonus for his recurring slips**: 9 to 12 better, 11 to 18 worse,
  depending on the weight.

The correction gate uses all three signals together and does gain from them.
