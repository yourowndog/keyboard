import gzip
import json
import sys
import tempfile
import unittest
from collections import Counter
from pathlib import Path

HERE = Path(__file__).resolve()
sys.path[:0] = [str(HERE.parents[1])]
import engine as E  # noqa: E402
import learn as L  # noqa: E402
import nightly as N  # noqa: E402

REPO = HERE.parents[3]
BASE = E.Base(REPO)


def ev(kind, ident, ts, **fields):
    return dict(type=kind, id=ident, ts=f"2026-12-01T10:{ts // 60:02}:{ts % 60:02}.000", sess="x", _stream="s", _uid=f"s:{ident}", _day="2026-12-01", **fields)


def slot(ident, letters, final, route, **extra):
    keys = [[0, None, "BKSP"] + [None] * 6 if c == "<" else [0, c, c, .5, .5, .1, .1, 40, "TAP"] for c in letters]
    return dict(dict(uid=f"s:{ident}", day="2026-12-01", app="a", prev=["the"], keys=keys, route=route, final=final,
                     autoFrom=None, reverted=False, signals=dict(totalBksp=letters.count("<"))), **extra)


def history(events, slots=(), words=()):
    with tempfile.TemporaryDirectory() as temp:
        for name, rows in (("events", events), ("typing_slots", slots), ("words", words)):
            with gzip.open(Path(temp) / f"{name}.jsonl.gz", "wt") as fh:
                fh.writelines(json.dumps(r) + "\n" for r in rows)
        return L.History(Path(temp))


def undo(typed, bad, *after):
    return [ev("AUTO_APPLIED", 1, 1, slot="x:1", typed=typed, applied=bad),
            ev("WORD_SLOT", 2, 0, slot="x:1", outcome=dict(final=bad)),
            ev("REVERTED", 3, 2, undoes=1, typed=typed, rejected=bad), *after]


class UndoTest(unittest.TestCase):
    def test_typing_on_means_the_word_was_right(self):
        h = history(undo("ur", "it", ev("WORD_SLOT", 4, 3, slot="x:2", outcome=dict(final="funny"))),
                    [slot(2, "ur<", "it", "AUTO_APPLIED", autoFrom="ur")])
        self.assertEqual(h.undos[0]["fate"], "kept")
        self.assertEqual([(e["kind"], e["typed"], e["want"], len(e["taps"])) for e in h.examples], [("KEPT", "ur", "ur", 2)])
        self.assertEqual(h.stuck, [])

    def test_rewriting_the_word_gives_the_answer(self):
        h = history(undo("snd", "end", ev("WORD_COMMITTED", 4, 3, word="and")),
                    [slot(2, "snd<", "end", "AUTO_APPLIED", autoFrom="snd")])
        self.assertEqual([(e["kind"], e["typed"], e["want"]) for e in h.examples], [("REWORK", "snd", "and")])

    def test_a_logged_fragment_is_not_an_answer(self):
        h = history(undo("hry", "my", ev("WORD_SLOT", 9, 9, outcome={}), ev("WORD_COMMITTED", 4, 3, word="ry")))
        self.assertEqual(h.undos[0]["fate"], "unclear")

    def test_unclear_undo_is_never_a_good_correction(self):
        h = history(undo("tge", "tie"), [slot(2, "tge<", "tie", "AUTO_APPLIED", autoFrom="tge")])
        self.assertEqual(h.examples, [])

    def test_proven_needs_two_days_and_more_keeps_than_slips(self):
        h = history([])
        h.undos = [dict(day=d, typed=w, bad="it", fate="kept", want=None)
                   for w, d in (("ur", "1"), ("ur", "2"), ("ig", "1"), ("ig", "1"), ("ot", "1"), ("ot", "2"))]
        h.stuck = [("1", "ot", "it"), ("2", "ot", "it"), ("1", "ur", "it")]
        self.assertEqual(set(L.proven(h, {"1", "2"})), {"ur"})


    def test_one_refusal_logged_twice_counts_once(self):
        again = [ev("AUTO_APPLIED", 5, 4, slot="x:1", typed="ur", applied="it"),
                 ev("REVERTED", 6, 5, undoes=5, typed="ur", rejected="it")]
        later = [ev("REVERTED", 9, 900, undoes=8, typed="ur", rejected="it")]
        self.assertEqual(len(history(undo("ur", "it", *again)).undos), 1)
        self.assertEqual(len(history(undo("ur", "it", *again, *later)).undos), 2)

    def test_one_undo_does_not_make_a_typo_a_word(self):
        h = history([])
        h.undos = [dict(day="1", typed=w, bad=b, fate="kept", want=None) for w, b in (("teh", "the"), ("btc", "it"))]
        h.stuck = [("1", "teh", "the")] * 4
        lex = L.lexicon(h, {"1"}, BASE.has, E.Lexicon(learned=["teh"], rejected=[("teh", "the")]))
        self.assertEqual((lex.learned, dict(lex.rejected)), ({"btc"}, {"btc": {"it"}}))


    def test_test_emulators_teach_nothing(self):
        words = [dict(uid=f"{s}:{i}", day="1", sess="x", app="a", word=w, input="TYPED")
                 for i, (s, w) in enumerate([("s", "hello")] * 3 + [("emu", "wrold")])]
        h = history([dict(e, _stream="emu") for e in undo("wrold", "world")], words=words)
        self.assertEqual(([w[2] for w in h.words], h.undos), (["hello"] * 3, []))


class EngineTest(unittest.TestCase):
    def commit(self, typed, prev=None, **kw):
        return E.Engine(BASE, **kw).commit(typed, prev)

    def test_mirrors_the_kotlin_regressions(self):
        self.assertEqual(self.commit("teh", "in"), "the")
        self.assertEqual(self.commit("dont", "i"), "don't")
        self.assertEqual(self.commit("inthe"), "in the")
        self.assertEqual(self.commit("idk"), "idk")

    def test_proven_word_is_left_alone(self):
        counts = {"sams": 9, "same": 900, "sam": 600}
        self.assertNotEqual(self.commit("sams", "the", lexicon=E.Lexicon(counts, ["sams"])), "sams")
        self.assertEqual(self.commit("sams", "the", lexicon=E.Lexicon(counts, ["sams"], proven=["sams"])), "sams")

    def test_missed_space_from_habit(self):
        use = E.Lexicon({"lunch": 120, "or": 1400, "not": 1600, "her": 130, "mother": 40})
        self.assertEqual(self.commit("lunchor", lexicon=use), "lunch or")
        self.assertNotEqual(self.commit("nother", lexicon=use), "not her")


class NextWordTest(unittest.TestCase):
    def test_two_words_of_context_and_no_typos(self):
        h = history([])
        h.words = [("1", "s", w, "TYPED") for w in ["want", "to", "go", None] * 3 + ["want", "to", "gp", None] * 3]
        t = L.next_words(h, {"1"}, BASE.has)
        self.assertEqual(t["want to"], ["go"])
        self.assertEqual(t["to"], ["go"])


class LexiconFileTest(unittest.TestCase):
    def test_round_trip(self):
        lex = E.Lexicon(Counter(ur=3), ["ur"], [("ur", "it")], ["ur"])
        with tempfile.TemporaryDirectory() as temp:
            p = Path(temp) / "lexicon.tsv"
            N.write_lexicon(lex, p)
            back = N.read_lexicon(p)
        self.assertEqual((back.counts, back.learned, back.proven, dict(back.rejected)),
                         ({"ur": 3}, {"ur"}, {"ur"}, {"ur": {"it"}}))


if __name__ == "__main__":
    unittest.main()
