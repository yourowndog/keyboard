#!/usr/bin/env python3
"""Build the field recall asset: whole entries Sam keeps typing into the same app field.

Samsara Driver is the case that motivated it. Every shift Sam types the same unit
numbers, plates (``vm2589``, ``wf3701``), the same yard (``Denison``) and the same
DVIR comment (``No cams``) into the same few fields. Word suggestions never help
there: half of those entries are not words, and the field resets its composing
text after the first character. A recall chip that types the whole entry does.

The builder reads v4 ``WORD_SLOT`` events from a dataset build, rebuilds what was
typed into each field visit, and keeps entries that came back on at least
``--min-days`` different days. The output is a TSV the keyboard packs from the
gitignored ``private-assets/`` folder; nothing is learned on the phone.

    python3 tools/keylog_archive/field_recall.py --build ~/datasets/sam-keylog/derived/current \
        --out ~/harvests/2026-12-12/field_recall.tsv

Output lines: ``app<TAB>hint<TAB>entry<TAB>weight``. ``hint`` is the field's hint
text (React Native apps like Samsara renumber field ids on every screen, so the
hint is the only stable name a field has), or ``*`` for entries offered in every
field of the app. The header line starts with ``#``.

Privacy: the dataset build already drops password, number, terminal and
no-learning fields. This builder also drops literal fields (email, URL), anything
address- or secret-shaped, and long digit runs that look like phone numbers or codes.
"""

from __future__ import annotations

import argparse
import gzip
import json
import re
import sys
from collections import Counter, defaultdict
from datetime import date
from pathlib import Path

LITERAL_VARIATIONS = {"email_address", "uri", "password", "web_email_address", "web_password",
                      "visible_password", "number_password"}
SECRET_HINT = re.compile(r"pass|pin\b|otp|code|token|secret|card|cvv|ssn", re.I)
LONG_DIGITS = re.compile(r"\d{8,}")
ADDRESSY = re.compile(r"@|://|www\.", re.I)
SPACE = re.compile(r"\s+")

# Recall chips show the moment a field opens, so an app has to be one where Sam asked
# for them. Search boxes elsewhere (a browser, Reddit) hold history nobody wants
# offered on screen. Add an app here once Sam asks for it; --all-apps is for study.
DEFAULT_APPS = frozenset({"com.samsara.driver", "com.Slack"})

DEFAULT_MIN_DAYS = 2
DEFAULT_PER_FIELD = 24
DEFAULT_PER_APP = 24
HALF_LIFE_DAYS = 60.0
MAX_LEN = 80


def rows(path: Path):
    with gzip.open(path, "rt", encoding="utf-8") as fh:
        for line in fh:
            try:
                yield json.loads(line)
            except json.JSONDecodeError:
                continue


def field_visits(events, apps=DEFAULT_APPS) -> dict[tuple, list[dict]]:
    """Group v4 slots by (stream, session, input session, app, field id, hint): one group per field visit."""
    visits: dict[tuple, list[dict]] = defaultdict(list)
    for e in events:
        if e.get("type") != "WORD_SLOT":
            continue
        ctx = e.get("ctx") or {}
        app = ctx.get("app")
        if not app or (apps is not None and app not in apps):
            continue
        if (ctx.get("inputVariation") or "").lower() in LITERAL_VARIATIONS:
            continue
        hint = (ctx.get("hint") or "").strip()
        if hint and SECRET_HINT.search(hint):
            continue
        # inputSession rotates on every attach to a field; sess only when the app changes.
        key = (e.get("_stream"), e.get("sess"), ctx.get("inputSession"), app, ctx.get("fieldId"), hint)
        visits[key].append(e)
    return visits


def rebuild_text(slots: list[dict]) -> str | None:
    """What was typed into the field, from its slots in order.

    A slot's ``commitChar`` is what ended it: a space or punctuation joins the next
    slot after it. An abandoned slot with no commit char means the field dropped
    the composing text mid-word (Samsara does this after the first letter), so the
    next slot continues the same word: ``D`` + ``enison`` -> ``Denison``. Any other
    slot without one (a glide, a bar pick, a recall chip) was followed by a space. Several dictated words share
    one timestamp and arrive unordered, so a visit with more than one voice slot is
    left out rather than guessed.
    """
    slots = sorted(slots, key=lambda s: (s.get("ts") or "", s.get("id") or 0))
    if sum(1 for s in slots if (s.get("outcome") or {}).get("route") == "VOICE") > 1:
        return None
    out: list[str] = []
    for s in slots:
        o = s.get("outcome") or {}
        final = o.get("final") or ""
        if not final:
            continue
        out.append(final)
        cc = o.get("commitChar")
        if cc:
            out.append(" " if cc.isspace() else cc + " ")
        elif o.get("route") != "ABANDONED":
            out.append(" ")
    text = SPACE.sub(" ", "".join(out)).strip()
    return text or None


def keep_entry(text: str) -> bool:
    if len(text) < 2 or len(text) > MAX_LEN:
        return False
    if ADDRESSY.search(text) or LONG_DIGITS.search(text):
        return False
    if not any(ch.isalnum() for ch in text):
        return False
    words = text.split(" ")
    # A single short plain word is what word suggestions are for; keep it only when it
    # is something they cannot offer (a plate, a unit number) or long enough to matter.
    if len(words) == 1 and not any(ch.isdigit() for ch in text) and len(text) < 5:
        return False
    return True


PLATE = re.compile(r"^(?=.*[A-Za-z])(?=.*\d)[A-Za-z0-9-]+$")


def clean_entry(text: str) -> str:
    text = text.rstrip(" ,;:")
    # Plates and unit codes are uppercase on the vehicle; Sam types them in lowercase.
    # The letters are kept as typed otherwise: VVM2589 really starts with two Vs.
    return text.upper() if PLATE.match(text) else text


def build(events, today: date | None = None, min_days: int = DEFAULT_MIN_DAYS,
          per_field: int = DEFAULT_PER_FIELD, per_app: int = DEFAULT_PER_APP,
          apps=DEFAULT_APPS) -> list[tuple[str, str, str, float]]:
    """Return (app, hint, entry, weight) rows, best first within each field. ``apps=None`` means every app."""
    visits = field_visits(events, apps)
    # (app, hint, lowered entry) -> forms, days, weight
    forms: dict[tuple, Counter] = defaultdict(Counter)
    days: dict[tuple, set] = defaultdict(set)
    last_day: dict[tuple, str] = {}
    for (_, _, _, app, _, hint), slots in visits.items():
        text = rebuild_text(slots)
        if not text:
            continue
        text = clean_entry(text)
        if not keep_entry(text):
            continue
        day = (slots[0].get("_day") or (slots[0].get("ts") or "")[:10])
        k = (app, hint, text.lower())
        forms[k][text] += 1
        days[k].add(day)
        last_day[k] = max(last_day.get(k, ""), day)

    if today is None:
        today = max((date.fromisoformat(d) for d in last_day.values() if d), default=date.today())

    def weight(k: tuple) -> float:
        w = 0.0
        for d in days[k]:
            try:
                age = (today - date.fromisoformat(d)).days
            except ValueError:
                age = 0
            w += 0.5 ** (max(age, 0) / HALF_LIFE_DAYS)
        return round(w, 3)

    per_field_rows: dict[tuple, list] = defaultdict(list)
    per_app_rows: dict[str, dict[str, list]] = defaultdict(dict)
    for k, counter in forms.items():
        if len(days[k]) < min_days:
            continue
        app, hint, low = k
        entry = counter.most_common(1)[0][0]
        w = weight(k)
        per_field_rows[(app, hint)].append((entry, w))
        cur = per_app_rows[app].get(low)
        if cur is None:
            per_app_rows[app][low] = [entry, w]
        else:
            cur[1] += w

    out: list[tuple[str, str, str, float]] = []
    for (app, hint), items in sorted(per_field_rows.items()):
        items.sort(key=lambda x: (-x[1], x[0]))
        for entry, w in items[:per_field]:
            out.append((app, hint, entry, w))
    for app, items in sorted(per_app_rows.items()):
        ranked = sorted(items.values(), key=lambda x: (-x[1], x[0]))
        for entry, w in ranked[:per_app]:
            out.append((app, "*", entry, round(w, 3)))
    return out


def write_tsv(rows_out, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", encoding="utf-8") as fh:
        fh.write("#app\thint\tentry\tweight\n")
        for app, hint, entry, w in rows_out:
            fh.write(f"{app}\t{hint.replace(chr(9), ' ')}\t{entry}\t{w}\n")


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--build", type=Path, required=True, help="dataset build folder (derived/current)")
    ap.add_argument("--out", type=Path, required=True, help="where to write field_recall.tsv")
    ap.add_argument("--min-days", type=int, default=DEFAULT_MIN_DAYS)
    ap.add_argument("--app", action="append", default=None,
                    help="only these packages (repeatable); default: " + ", ".join(sorted(DEFAULT_APPS)))
    ap.add_argument("--all-apps", action="store_true", help="every app in the build (for study, not for shipping)")
    args = ap.parse_args()
    events = rows(args.build / "events.jsonl.gz")
    apps = None if args.all_apps else (frozenset(args.app) if args.app else DEFAULT_APPS)
    out = build(events, min_days=args.min_days, apps=apps)
    write_tsv(out, args.out)
    apps = Counter(r[0] for r in out if r[1] != "*")
    print(f"wrote {len(out)} rows to {args.out}")
    for app, n in apps.most_common(15):
        print(f"  {app}: {n} field entries")
    return 0


if __name__ == "__main__":
    sys.exit(main())
