import gzip
import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "correction_gate"))
import build_gate  # noqa: E402


def key(char, name=None):
    return [0, char, name or char, .5, .5, .1, .1, 40, "TAP"]


def slot(uid, word, final, route="AUTO_APPLIED", backspaces=0, **extra):
    row = dict(uid=uid, day="2026-12-01", split="train", app="a", ts="2026-12-01T10:00:00", prev=["the"],
               keys=[key(c) for c in word] + [key(None, "BKSP")] * backspaces, route=route, final=final,
               autoFrom=word if route == "AUTO_APPLIED" else None, reverted=False, signals={})
    row.update(extra)
    return row


def event(kind, ident, **fields):
    return dict(type=kind, id=ident, _stream="s", _uid=f"s:{ident}", **fields)


class GateExamplesTest(unittest.TestCase):
    def examples(self, slots, events):
        with tempfile.TemporaryDirectory() as temp:
            paths = []
            for name, rows in (("slots", slots), ("events", events)):
                path = Path(temp) / f"{name}.jsonl.gz"
                with gzip.open(path, "wt") as fh:
                    fh.writelines(json.dumps(r) + "\n" for r in rows)
                paths.append(path)
            return build_gate.read_examples(paths[0], lambda w, day: True, build_gate.load_undos(paths[1]))

    def test_undo_the_slot_missed_is_not_a_good_correction(self):
        events = [
            event("AUTO_APPLIED", 1, slot="x:1", typed="fso", applied="fos"),
            event("WORD_SLOT", 2, slot="x:1"),
            event("REVERTED", 3, undoes=1, typed="fso", rejected="fos", slot="x:2"),
        ]
        ex = self.examples([slot("s:2", "fso", "fos")], events)
        self.assertEqual([(e["kind"], e["typed"], e["want"]) for e in ex], [("AUTO_REV", "fso", "fso")])

    def test_undo_backspace_does_not_lose_the_word(self):
        row = slot("s:2", "fso", "fso", backspaces=1, reverted=True, revertedTo="fso", revertedFrom="fos")
        ex = self.examples([row], [])
        self.assertEqual([(e["kind"], len(e["taps"])) for e in ex], [("AUTO_REV", 3)])

    def test_undo_then_edited_is_not_a_self_fix(self):
        row = slot("s:2", "tge", "the", route="TYPED_THROUGH", backspaces=1,
                   reverted=True, revertedTo="tge", revertedFrom="tie")
        self.assertEqual([e["kind"] for e in self.examples([row], [])], ["AUTO_REV"])

    def test_correction_nobody_undid_stays_good(self):
        ex = self.examples([slot("s:2", "teh", "the")], [event("WORD_SLOT", 2, slot="x:1")])
        self.assertEqual([(e["kind"], e["want"]) for e in ex], [("AUTO_OK", "the")])


if __name__ == "__main__":
    unittest.main()
