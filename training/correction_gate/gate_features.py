"""Feature contract for the boosted-tree correction gate.

This module is the single definition of what the gate sees. The Kotlin port
(`ime/nlp/gate/GateFeatures.kt`) must compute the same numbers for the same
inputs; `make_fixture.py` writes golden vectors from this file and
`CorrectionGateTest` checks the Kotlin side against them. Change a feature
here and you must change it there, bump `CONTRACT_VERSION`, and retrain.

Everything is lowercase. A tap is `(char, dx, dy)` with offsets in key units
from the centre of the key that registered (+x right, +y down), or
`(char, None, None)` when no spatial frame was available.
"""
import math

CONTRACT_VERSION = 1

QWERTY = ('qwertyuiop', 'asdfghjkl', 'zxcvbnm')
STAGGER = (0.0, 0.5, 1.5)
KP = {}
for _r, (_row, _off) in enumerate(zip(QWERTY, STAGGER)):
    for _i, _ch in enumerate(_row):
        KP[_ch] = (_i + _off, float(_r))

# Two-letter words the engine accepts as targets (SymSpellManager.TWO_LETTER_WHITELIST
# is a superset; the gate keeps the bench's list so training and device agree).
TWO = frozenset('am an as at be by do go ha he hi if in is it me my no of oh ok on or ox so to up '
                'us we yo bb rq fr ac'.split())

DEFAULT_PARAMS = dict(sx=0.20, sy=0.19, far=7.0, ins=4.0, ins_dbl=2.5, dele=4.5, del_dbl=2.5,
                      tr=3.0, apos=1.0, alpha=1.0, novel=-16.0, beta=2.0)

MIN_BIGRAM = 2          # bigrams seen fewer times are dropped from the shipped table
PERSONAL_MIN = 3        # a non-dictionary word needs this many uses to count as vocabulary
RIVAL_RATIO = 0.2       # ... and at least this fraction of its commonest one-edit dictionary rival
DECODER_TOP = 3
N_APPS = 12

BASE_FEATURES = ('is_lit', 'is_cur', 'dec_rank', 'osa', 'len_t', 'len_c', 'apos', 'known_t',
                 'known_c', 't_in_D', 'lD_c', 'lD_t', 'lU_c', 'lU_t', 'ch_c', 'dch', 'dbg',
                 'bg_t', 'noprev')
FEATURES = BASE_FEATURES + tuple('app%d' % i for i in range(N_APPS))


def osa(a, b, cap=3):
    n, m = len(a), len(b)
    if abs(n - m) > cap:
        return cap + 1
    d = [[0] * (m + 1) for _ in range(n + 1)]
    for i in range(n + 1):
        d[i][0] = i
    for j in range(m + 1):
        d[0][j] = j
    for i in range(1, n + 1):
        for j in range(1, m + 1):
            c = 0 if a[i - 1] == b[j - 1] else 1
            v = min(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + c)
            if i > 1 and j > 1 and a[i - 1] == b[j - 2] and a[i - 2] == b[j - 1]:
                v = min(v, d[i - 2][j - 2] + 1)
            d[i][j] = v
    return d[n][m]


def ed1(w):
    letters = 'abcdefghijklmnopqrstuvwxyz'
    s = set()
    for i in range(len(w) + 1):
        for c in letters:
            s.add(w[:i] + c + w[i:])
        if i < len(w):
            s.add(w[:i] + w[i + 1:])
            for c in letters:
                s.add(w[:i] + c + w[i + 1:])
        if i + 1 < len(w):
            s.add(w[:i] + w[i + 1] + w[i] + w[i + 2:])
    s.discard(w)
    return s


def lg(x):
    return math.log(x + 1.0)


class Tables:
    """Everything the gate knows about Sam's language, as shipped in the asset.

    `dictionary`: word -> frequency (the APK's unified dictionary, lowercased, max over case).
    `unigrams`: personal word -> count, already filtered by `personal_unigrams`.
    `bigrams`: (prev, word) -> count, already pruned to MIN_BIGRAM.
    `bias`: char -> (bx, by) mean tap offset of clean taps.
    `apps`: package names, index = app feature slot.
    """

    def __init__(self, dictionary, unigrams, bigrams, bias, apps, params=None, personal=None):
        self.D = dictionary
        self.DTOT = float(sum(dictionary.values())) or 1.0
        self.UNI = unigrams
        self.BI = bigrams
        self.BIAS = bias
        self.APPS = list(apps)[:N_APPS]
        self.P = dict(DEFAULT_PARAMS)
        if params:
            self.P.update(params)
        self.PERSONAL = set(personal) if personal is not None else {w for w in unigrams if w not in dictionary}
        self.NPERS = float(sum(unigrams.values()))
        self.NTYPES = float(len(unigrams))
        self.PREVTOT = {}
        for (p, _w), n in bigrams.items():
            self.PREVTOT[p] = self.PREVTOT.get(p, 0) + n
        # Training only: per-example exclusion of the example's own day (see build_gate.py).
        self.excl_uni = None
        self.excl_bi = None
        self.excl_prevtot = None

    # -- counts, with the optional same-day exclusion used in training
    def uni(self, w):
        n = self.UNI.get(w, 0)
        if self.excl_uni is not None:
            n -= self.excl_uni.get(w, 0)
        return max(n, 0)

    def bi(self, p, w):
        n = self.BI.get((p, w), 0)
        if self.excl_bi is not None:
            n -= self.excl_bi.get((p, w), 0)
        return max(n, 0)

    def prevtot(self, p):
        n = self.PREVTOT.get(p, 0)
        if self.excl_prevtot is not None:
            n -= self.excl_prevtot.get(p, 0)
        return max(n, 0)

    def known(self, w):
        return w in self.D or (w in self.PERSONAL and self.uni(w) > 0)

    # -- language model: personal + dictionary unigram, personal bigram (Witten-Bell-ish backoff)
    def lm_bigram(self, w, prev):
        P = self.P
        u = self.uni(w)
        pu = (u + 1.0) / (self.NPERS + self.NTYPES)
        pd = self.D.get(w, 0) / self.DTOT
        puni = 0.5 * pu + 0.5 * pd if (u > 0 or w in self.D) else math.exp(P['novel'])
        if prev:
            pt = self.prevtot(prev)
            if pt:
                return math.log((self.bi(prev, w) + P['beta'] * puni) / (pt + P['beta']))
        return math.log(puni)

    # -- touch channel
    def tap_ll(self, tap, k):
        P = self.P
        c, dx, dy = tap
        if k not in KP or c not in KP:
            return 0.0 if k == c else -P['far']
        if dx is None:
            dx, dy = self.BIAS.get(c, (0.0, 0.0))
        x = KP[c][0] + dx
        y = KP[c][1] + dy
        bx, by = self.BIAS.get(k, (0.0, 0.0))
        ex = x - (KP[k][0] + bx)
        ey = y - (KP[k][1] + by)
        return max(-(ex * ex / (2 * P['sx'] ** 2) + ey * ey / (2 * P['sy'] ** 2)), -P['far'] - 2.0)

    def channel(self, taps, word):
        """Min-cost alignment of taps to the letters of word (~ -log P(taps | word))."""
        P = self.P
        n, m = len(taps), len(word)
        INF = 1e9
        hit = [self.tap_ll(t, t[0]) for t in taps]
        d = [[INF] * (m + 1) for _ in range(n + 1)]
        d[0][0] = 0.0
        for i in range(n + 1):
            for j in range(m + 1):
                v = d[i][j]
                if v >= INF:
                    continue
                if i < n and j < m:
                    c = hit[i] - self.tap_ll(taps[i], word[j]) if taps[i][0] != word[j] else 0.0
                    c = min(c, P['far'])
                    if d[i + 1][j + 1] > v + c:
                        d[i + 1][j + 1] = v + c
                if i < n:
                    ci = P['ins_dbl'] if (i > 0 and taps[i][0] == taps[i - 1][0]) else P['ins']
                    if d[i + 1][j] > v + ci:
                        d[i + 1][j] = v + ci
                if j < m:
                    if word[j] == "'":
                        cd = P['apos']
                    elif j > 0 and word[j] == word[j - 1]:
                        cd = P['del_dbl']
                    else:
                        cd = P['dele']
                    if d[i][j + 1] > v + cd:
                        d[i][j + 1] = v + cd
                if i + 1 < n and j + 1 < m and taps[i][0] == word[j + 1] and taps[i + 1][0] == word[j]:
                    if d[i + 2][j + 2] > v + P['tr']:
                        d[i + 2][j + 2] = v + P['tr']
        return d[n][m]

    # -- the decoder's own top picks among edit-distance candidates
    def decoder_top(self, typed, taps, prev, retrieved):
        """`retrieved`: iterable of (word, osa) within two edits of typed (dictionary + personal)."""
        P = self.P
        scored = []
        for w, _d in retrieved:
            if w == typed:
                continue
            if len(w) == 1 and w != 'i':
                continue
            if len(w) == 2 and w not in TWO and self.uni(w) < 20:
                continue
            scored.append((-self.channel(taps, w) + P['alpha'] * self.lm_bigram(w, prev), w))
        # Ties broken by word so Python and Kotlin agree on order.
        scored.sort(key=lambda sw: (-sw[0], sw[1]))
        return [w for _, w in scored[:DECODER_TOP]]

    def candidate_list(self, typed, dec, cur):
        cands = [typed] + [w for w in dec if w != typed]
        if cur not in cands:
            cands.append(cur)
        return cands

    def features(self, typed, taps, prev, app, cands, cur, dec):
        t = typed
        bg_t = self.lm_bigram(t, prev)
        ch_t = self.channel(taps, t)
        appv = [1.0 if app == a else 0.0 for a in self.APPS] + [0.0] * (N_APPS - len(self.APPS))
        rows = []
        for c in cands:
            cc = c.replace("'", '')
            bg_c = self.lm_bigram(c, prev)
            ch_c = self.channel(taps, cc) if cc else 9.0
            rows.append([
                1.0 if c == t else 0.0,
                1.0 if c == cur else 0.0,
                float(dec.index(c) + 1) if c in dec else 0.0,
                float(osa(t, cc)), float(len(t)), float(len(cc)), 1.0 if "'" in c else 0.0,
                1.0 if self.known(t) else 0.0, 1.0 if self.known(cc) else 0.0, 1.0 if t in self.D else 0.0,
                lg(self.D.get(cc, 0)), lg(self.D.get(t, 0)), lg(self.uni(cc)), lg(self.uni(t)),
                ch_c, ch_c - ch_t, bg_c - bg_t, bg_t,
                1.0 if prev is None else 0.0,
            ] + appv)
        return rows


def personal_unigrams(raw_counts, dictionary):
    """Keep dictionary words with their personal count, and non-dictionary words that pass the
    vocabulary test (PERSONAL_MIN uses, at least RIVAL_RATIO of the commonest one-edit dictionary
    neighbour). Everything else is treated as a typo and dropped. Returns (unigrams, personal)."""
    personal = set()
    for w, n in raw_counts.items():
        if w in dictionary or n < PERSONAL_MIN:
            continue
        rival = max((raw_counts.get(v, 0) for v in ed1(w) if v in dictionary), default=0)
        if n >= RIVAL_RATIO * rival:
            personal.add(w)
    uni = {w: n for w, n in raw_counts.items() if w in dictionary or w in personal}
    return uni, personal
