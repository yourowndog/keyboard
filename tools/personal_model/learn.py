"""Turn Sam's typing history into the assets the keyboard ships with.

Everything takes a set of days, so the same code builds the arm that is scored
(days before the test window) and the asset that ships (every day).
"""
from __future__ import annotations

import gzip
import json
import math
import re
from collections import Counter, defaultdict
from pathlib import Path

from engine import KEY, Lexicon, osa

WORD = re.compile(r"^[a-z][a-z']*$")
STRIP = ".,!?;:\"()[]{}*_`~<>"
TYPED_ROUTES = ("TYPED_THROUGH", "AUTO_APPLIED", "BAR_PICK")


def norm(w) -> str | None:
    w = (w or "").strip().strip(STRIP).replace("\u2019", "'").lower()
    return w if WORD.match(w) and len(w) <= 32 else None


def rows(path: Path):
    with gzip.open(path, "rt", encoding="utf-8") as fh:
        for line in fh:
            yield json.loads(line)


def replay(keys):
    """Letters left standing, and each buffer as it stood before a run of backspaces."""
    buf, attempts, back = [], [], False
    for k in keys:
        c, name = k[1], k[2]
        if name in ("BKSP", "BKSP_WORD"):
            if not back and buf:
                attempts.append(list(buf))
            buf = [] if name == "BKSP_WORD" else buf[:-1]
            back = True
            continue
        back = False
        if c and len(c) == 1 and (c.isalpha() or c == "'"):
            buf.append((c.lower(), k[5], k[6]))
    return buf, attempts


def text(buf) -> str:
    return "".join(t[0] for t in buf)


class History:
    """The dataset build, reduced to what the learners and the bench need."""

    def __init__(self, build: Path):
        self.words = []          # (day, session+app, word or None, source)
        for r in rows(build / "words.jsonl.gz"):
            if r.get("input") != "PASTE":
                self.words.append((r["day"], (r.get("sess"), r.get("app")), norm(r.get("word")), r.get("input")))
        self.undos, self.stuck = self._undos(build)
        self.examples = self._examples(build)
        self.days = sorted({w[0] for w in self.words})

    @staticmethod
    def _undos(build: Path):
        """What Sam did straight after undoing a correction.

        kept      he typed on: the word was right as typed (`ur`, `mt`, `ui`)
        reworked  he backspaced further and rewrote it: a typo, and the rewrite is the answer
                  (`snd` -> end, undone, -> and)
        unclear   anything else
        """
        events = defaultdict(list)
        applied, uid, fired, taken_back = {}, {}, [], set()
        with gzip.open(build / "events.jsonl.gz", "rt", encoding="utf-8") as fh:
            for line in fh:
                if not any(f'"{t}"' in line for t in ("REVERTED", "WORD_SLOT", "AUTO_APPLIED", "WORD_COMMITTED")):
                    continue
                e = json.loads(line)
                t = e.get("type")
                if t == "AUTO_APPLIED":
                    fired.append((e["_stream"], e.get("id"), e["_day"], norm(e.get("typed")), norm(e.get("applied"))))
                    applied[(e["_stream"], e.get("id"))] = e.get("slot")
                if t in ("REVERTED", "WORD_COMMITTED"):
                    word = e.get("typed") if t == "REVERTED" else (e.get("word") or e.get("final") or e.get("text"))
                elif t == "WORD_SLOT":
                    word = (e.get("outcome") or {}).get("final")
                    uid[(e["_stream"], e.get("slot"))] = e["_uid"]
                else:
                    word = e.get("typed")
                events[(e["_stream"], e.get("sess"))].append(
                    (e["ts"], e.get("id") or 0, t, word, e.get("rejected"), e["_day"], e.get("undoes"),
                     e.get("slot"), e["_stream"]))
        out = []
        for evs in events.values():
            evs.sort(key=lambda x: (x[0], x[1]))
            slots = any(x[2] == "WORD_SLOT" for x in evs)
            for i, (_ts, _id, t, word, rejected, day, undoes, _slot, stream) in enumerate(evs):
                if t != "REVERTED":
                    continue
                taken_back.add((stream, undoes))
                typed, bad = norm(word), norm(rejected)
                if not typed or typed == bad:
                    continue
                fate, want = "unclear", None
                nxt = evs[i + 1] if i + 1 < len(evs) else None
                if nxt and nxt[2] == "WORD_SLOT":
                    fate = "kept"
                elif nxt and nxt[2] in ("WORD_COMMITTED", "AUTO_APPLIED"):
                    new = norm(nxt[3])
                    if new == typed:
                        fate = "kept"
                    elif new and new.endswith(typed[1:]) and len(new) < len(typed):
                        pass  # the log kept only the end of the rewrite
                    elif new and osa(typed, new) <= 2 and len(new) >= len(typed):
                        fate, want = "reworked", new
                    elif new and not slots:
                        fate = "kept"  # before v4 every word logs only its commit: this is the next word
                out.append(dict(day=day, typed=typed, bad=bad, fate=fate, want=want,
                                uid=uid.get((stream, applied.get((stream, undoes))))))
        stuck = [(day, a) for stream, i, day, a, b in fired if a and a != b and (stream, i) not in taken_back]
        return out, stuck

    def _examples(self, build: Path):
        undone = {u["uid"]: u for u in self.undos if u["uid"]}
        out = []
        for s in rows(build / "typing_slots.jsonl.gz"):
            final = norm(s.get("final"))
            prev = norm((s.get("prev") or [None])[-1])
            buf, attempts = replay(s["keys"])
            typed, route = text(buf), s.get("route")
            base = dict(day=s["day"], app=s.get("app"), prev=prev, engine=(s.get("gate") or {}))
            u = undone.get(s["uid"])
            if u or s.get("reverted"):
                if not u or u["fate"] == "unclear":
                    continue
                src = next((b for b in [buf] + attempts if text(b) == u["typed"]), None)
                if u["fate"] == "kept":
                    out.append(dict(base, kind="KEPT", typed=u["typed"], want=u["typed"], taps=src, phone=u["bad"]))
                elif u["want"]:
                    out.append(dict(base, kind="REWORK", typed=u["typed"], want=u["want"], taps=src, phone=u["bad"]))
                continue
            if not final or route not in TYPED_ROUTES:
                continue
            bksp = (s.get("signals") or {}).get("totalBksp")
            if route == "TYPED_THROUGH" and not bksp and typed == final and len(typed) >= 2:
                out.append(dict(base, kind="KEEP", typed=typed, want=typed, taps=buf, phone=typed))
            elif route == "AUTO_APPLIED" and norm(s.get("autoFrom")) == typed != final:
                out.append(dict(base, kind="STUCK", typed=typed, want=final, taps=buf, phone=final))
            if attempts:
                first = attempts[0]
                a = text(first)
                if len(a) >= 2 and len(a) >= len(final) - 1 and a != final and osa(a, final) <= 2:
                    out.append(dict(base, kind="SELF_FIX", typed=a, want=final, taps=first, phone=None))
        return out


# ---------------------------------------------------------------- learners

def word_counts(h: History, days: set[str]) -> Counter:
    return Counter(w for d, _s, w, _i in h.words if w and d in days)


def lexicon(h: History, days: set[str], seed: Lexicon | None = None) -> Lexicon:
    """Words, refused pairs and insisted words, merged over the seed (which holds older history)."""
    lex = Lexicon(seed.counts if seed else None, seed.learned if seed else (),
                  [(t, r) for t, rs in seed.rejected.items() for r in rs] if seed else ())
    for w, n in word_counts(h, days).items():
        if len(w) >= 2:
            lex.counts[w] = max(lex.counts.get(w, 0), n)
    for u in h.undos:
        if u["day"] in days and u["fate"] != "reworked":
            lex.learned.add(u["typed"])
            if u["bad"]:
                lex.rejected[u["typed"]].add(u["bad"])
    return lex


def proven(h: History, days: set[str], min_kept: int = 2, min_days: int = 2) -> dict[str, tuple[int, int]]:
    """Words Sam keeps getting back from autocorrect: undone and then left alone, on two days or more, and clearly more often than it was a slip.

    The lexicon's rival test cannot tell `ur` from a slip for `it`, because `it` is so common.
    What Sam does next can: after a real slip he rewrites the word, after `ur` he types on.
    Returns {word: (times kept, times it was a slip)}.
    """
    kept, kept_days, slip = Counter(), defaultdict(set), Counter()
    for u in h.undos:
        if u["day"] not in days:
            continue
        if u["fate"] == "kept":
            kept[u["typed"]] += 1
            kept_days[u["typed"]].add(u["day"])
        elif u["fate"] == "reworked":
            slip[u["typed"]] += 1
    for e in h.examples:
        if e["day"] in days and e["kind"] == "SELF_FIX":
            slip[e["typed"]] += 1
    for day, typed in h.stuck:
        if day in days:
            slip[typed] += 1
    return {w: (n, slip[w]) for w, n in kept.items()
            if n >= min_kept and len(kept_days[w]) >= min_days and n > 1.5 * slip[w]}


def bigrams(h: History, days: set[str], shipped: dict, is_word, min_count: int = 2, typed_only: bool = False) -> dict:
    """Word pairs from every day, laid over the shipped table; the larger count wins.

    Both halves must be words (`is_word`). A pair ending in a typo that got away would
    otherwise count as evidence that the typo was meant.
    """
    fresh = Counter()
    prev = {}
    for d, sess, w, src in h.words:
        if d not in days or (typed_only and src == "VOICE"):
            prev.pop(sess, None)
            continue
        p = prev.get(sess)
        if p and w:
            fresh[(p, w)] += 1
        prev[sess] = w
    out = {p: dict(r) for p, r in shipped.items()}
    for (p, w), n in fresh.items():
        if n >= min_count and is_word(p) and is_word(w):
            row = out.setdefault(p, {})
            row[w] = max(row.get(w, 0), n)
    return out


def tap_bias(h: History, days: set[str], min_taps: int = 100) -> dict[str, tuple[float, float]]:
    """Where Sam's thumb really lands on each key, relative to its centre, in key units."""
    acc = defaultdict(list)
    for e in h.examples:
        if e["day"] in days and e["kind"] == "KEEP":
            for c, dx, dy in e["taps"]:
                if dx is not None and c in KEY and abs(dx) < 1.5 and abs(dy) < 1.5:
                    acc[c].append((dx, dy))
    return {c: (round(sum(x for x, _ in v) / len(v), 4), round(sum(y for _, y in v) / len(v), 4))
            for c, v in sorted(acc.items()) if len(v) >= min_taps}


def habits(h: History, days: set[str], weight: float = 1.0, min_count: int = 2, cap: float = 6.0) -> dict:
    """Sam's own recurring slips: {(what comes out, what he meant): score bonus}.

    Only answers Sam gave himself count in full (rewrote it after an undo, or fixed it by
    hand). A correction that merely survived may have gone unnoticed, so it counts a quarter.
    """
    seen, total = Counter(), Counter()
    for e in h.examples:
        if e["day"] not in days or e["kind"] in ("KEEP",):
            continue
        n = {"REWORK": 1.0, "SELF_FIX": 1.0, "STUCK": 0.25, "KEPT": 1.0}[e["kind"]]
        total[e["typed"]] += n
        if e["want"] != e["typed"]:
            seen[(e["typed"], e["want"])] += n
    return {(t, w): round(min(cap, weight * math.log2(1 + n) * n / total[t]), 3)
            for (t, w), n in seen.items() if n >= min_count and n / total[t] >= 0.5}


def next_words(h: History, days: set[str], is_word, top: int = 5) -> dict[str, list[str]]:
    """{"w1 w2" or "w2": what Sam says next, commonest first}. Two-word contexts need three uses,
    one-word contexts two."""
    pair, single = defaultdict(Counter), defaultdict(Counter)
    last = {}
    for d, sess, w, _src in h.words:
        if d not in days or not w:
            last.pop(sess, None)
            continue
        a, b = last.get(sess, (None, None))
        if b:
            single[b][w] += 1
        if a:
            pair[f"{a} {b}"][w] += 1
        last[sess] = (b, w)
    out = {}
    for table, least in ((pair, 3), (single, 2)):
        for ctx, c in table.items():
            if all(is_word(x) for x in ctx.split()):
                best = [w for w, n in sorted(c.items(), key=lambda kv: (-kv[1], kv[0])) if n >= least and is_word(w)][:top]
                if best:
                    out[ctx] = best
    return out
