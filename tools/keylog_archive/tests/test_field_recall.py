"""Tests for the field recall builder (tools/keylog_archive/field_recall.py)."""

from __future__ import annotations

import sys
import tempfile
import unittest
from datetime import date
from pathlib import Path

HERE = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(HERE))

import field_recall  # noqa: E402

SAMSARA = "com.samsara.driver"


def slot(sess: str, day: str, sec: int, final: str, commit=None, route="ABANDONED", field=100,
         hint="", app=SAMSARA, variation="normal") -> dict:
    return {"v": 4, "type": "WORD_SLOT", "id": sec, "sess": sess, "_stream": "s", "_day": day,
            "ts": f"{day}T10:00:{sec:02d}.000",
            "ctx": {"app": app, "fieldId": field, "hint": hint, "inputVariation": variation},
            "outcome": {"final": final, "route": route, "commitChar": commit}}


def visit(sess, day, *parts, **kw):
    return [slot(sess, day, i, final, commit, **kw) for i, (final, commit) in enumerate(parts)]


class RebuildTest(unittest.TestCase):
    def test_no_commit_char_continues_the_word(self):
        self.assertEqual("Denison", field_recall.rebuild_text(visit("a", "2026-09-01", ("D", None), ("enison", None))))

    def test_space_joins_words(self):
        self.assertEqual("No cams", field_recall.rebuild_text(
            visit("a", "2026-09-01", ("No", " "), ("cams", None), hint="Enter Comment *")))

    def test_picked_words_without_commit_char_keep_their_space(self):
        self.assertEqual("No cams", field_recall.rebuild_text(
            visit("a", "2026-09-01", ("No", None), ("cams", None), route="BAR_PICK")))

    def test_separate_attachments_are_separate_visits(self):
        ev = visit("a", "2026-09-01", ("On site", None)) + visit("a", "2026-09-01", ("Copy that", None))
        for i, e in enumerate(ev):
            e["ctx"]["inputSession"] = i
        self.assertEqual(2, len(field_recall.field_visits(ev)))

    def test_plates_are_uppercased(self):
        self.assertEqual("VVM2589", field_recall.clean_entry("Vvm2589"))
        self.assertEqual("124", field_recall.clean_entry("124"))
        self.assertEqual("No cams", field_recall.clean_entry("No cams"))
        self.assertEqual("10-4", field_recall.clean_entry("10-4"))

    def test_many_voice_slots_are_not_guessed(self):
        v = visit("a", "2026-09-01", ("Mud", None), ("flap", None), route="VOICE")
        self.assertIsNone(field_recall.rebuild_text(v))


class BuildTest(unittest.TestCase):
    def events(self):
        ev = []
        for i, day in enumerate(["2026-09-01", "2026-09-05", "2026-10-01"]):
            ev += visit(f"d{i}", day, ("D", None), ("enison", None), field=10 + i)
            ev += visit(f"d{i}", day, ("No", " "), ("cams", None), field=50 + i, hint="Enter Comment *")
        ev += visit("p1", "2026-09-02", ("V", None), ("vm2589", None), field=70)
        ev += visit("p2", "2026-09-09", ("V", None), ("vm2589", None), field=71)
        ev += visit("once", "2026-09-03", ("ss4966", None), field=80)          # one day only
        ev += visit("w", "2026-09-03", ("ok", None), field=81)                 # short plain word
        ev += visit("w2", "2026-09-04", ("ok", None), field=82)
        for i, day in enumerate(["2026-09-01", "2026-09-02"]):
            ev += visit(f"e{i}", day, ("sam@example.com", None), field=90)     # address-shaped
            ev += visit(f"m{i}", day, ("hunter22", None), field=91, variation="web_password")
            ev += visit(f"c{i}", day, ("482913", None), field=92, hint="Verification code")
            ev += visit(f"n{i}", day, ("5551234567", None), field=93)          # long digit run
        return ev

    def test_build(self):
        rows = field_recall.build(self.events(), today=date(2026, 10, 1))
        by_field = {(a, h): [e for a2, h2, e, _ in rows if (a2, h2) == (a, h)] for a, h, _, _ in rows}
        self.assertEqual(["Denison", "VVM2589"], by_field[(SAMSARA, "")])
        self.assertEqual(["No cams"], by_field[(SAMSARA, "Enter Comment *")])
        self.assertEqual(["Denison", "No cams", "VVM2589"], by_field[(SAMSARA, "*")])
        flat = {e for _, _, e, _ in rows}
        for leaked in ("ss4966", "ok", "sam@example.com", "hunter22", "482913", "5551234567"):
            self.assertNotIn(leaked, flat)

    def test_only_chosen_apps(self):
        ev = []
        for i, day in enumerate(["2026-09-01", "2026-09-02"]):
            ev += visit(f"r{i}", day, ("private search", None), app="com.reddit.frontpage")
        self.assertEqual([], field_recall.build(ev))
        self.assertTrue(field_recall.build(ev, apps=None))

    def test_recent_days_weigh_more(self):
        old = visit("o1", "2026-01-01", ("old entry", None)) + visit("o2", "2026-01-02", ("old entry", None))
        new = visit("n1", "2026-09-01", ("new entry", None), field=2) + visit("n2", "2026-09-02", ("new entry", None), field=2)
        rows = field_recall.build(old + new, today=date(2026, 9, 2))
        field_rows = [e for _, h, e, _ in rows if h == ""]
        self.assertEqual(["new entry", "old entry"], field_rows)

    def test_tsv(self):
        rows = field_recall.build(self.events(), today=date(2026, 10, 1))
        with tempfile.TemporaryDirectory() as d:
            p = Path(d) / "out" / "field_recall.tsv"
            field_recall.write_tsv(rows, p)
            lines = p.read_text().splitlines()
        self.assertTrue(lines[0].startswith("#"))
        self.assertIn(f"{SAMSARA}\t\tDenison", "\n".join(lines))
        self.assertTrue(all(len(line.split("\t")) == 4 for line in lines))


if __name__ == "__main__":
    unittest.main()
