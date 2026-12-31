"""Train the correction gate from the keylog dataset and export the on-device asset.

    python build_gate.py --dataset ~/datasets/sam-keylog/derived/current \
        --dict unified_dictionary.tsv --bigrams final_mobile_bigrams.tsv --out OUTDIR

Reads `words.jsonl.gz` (personal unigram/bigram counts), `typing_slots.jsonl.gz`
(bench examples) and `events.jsonl.gz` (which corrections were undone). Uses the dataset's own day-level split: fits on `train` days,
picks the literal bias on `val`, reports on `test`. The exported tables are then
rebuilt from every day, because the phone should know everything Sam has typed.

Writes OUTDIR/gate/{gate.json,unigrams.tsv,bigrams.tsv} (copy to
private-assets/ime/personal/gate/) and OUTDIR/report.json. All of it is
personal data: never commit the output.

Examples (same definitions as the 2026-11 replay bench):
  KEEP_KNOWN  typed through, no backspace, known word      -> must stay literal
  KEEP_NOVEL  typed through, no backspace, unknown word    -> ambiguous
  AUTO_OK     auto-applied, not reverted                   -> intended = final
  AUTO_REV    auto-applied then reverted                   -> intended = typed
  SELF_FIX    whole word typed, backspaced, retyped        -> intended = retyped word

Undone corrections come from the REVERTED events, not from the slot's `reverted`
flag: keyboards before 2026-12-30 set that flag on fewer than a third of them.
"""
import argparse, collections, gzip, json, math, os, re, sys, time
import multiprocessing

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import gate_features as G

WORDRE = re.compile(r"^[A-Za-z']+$")
NORMRE = re.compile(r"^[a-z']+$")
KINDS = ('KEEP_KNOWN', 'KEEP_NOVEL', 'AUTO_OK', 'AUTO_REV', 'SELF_FIX')
# Typed forms the engine's shortcut table handles before ranking; the gate never sees them.
SHORTCUTS = {"im": "i'm", "ive": "i've", "id": "i'd", "ill": "i'll", "dont": "don't", "cant": "can't",
             "wont": "won't", "wint": "won't", "didnt": "didn't", "doesnt": "doesn't", "isnt": "isn't",
             "arent": "aren't", "wasnt": "wasn't", "werent": "weren't", "hasnt": "hasn't",
             "havent": "haven't", "hadnt": "hadn't", "couldnt": "couldn't", "wouldnt": "wouldn't",
             "shouldnt": "shouldn't", "youre": "you're", "theyre": "they're", "hes": "he's",
             "shes": "she's", "thats": "that's", "whats": "what's", "whos": "who's", "lets": "let's",
             "itd": "it'd", "hows": "how's", "km": "i'm", "moms": "mom's"}


def norm(w):
    if not w:
        return None
    w = w.strip().strip('.,!?;:"()[]{}').lower()
    return w if NORMRE.match(w) else None


def norm_final(s):
    return s.strip().strip('.,!?;:"()[]{}') if s is not None else None


def load_dict(path):
    d = {}
    for line in open(path, encoding='utf-8'):
        p = line.rstrip('\n').split('\t')
        if len(p) >= 2:
            try:
                w = p[0].lower()
                d[w] = max(d.get(w, 0), float(p[1]))
            except ValueError:
                pass
    return d


def read_counts(path):
    """Personal unigram/bigram counts per day from words.jsonl.gz (typing + voice, no paste)."""
    rows = []
    with gzip.open(path, 'rt') as f:
        for line in f:
            r = json.loads(line)
            if r.get('input') == 'PASTE':
                continue
            rows.append((r.get('sess') or '', r['ts'], r['day'], r['split'], norm(r.get('word'))))
    rows.sort(key=lambda r: (r[0], r[1]))
    uni = collections.defaultdict(collections.Counter)
    bi = collections.defaultdict(collections.Counter)
    split_of = {}
    prev_sess, prev_w = None, None
    for sess, _ts, day, split, w in rows:
        split_of[day] = split
        if w:
            uni[day][w] += 1
            if sess == prev_sess and prev_w:
                bi[day][(prev_w, w)] += 1
        prev_sess, prev_w = sess, w
    return uni, bi, split_of


def replay(keys):
    """Surviving letter taps and the attempts erased by backspace bursts.
    keys rows: [t, c, k, xn, yn, dx, dy, dur, src, ...]."""
    buf, attempts, prev_bk = [], [], False
    for k in keys:
        c, key = k[1], k[2]
        if key == 'BKSP':
            if not prev_bk and buf:
                attempts.append(list(buf))
            if buf:
                buf.pop()
            prev_bk = True
            continue
        if key == 'BKSP_WORD':
            if buf:
                attempts.append(list(buf))
            buf = []
            prev_bk = True
            continue
        prev_bk = False
        if c is not None and len(c) == 1 and (c.isalpha() or c == "'"):
            buf.append((c, k[5], k[6], k[8]))
    return buf, attempts


def taps_of(buf):
    return [(c.lower(), dx, dy) for c, dx, dy, _src in buf]


def load_undos(path):
    """{slot uid: (typed, rejected)} for every correction undone, joined REVERTED -> AUTO_APPLIED -> WORD_SLOT."""
    slot_uid, applied, reverted = {}, {}, []
    with gzip.open(path, 'rt') as f:
        for line in f:
            if '"WORD_SLOT"' not in line and '"AUTO_APPLIED"' not in line and '"REVERTED"' not in line:
                continue
            e = json.loads(line)
            stream = e['_stream']
            if e['type'] == 'WORD_SLOT':
                slot_uid[(stream, e['slot'])] = e['_uid']
            elif e['type'] == 'AUTO_APPLIED' and e.get('slot'):
                applied[(stream, e['id'])] = e['slot']
            elif e['type'] == 'REVERTED' and e.get('undoes') is not None:
                reverted.append(e)
    undos = {}
    for e in reverted:
        uid = slot_uid.get((e['_stream'], applied.get((e['_stream'], e['undoes']))))
        if uid:
            undos[uid] = (e['typed'], e['rejected'])
    return undos


def undone_example(typed, rejected, buf, attempts):
    """The AUTO_REV example for an undone correction, or None if it is not one the gate can use."""
    t = (typed or '').strip().lower()
    if not WORDRE.match(t) or t in SHORTCUTS or t == (rejected or '').strip().lower():
        return None
    # The backspace that undid the correction also pops the last letter off the replay, so the
    # taps that spell the word are usually in an erased attempt rather than in what is left.
    for b in [buf] + attempts:
        if ''.join(k[0] for k in b).lower() == t:
            return dict(kind='AUTO_REV', typed=t, want=t, taps=taps_of(b))
    return None


def read_examples(path, known, undos):
    out = []
    with gzip.open(path, 'rt') as f:
        for line in f:
            s = json.loads(line)
            fin = norm_final(s.get('final'))
            if not fin:
                continue
            buf, attempts = replay(s['keys'])
            prev = (s.get('prev') or [None])[-1]
            prev = (prev.lower().strip('.,!?;:"') or None) if prev else None
            sig = s.get('signals') or {}
            base = dict(prev=prev, day=s['day'], split=s['split'], app=s.get('app'), ts=s['ts'])
            typed = ''.join(t[0] for t in buf)
            route = s.get('route')
            undo = undos.get(s['uid'])
            if undo is None and s.get('reverted'):
                undo = (s.get('revertedTo'), s.get('revertedFrom'))
            if undo is not None:
                # Whatever was committed afterwards, this correction was wrong: never AUTO_OK or SELF_FIX.
                e = undone_example(*undo, buf, attempts)
                if e:
                    out.append(dict(base, **e))
                continue
            if route == 'TYPED_THROUGH' and not sig.get('totalBksp') and WORDRE.match(fin):
                if typed.lower() != fin.lower() or len(typed) < 2 or fin.lower() in SHORTCUTS:
                    pass
                else:
                    k = 'KEEP_KNOWN' if known(fin.lower(), s['day']) else 'KEEP_NOVEL'
                    out.append(dict(base, kind=k, typed=fin.lower(), want=fin.lower(), taps=taps_of(buf)))
            elif s.get('autoFrom') and route == 'AUTO_APPLIED':
                a = s['autoFrom'].strip()
                if typed.lower() == a.lower() and WORDRE.match(a) and a.lower() not in SHORTCUTS:
                    if a.lower() != fin.lower() and WORDRE.match(fin):
                        out.append(dict(base, kind='AUTO_OK', typed=a.lower(), want=fin.lower(), taps=taps_of(buf)))
            if attempts and WORDRE.match(fin) and route in ('TYPED_THROUGH', 'AUTO_APPLIED', 'BAR_PICK'):
                at = attempts[0]
                al, fl = ''.join(t[0] for t in at).lower(), fin.lower()
                if (len(al) >= 2 and len(al) >= len(fl) - 1 and al != fl and G.osa(al, fl) <= 2
                        and known(fl, s['day']) and al not in SHORTCUTS):
                    out.append(dict(base, kind='SELF_FIX', typed=al, want=fl, taps=taps_of(at)))
    return out


# ---------------------------------------------------------------- shipped-engine port (training only)
# On the phone `is_cur` is the real engine's pick. Offline we only have this port of
# CandidateScorer + CommitPolicy (touch-aware, as shipped since PR #82). It is the
# known weak point of the training set and the reason the gate runs watch-only first.

def _kd(a, b):
    if a == b:
        return 0.0
    if a not in G.KP or b not in G.KP:
        return 2.0
    return min(2.0, math.hypot(G.KP[a][0] - G.KP[b][0], G.KP[a][1] - G.KP[b][1]))


def _spatial(t, c):
    cost, L, i = 0.0, min(len(t), len(c)), 0
    while i < L:
        if t[i] == c[i]:
            i += 1; continue
        if i + 1 < L and t[i] == c[i + 1] and t[i + 1] == c[i]:
            cost += .3; i += 2; continue
        cost += _kd(t[i], c[i]); i += 1
    return cost + abs(len(t) - len(c)) * .5


def _tap_dist(T, tap, k):
    c, dx, dy = tap
    if k not in G.KP or c not in G.KP:
        return 2.0
    if dx is None:
        dx, dy = T.BIAS.get(c, (0, 0))
    x = G.KP[c][0] + dx; y = G.KP[c][1] + dy
    bx, by = T.BIAS.get(k, (0, 0))
    return math.hypot(x - G.KP[k][0] - bx, y - G.KP[k][1] - by)


def _spatial_touch(T, t, c, taps):
    cost, L, i = 0.0, min(len(t), len(c)), 0
    while i < L:
        if t[i] == c[i]:
            i += 1; continue
        if i + 1 < L and t[i] == c[i + 1] and t[i + 1] == c[i]:
            cost += .3; i += 2; continue
        if taps and i < len(taps) and taps[i][0] == t[i] and taps[i][1] is not None:
            d = _tap_dist(T, taps[i], c[i]) - _tap_dist(T, taps[i], t[i])
            cost += min(2.0, max(0.1, d))
        else:
            cost += _kd(t[i], c[i])
        i += 1
    return cost + abs(len(t) - len(c)) * .5


def engine_pick(T, t, prev, taps, retrieved):
    if t in SHORTCUTS:
        return SHORTCUTS[t]
    if t in T.D or len(t) < 2:
        return t
    edits = {w: d for w, d in retrieved if w in T.D and (len(w) != 2 or w in G.TWO)}
    cands = dict(edits)
    for w in [w for w in PREFIX.get(t[:3], []) if w.startswith(t)][:10]:
        cands.setdefault(w, 0.0)
    if not cands:
        return t

    def score(c):
        d = cands[c]
        s = d + _spatial_touch(T, t, c, taps)
        row = BIGRAM.get(prev) if prev else None
        if row and c in row:
            s -= 5.0 * math.log(row[c] + 1) / math.log(max(1, BMAX[prev]) + 1)
        elif prev:
            s += .2
        if d == 0 and _spatial(t, c) == 0:
            s -= 100
        s -= math.log(T.D.get(c, 0) + 1) * .1
        return s
    best = min(cands, key=score)
    return best if best in edits else t


# ---------------------------------------------------------------- retrieval + featurization

def deletes(w, depth=2):
    out = {w}; frontier = {w}
    for _ in range(depth):
        nf = set()
        for x in frontier:
            for i in range(len(x)):
                nf.add(x[:i] + x[i + 1:])
        out |= nf; frontier = nf
    return out


def retrieve(t):
    seen = set()
    for dl in deletes(t):
        seen.update(IDX.get(dl, ()))
    res = []
    for w in seen:
        d = G.osa(t, w)
        if d <= 2:
            res.append((w, d))
    return res


def featurize(e):
    T = TABLES
    day = e['day']
    T.excl_uni = DAY_UNI.get(day)
    T.excl_bi = DAY_BI.get(day)
    T.excl_prevtot = DAY_PREVTOT.get(day)
    t, taps, prev = e['typed'], e['taps'], e['prev']
    r = retrieve(t)
    dec = T.decoder_top(t, taps, prev, r)
    cur = engine_pick(T, t, prev, taps, r)
    cands = T.candidate_list(t, dec, cur)
    X = T.features(t, taps, prev, e['app'], cands, cur, dec)
    T.excl_uni = T.excl_bi = T.excl_prevtot = None
    return X, cands, cur


def is_ok(e, out):
    return out == e['want'] or (out.replace("'", '') == e['want'].replace("'", '')
                                and e['kind'] not in ('KEEP_KNOWN', 'KEEP_NOVEL', 'AUTO_REV'))


def score_picks(rows):
    """rows: (example, output). Returns per-kind ok%/changed% and n."""
    tot, ok, chg = collections.Counter(), collections.Counter(), collections.Counter()
    for e, out in rows:
        tot[e['kind']] += 1
        ok[e['kind']] += is_ok(e, out)
        chg[e['kind']] += out != e['typed']
    return {k: dict(n=tot[k], ok=round(100 * ok[k] / tot[k], 2), changed=round(100 * chg[k] / tot[k], 2))
            for k in KINDS if tot[k]}


def fmt(name, s):
    return '%-14s ' % name + ' | '.join('%s n=%d ok %5.1f chg %4.1f' % (k[:9], v['n'], v['ok'], v['changed'])
                                         for k, v in s.items())


# ---------------------------------------------------------------- export

def export_trees(booster):
    """Flatten XGBoost trees: per tree, nodes [feature, threshold, yes, no, missing, leaf]. A node
    with feature -1 is a leaf. Branch rule (XGBoost): go `yes` when x < threshold (float32)."""
    trees = []
    for dump in booster.get_dump(dump_format='json'):
        root = json.loads(dump)
        nodes = {}

        def walk(n):
            if 'leaf' in n:
                nodes[n['nodeid']] = [-1, 0.0, -1, -1, -1, float(n['leaf'])]
                return
            nodes[n['nodeid']] = [int(n['split'][1:]), float(n['split_condition']), n['yes'], n['no'],
                                  n['missing'], 0.0]
            for ch in n['children']:
                walk(ch)
        walk(root)
        trees.append([nodes[i] for i in range(len(nodes))])
    return trees


def tree_sum(trees, x):
    """Evaluate exported trees the way the phone does (float32 compare)."""
    import numpy as np
    s = 0.0
    for nodes in trees:
        n = 0
        while nodes[n][0] >= 0:
            f, thr, yes, no, miss, _ = nodes[n]
            v = x[f]
            n = miss if v != v else (yes if np.float32(v) < np.float32(thr) else no)
        s += nodes[n][5]
    return s


def base_margin(booster, trees, X):
    """XGBoost's base score as a margin, recovered from the booster itself, and a check that the
    exported trees reproduce its margins (the export is what ships)."""
    import numpy as np
    import xgboost as xgb
    X = X[:2000]
    want = booster.predict(xgb.DMatrix(X), output_margin=True)
    got = np.array([tree_sum(trees, x) for x in X])
    base = float(np.median(want - got))
    err = float(np.max(np.abs(want - got - base)))
    assert err < 1e-3, 'exported trees disagree with XGBoost by %g' % err
    return base, err


def build_tables(dic, day_uni, day_bi, days, bias, apps):
    raw_u = collections.Counter(); raw_b = collections.Counter()
    for d in days:
        raw_u.update(day_uni.get(d, {}))
        raw_b.update(day_bi.get(d, {}))
    uni, personal = G.personal_unigrams(raw_u, dic)
    bi = {k: n for k, n in raw_b.items() if n >= G.MIN_BIGRAM}
    return G.Tables(dic, uni, bi, bias, apps, personal=personal)


def fit_bias(examples):
    acc = collections.defaultdict(list)
    for e in examples:
        if e['kind'] != 'KEEP_KNOWN':
            continue
        for c, dx, dy in e['taps']:
            if dx is not None:
                acc[c].append((dx, dy))
    return {c: (round(sum(x for x, _ in v) / len(v), 4), round(sum(y for _, y in v) / len(v), 4))
            for c, v in acc.items() if len(v) >= 30}


def main():
    global TABLES, IDX, PREFIX, BIGRAM, BMAX, DAY_UNI, DAY_BI, DAY_PREVTOT
    ap = argparse.ArgumentParser()
    ap.add_argument('--dataset', required=True)
    ap.add_argument('--dict', required=True)
    ap.add_argument('--bigrams', required=True, help='final_mobile_bigrams.tsv (engine port only)')
    ap.add_argument('--out', required=True)
    ap.add_argument('--depth', type=int, default=4)
    ap.add_argument('--trees', type=int, default=300)
    ap.add_argument('--eta', type=float, default=0.05)
    ap.add_argument('--jobs', type=int, default=os.cpu_count())
    a = ap.parse_args()
    import numpy as np
    import xgboost as xgb
    t0 = time.time()

    dic = load_dict(a.dict)
    BIGRAM = {}
    for line in open(a.bigrams, encoding='utf-8'):
        p = line.rstrip('\n').split('\t')
        if len(p) >= 2 and ' ' in p[0]:
            x, y = p[0].lower().split(' ', 1)
            try:
                BIGRAM.setdefault(x, {})[y] = int(float(p[1]))
            except ValueError:
                pass
    BMAX = {x: max(r.values()) for x, r in BIGRAM.items()}
    PREFIX = collections.defaultdict(list)
    for w, f in sorted(dic.items(), key=lambda wf: -wf[1]):
        PREFIX[w[:3]].append(w)

    day_uni, day_bi, split_of = read_counts(os.path.join(a.dataset, 'words.jsonl.gz'))
    fit_days = sorted(d for d, s in split_of.items() if s != 'test')
    print('days', collections.Counter(split_of.values()), 'dict', len(dic), file=sys.stderr)

    # Provisional tables (no bias, no apps) just to classify KEEP_KNOWN vs KEEP_NOVEL.
    T0 = build_tables(dic, day_uni, day_bi, fit_days, {}, [])

    def known(w, day):
        T0.excl_uni = day_uni.get(day) if split_of.get(day) != 'test' else None
        try:
            return T0.known(w)
        finally:
            T0.excl_uni = None
    undos = load_undos(os.path.join(a.dataset, 'events.jsonl.gz'))
    ex = read_examples(os.path.join(a.dataset, 'typing_slots.jsonl.gz'), known, undos)
    print('examples', collections.Counter((e['split'], e['kind']) for e in ex), file=sys.stderr)

    train = [e for e in ex if e['split'] == 'train']
    bias = fit_bias(train)
    apps = [x for x, _ in collections.Counter(e['app'] for e in train).most_common(G.N_APPS)]
    TABLES = build_tables(dic, day_uni, day_bi, fit_days, bias, apps)
    DAY_UNI = {d: day_uni[d] for d in fit_days if d in day_uni}
    DAY_BI = {d: day_bi[d] for d in fit_days if d in day_bi}
    DAY_PREVTOT = {}
    for d, c in DAY_BI.items():
        pt = collections.Counter()
        for (p, _w), n in c.items():
            if TABLES.BI.get((p, _w)):
                pt[p] += n
        DAY_PREVTOT[d] = pt
    # Same-day exclusion must not remove bigrams the table pruned away; restrict to kept pairs.
    DAY_BI = {d: {k: n for k, n in c.items() if k in TABLES.BI} for d, c in DAY_BI.items()}
    IDX = collections.defaultdict(list)
    for w in set(dic) | TABLES.PERSONAL:
        if len(w) <= 24:
            for dl in deletes(w):
                IDX[dl].append(w)
    print('index built %.0fs' % (time.time() - t0), file=sys.stderr)

    # fork, not forkserver: workers inherit the tables and index built above.
    with multiprocessing.get_context("fork").Pool(a.jobs) as pool:
        feats = pool.map(featurize, ex, chunksize=200)
    print('featurized %.0fs' % (time.time() - t0), file=sys.stderr)

    def block(split):
        X, y, grp, meta = [], [], [], []
        for e, (rows, cands, cur) in zip(ex, feats):
            if e['split'] != split:
                continue
            X += rows; y += [1.0 if is_ok(e, c) else 0.0 for c in cands]
            grp.append(len(cands)); meta.append((e, cands, cur))
        return np.array(X, dtype=np.float32), np.array(y, dtype=np.float32), grp, meta

    parts = {s: block(s) for s in ('train', 'val', 'test')}

    def picks(margins, meta, grp, litbias):
        out, i = [], 0
        for (e, cands, _cur), n in zip(meta, grp):
            s = margins[i:i + n].copy(); s[0] += litbias
            out.append((e, cands[int(np.argmax(s))])); i += n
        return out

    Xtr, ytr, gtr, mtr = parts['train']
    model = xgb.XGBClassifier(n_estimators=a.trees, max_depth=a.depth, learning_rate=a.eta, subsample=0.8,
                              colsample_bytree=0.8, min_child_weight=3, eval_metric='logloss',
                              random_state=0, n_jobs=a.jobs)
    model.fit(Xtr, ytr)
    booster = model.get_booster()

    report = dict(contract=G.CONTRACT_VERSION, built=time.strftime('%Y-%m-%dT%H:%M:%SZ', time.gmtime()),
                  dataset=json.load(open(os.path.join(a.dataset, 'DATASET.json'))).get('build_id'),
                  depth=a.depth, trees=a.trees, eta=a.eta, splits={})
    margins = {s: booster.predict(xgb.DMatrix(parts[s][0]), output_margin=True) for s in parts if len(parts[s][1])}
    # Literal bias: the smallest value whose val KEEP_KNOWN change rate is no worse than the engine's.
    _, _, gva, mva = parts['val']
    eng_val = score_picks([(m[0], m[2]) for m in mva])
    chosen = 0.0
    for lb in (0.0, 0.25, 0.5, 0.75, 1.0, 1.5, 2.0, 3.0):
        s = score_picks(picks(margins['val'], mva, gva, lb))
        print(fmt('val lb=%.2f' % lb, s), file=sys.stderr)
        if s.get('KEEP_KNOWN', {}).get('changed', 0) <= eng_val.get('KEEP_KNOWN', {}).get('changed', 0):
            chosen = lb
            break
    else:
        chosen = 3.0
    for split in ('train', 'val', 'test'):
        X, y, g, m = parts[split]
        if not len(y):
            continue
        eng = score_picks([(mm[0], mm[2]) for mm in m])
        gate = score_picks(picks(margins[split], m, g, chosen))
        report['splits'][split] = dict(engine=eng, gate=gate)
        print(fmt(split + ' engine', eng)); print(fmt(split + ' gate', gate))
    report['literal_bias'] = chosen
    gain = booster.get_score(importance_type='gain')
    report['gain'] = sorted(((round(v, 2), G.FEATURES[int(k[1:])]) for k, v in gain.items()), reverse=True)

    # Shipped tables: every day, every example's taps for the bias.
    all_days = sorted(split_of)
    ship = build_tables(dic, day_uni, day_bi, all_days, fit_bias(ex), apps)
    outdir = os.path.join(a.out, 'gate')
    os.makedirs(outdir, exist_ok=True)
    trees = export_trees(booster)
    bm, bm_err = base_margin(booster, trees, Xtr)
    report['export_max_err'] = bm_err
    gate = dict(contract=G.CONTRACT_VERSION, features=list(G.FEATURES), params=ship.P,
                apps=ship.APPS, bias={c: list(v) for c, v in sorted(ship.BIAS.items())},
                two=sorted(G.TWO), decoder_top=G.DECODER_TOP, literal_bias=chosen,
                base_margin=bm, trees=trees,
                built=report['built'], dataset=report['dataset'])
    json.dump(gate, open(os.path.join(outdir, 'gate.json'), 'w'), separators=(',', ':'))
    with open(os.path.join(outdir, 'unigrams.tsv'), 'w') as f:
        for w, n in sorted(ship.UNI.items()):
            f.write('%s\t%d\t%d\n' % (w, n, 1 if w in ship.PERSONAL else 0))
    with open(os.path.join(outdir, 'bigrams.tsv'), 'w') as f:
        for (p, w), n in sorted(ship.BI.items()):
            f.write('%s\t%s\t%d\n' % (p, w, n))
    report['shipped'] = dict(unigrams=len(ship.UNI), personal=len(ship.PERSONAL), bigrams=len(ship.BI),
                             bias_keys=len(ship.BIAS))
    json.dump(report, open(os.path.join(a.out, 'report.json'), 'w'), indent=1)
    print('done %.0fs' % (time.time() - t0), json.dumps(report['shipped']))


if __name__ == '__main__':
    main()
