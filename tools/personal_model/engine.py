"""Python port of the shipped correction engine, with every personal asset pluggable.

The nightly run has to answer "would the keyboard have done better with tonight's
assets?" before anything reaches the phone, so this mirrors, path by path, what
`LatinLanguageProvider.suggest` does with the live settings (neural scorer off):

  shortcut -> missed-space split -> dictionary retrieval + completions
  -> CandidateScorer -> CommitPolicy

`nightly.py` prints how often this port agrees with the pick the phone itself
logged. If you change any of those Kotlin files, change this one too; the
agreement figure is what tells you when they have drifted apart.

Tables are read from the Kotlin sources where they are plain literals, so word
lists cannot drift.
"""
from __future__ import annotations

import math
import re
from collections import defaultdict
from pathlib import Path

NLP = "app/src/main/kotlin/dev/patrickgold/florisboard/ime/nlp/"
DICT = "app/src/main/assets/ime/dict/"
ROWS = (("qwertyuiop", 0.0), ("asdfghjkl", 0.5), ("zxcvbnm", 1.5))
KEY = {c: (i + off, float(r)) for r, (row, off) in enumerate(ROWS) for i, c in enumerate(row)}
LETTERS = "abcdefghijklmnopqrstuvwxyz'"
SPACE_NEIGHBOURS = {c for c, (x, y) in KEY.items()
                    if 0 < math.hypot(x - min(max(x, 2.5), 7.5), y - 3.0) < 1.5}


def osa(a: str, b: str, cap: int = 2) -> int:
    """Optimal string alignment distance, cap + 1 when it exceeds cap."""
    n, m = len(a), len(b)
    if abs(n - m) > cap:
        return cap + 1
    prev2, prev = None, list(range(m + 1))
    for i in range(1, n + 1):
        cur = [i] + [0] * m
        for j in range(1, m + 1):
            v = min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (a[i - 1] != b[j - 1]))
            if i > 1 and j > 1 and a[i - 1] == b[j - 2] and a[i - 2] == b[j - 1]:
                v = min(v, prev2[j - 2] + 1)
            cur[j] = v
        if min(cur) > cap:
            return cap + 1
        prev2, prev = prev, cur
    return min(prev[m], cap + 1)


def one_edit(w: str) -> set[str]:
    out = set()
    for i in range(len(w) + 1):
        for c in LETTERS:
            out.add(w[:i] + c + w[i:])
        if i < len(w):
            out.add(w[:i] + w[i + 1:])
            for c in LETTERS:
                out.add(w[:i] + c + w[i + 1:])
        if i + 1 < len(w):
            out.add(w[:i] + w[i + 1] + w[i] + w[i + 2:])
    out.discard(w)
    return out


def _kt_block(src: str, name: str) -> str:
    """The text of `name = setOf( ... )` / mapOf( ... ), comments removed."""
    start = re.search(r"\b" + name + r"\b[^=\n]*=\s*(?:\n\s*)?(?:setOf|mapOf|buildSet)\s*[({]", src)
    if not start:
        raise ValueError(f"{name} not found; the Kotlin source moved")
    i, depth, out = start.end(), 1, []
    body = re.sub(r"//[^\n]*", "", src[i:])
    for ch in body:
        depth += (ch in "({") - (ch in ")}")
        if depth == 0:
            break
        out.append(ch)
    return "".join(out)


def _strings(text: str) -> list[str]:
    return re.findall(r'"((?:[^"\\]|\\.)*)"', text)


class Base:
    """Everything that ships in the repository: the same for every arm."""

    def __init__(self, repo: Path):
        read = lambda rel: (Path(repo) / rel).read_text(encoding="utf-8")
        self.freq, self.display = {}, {}
        for line in read(DICT + "unified_dictionary.tsv").splitlines():
            raw, _, f = line.partition("\t")
            if not raw or len(raw) > 48 or not f.strip().isdigit():
                continue
            low = raw.lower()
            if low in self.freq and self.freq[low] >= int(f):
                continue
            self.freq[low] = int(f)
            self.display[low] = raw
        sym = read(NLP + "SymSpellManager.kt")
        self.two = set(_strings(_kt_block(sym, "TWO_LETTER_WHITELIST")))
        over = re.search(r"USER_OVERRIDES = listOf\((.*?)\n    \)", sym, re.S).group(1)
        self.overrides = {w.lower(): w for w in _strings(re.sub(r"//[^\n]*", "", over))}
        self.logf = {w: math.log(f + 1.0) for w, f in self.freq.items()}
        self.logf.update({w: math.log(10_000_001.0) for w in self.overrides})
        con = read(NLP + "shared/ContractionRules.kt")
        s = _strings(_kt_block(con, "SHORTCUTS"))
        self.shortcuts = dict(zip(s[::2], s[1::2]))
        self.soft = set(_strings(_kt_block(con, "SOFT_GRAMMAR_CANDIDATES")))
        self.licensed = {x.lower() for x in _strings(con[con.index("LICENSED_FORMS"):con.index("LICENSED_FORMS") + 3000])
                         if "'" in x} | {v.lower() for v in self.shortcuts.values()} | self.soft | {"he'll", "she'll"}
        ctx = read(NLP + "shared/ContextualEvidence.kt")
        self.poss = set(_strings(_kt_block(ctx, "POSSESSIVE_CONTEXTS"))) | set(_strings(_kt_block(ctx, "DETERMINERS")))
        pers = read(NLP + "PersonalPreferences.kt")
        self.anti = defaultdict(set)
        for k, vs in re.findall(r'"([^"]+)" to listOf\(([^)]*)\)', pers):
            self.anti[k.lower()] |= {v.lower() for v in _strings(vs)}
        self.protected = set(_strings(_kt_block(read(NLP + "ProtectedVocabulary.kt"), "BUILT_IN_FORMS")))
        self.protected |= {x.strip().lower() for x in read(DICT + "protected_forms.txt").splitlines() if x.strip()}
        self.bigrams = load_bigrams((Path(repo) / DICT / "final_mobile_bigrams.tsv"))
        self._prefix = defaultdict(list)
        for w, f in sorted(self.freq.items(), key=lambda kv: -kv[1]):
            if len(w) >= 2 and (len(w) != 2 or w in self.two):
                for n in range(1, min(3, len(w)) + 1):
                    b = self._prefix[w[:n]]
                    if n == 3 or len(b) < 300:
                        b.append(w)
        self._deletes = None
        self._cache = {}

    def has(self, w: str) -> bool:
        return w in self.freq or w in self.overrides

    def within_two(self, t: str) -> list[tuple[str, int]]:
        """DictionaryRepository.findWithinTwoEdits: nearest first, commonest first, 50 at most."""
        if t in self._cache:
            return self._cache[t]
        if self._deletes is None:
            self._deletes = defaultdict(list)
            for w in set(self.freq) | set(self.overrides):
                if len(w) <= 26:
                    for d in _deletes(w):
                        self._deletes[d].append(w)
        seen = set()
        for d in _deletes(t):
            seen.update(self._deletes.get(d, ()))
        res = [(w, d) for w in seen for d in (osa(t, w),) if d <= 2]
        fr = lambda w: 10_000_000 if w in self.overrides and w not in self.freq else self.freq.get(w, 0)
        res.sort(key=lambda wd: (wd[1], -fr(wd[0])))
        self._cache[t] = res[:50]
        return self._cache[t]

    def completions(self, t: str) -> list[str]:
        return [w for w in self._prefix.get(t[:3], ()) if w.startswith(t)]


def _deletes(w: str, depth: int = 2) -> set[str]:
    out, frontier = {w}, {w}
    for _ in range(depth):
        frontier = {x[:i] + x[i + 1:] for x in frontier for i in range(len(x))}
        out |= frontier
    return out


def load_bigrams(path: Path) -> dict[str, dict[str, int]]:
    table: dict[str, dict[str, int]] = defaultdict(dict)
    for line in Path(path).read_text(encoding="utf-8").splitlines():
        pair, _, n = line.partition("\t")
        a, _, b = pair.partition(" ")
        if a and b and n.strip().isdigit():
            table[a.lower()][b.lower()] = int(n)
    return dict(table)


class Lexicon:
    """PersonalLexiconState."""

    def __init__(self, counts=None, learned=(), rejected=(), proven=()):
        self.counts = dict(counts or {})
        self.learned, self.proven = set(learned), set(proven)
        self.rejected = defaultdict(set)
        for t, r in rejected:
            self.rejected[t].add(r)
        self._shape = {}

    def typo_shaped(self, w: str) -> bool:
        if w in self.proven:
            return False
        if w not in self._shape:
            rival = max((self.counts.get(v, 0) for v in one_edit(w)), default=0)
            self._shape[w] = self.counts.get(w, 0) * 5 < rival
        return self._shape[w]

    def known(self, w: str) -> bool:
        if len(w) < 2:
            return False
        if w not in self.proven and w not in self.learned and self.counts.get(w, 0) < 3:
            return False
        return not self.typo_shaped(w)

    def refuses(self, t: str, c: str) -> bool:
        return c in self.rejected.get(t, ()) and not self.typo_shaped(t)


class Engine:
    """One arm: the shipped tables plus one set of personal assets."""

    def __init__(self, base: Base, bigrams=None, lexicon: Lexicon | None = None, bias=None, habits=None, habitual=True):
        self.b = base
        self.bi = base.bigrams if bigrams is None else bigrams
        self.mx = {p: max(r.values()) for p, r in self.bi.items() if r}
        self.lex = lexicon or Lexicon()
        self.bias = bias or {}
        self.habits = habits or {}
        self.habitual = habitual

    # -- scoring
    def bigram_bonus(self, prev, w) -> float | None:
        n = self.bi.get(prev, {}).get(w) if prev else None
        return None if n is None else math.log(n + 1.0) / math.log(max(1, self.mx[prev]) + 1.0)

    def _sub(self, typed: str, want: str, tap) -> float:
        a, b = KEY.get(typed), KEY.get(want)
        if a is None or b is None:
            return 2.0
        if tap is None or tap[1] is None:
            return min(2.0, math.hypot(a[0] - b[0], a[1] - b[1]))
        x, y = a[0] + tap[1], a[1] + tap[2]
        ta, tb = self.bias.get(typed, (0.0, 0.0)), self.bias.get(want, (0.0, 0.0))
        d = math.hypot(x - b[0] - tb[0], y - b[1] - tb[1]) - math.hypot(x - a[0] - ta[0], y - a[1] - ta[1])
        return min(2.0, max(0.1, d))

    def spatial(self, t: str, c: str, taps=None) -> float:
        cost, n, i = 0.0, min(len(t), len(c)), 0
        while i < n:
            if t[i] == c[i]:
                i += 1
                continue
            if i + 1 < n and t[i] == c[i + 1] and t[i + 1] == c[i]:
                cost += 0.3
                i += 2
                continue
            tap = taps[i] if taps and i < len(taps) and taps[i] and taps[i][0] == t[i] else None
            cost += self._sub(t[i], c[i], tap)
            i += 1
        return cost + abs(len(t) - len(c)) * 0.5

    def score(self, t: str, c: str, dist: float, prev, taps) -> float:
        """CandidateScorer.score: lower is better."""
        b = self.b
        s = dist + self.spatial(t, c, taps)
        if prev:
            if prev in b.poss and c in b.soft:
                s += 50.0
            row = self.bi.get(prev, {})
            if row.get(t, 0) > 0 and row[t] >= row.get(c, 0) * 2:
                s += 20.0
            bonus = self.bigram_bonus(prev, c)
            s += 0.2 if bonus is None else -5.0 * bonus
        f = b.logf.get(c, 0.0)
        if "'" in c and c in b.licensed:
            tn, cn = t.replace("'", ""), c.replace("'", "")
            if tn == cn:
                s -= 20.0
            elif f >= 8.5 and self.spatial(tn, cn) < 2.0:
                s -= 10.0
        if dist == 0 and self.spatial(t, c) == 0:
            s -= 100.0
        habit = self.habits.get((t, c))
        if habit:
            s -= habit
        return s - f * 0.1

    # -- the pipeline
    def refused(self, t: str, c: str) -> bool:
        return c in self.b.anti.get(t, ()) or self.lex.refuses(t, c)

    def knows(self, w: str) -> bool:
        return self.b.has(w) or self.lex.known(w)

    def split(self, t: str) -> str | None:
        """WordSegmentation.findUniqueHighConfidence."""
        if not 5 <= len(t) <= 24 or not t.isalpha() or self.knows(t):
            return None
        found = set()
        for i in range(2, len(t) - 1):
            l, r = t[:i], t[i:]
            if r in self.bi.get(l, ()) and self.knows(l) and self.knows(r):
                found.add(f"{l} {r}")
        for i in range(2, len(t) - 2):
            l, r = t[:i], t[i + 1:]
            if t[i] in SPACE_NEIGHBOURS and r in self.bi.get(l, ()) and self.knows(l) and self.knows(r):
                found.add(f"{l} {r}")
        if found:
            return found.pop() if len(found) == 1 else None
        return self.habitual_split(t) if self.habitual else None

    def habitual_split(self, t: str) -> str | None:
        """WordSegmentation.findFromHabit: both halves are words Sam uses all the time."""
        use = self.lex.counts.get
        if any(self.lex.counts.get(v, 0) >= 5 for v in one_edit(t)) and not (t[-1] == "i" and use(t[:-1], 0) >= 30):
            return None
        best, second = (0.0, None), 0.0
        for i in range(2, len(t)):
            l, r = t[:i], t[i:]
            if len(r) == 1 and r != "i":
                continue
            a, b = use(l, 0), 10_000 if r == "i" else use(r, 0)
            need = 100 if 2 in (len(l), len(r)) else 30
            if min(a, b) < need or not self.knows(l) or not (r == "i" or self.knows(r)):
                continue
            s = math.log(a) + math.log(b)
            if s > best[0]:
                best, second = (s, f"{l} {r}"), best[0]
            else:
                second = max(second, s)
        return best[1] if best[0] - second >= math.log(5) else None

    def ranked(self, t: str, prev=None, taps=None) -> list[tuple[str, bool]]:
        """The bar for `t`, best first: (word, is an edit-distance correction)."""
        b = self.b
        edits = [(w, float(d)) for w, d in b.within_two(t)
                 if (len(w) != 2 or w in b.two) and not self.refused(t, w)]
        have = {w for w, _ in edits}
        comp = sorted(b.completions(t), key=lambda w: -(math.log(b.freq[w] + 1.0) + 2.0 * (self.bigram_bonus(prev, w) or 0.0)))
        comp = [w for w in comp[:10] if w not in have and not self.refused(t, w)]
        scored = [(self.score(t, w, d, prev, taps), w, True) for w, d in edits]
        scored += [(self.score(t, w, 0.0, prev, taps), w, False) for w in comp]
        scored.sort(key=lambda x: x[0])
        return [(w, e) for _s, w, e in scored]

    def commit(self, t: str, prev=None, taps=None) -> str:
        """What space would commit for typed `t` (lowercase). `t` itself when nothing fires."""
        b = self.b
        guarded = t in b.protected
        if t in b.shortcuts:
            c = b.shortcuts[t].lower()
            if not guarded and not self.refused(t, c):
                return c
        s = self.split(t)
        if s and not guarded:
            return t if self.refused(t, s) else s
        top = self.ranked(t, prev, taps)
        if not top or guarded or len(t) < 2:
            return t
        w, is_edit = top[0]
        if w == t or not is_edit or self.lex.known(t) or any(x == t for x, _ in top):
            return t
        letters = [c for c in b.display.get(w, b.overrides.get(w, w)) if c.isalpha()]
        if len(letters) == 1 or all(c.isupper() for c in letters):
            return t
        return w

    def predict(self, prev, n: int = 3) -> list[str]:
        row = self.bi.get(prev, {}) if prev else {}
        return [w for w, _ in sorted(row.items(), key=lambda kv: -kv[1])[:n]]
