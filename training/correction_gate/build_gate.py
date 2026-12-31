"""Train the correction gate from the keylog dataset and export the on-device asset.

    python build_gate.py --dataset ~/datasets/sam-keylog/derived/current --out OUTDIR

`tools/personal_model/nightly.py` runs this every night. Two passes:

  score  fit on every day before the test window (the last --test-days days with
         typing), compare with the shipped engine on the window, write report.json
  ship   fit again on every day and write OUTDIR/gate/{gate.json,unigrams.tsv,bigrams.tsv}
         (goes to private-assets/ime/personal/gate/)

The examples and the copy of the shipped engine come from tools/personal_model
(learn.History, engine.Engine). `is_cur` is that copy's pick; it agrees with the pick
the phone logged on more than 99% of words.

Examples (learn.History):
  KEEP_KNOWN  typed through, no backspace, known word         -> must stay as typed
  KEEP_NOVEL  typed through, no backspace, unknown word       -> weak: may be a slip that got away
  STUCK       auto-corrected and left alone                   -> weak: Sam may not have noticed
  KEPT        auto-corrected, undone, then typed on           -> the typed word was right
  REWORK      auto-corrected, undone, then rewritten          -> the rewrite was right
  SELF_FIX    whole word typed, backspaced, retyped           -> the retyped word was right

All output is personal data: never commit it.
"""
import argparse, collections, json, math, os, sys, time
import multiprocessing
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[1]
sys.path[:0] = [str(HERE), str(REPO / 'tools/personal_model')]
import gate_features as G

KINDS = ('KEEP_KNOWN', 'KEEP_NOVEL', 'STUCK', 'KEPT', 'REWORK', 'SELF_FIX')
FIXES = ('STUCK', 'REWORK', 'SELF_FIX')


# ---------------------------------------------------------------- personal counts

def day_counts(history):
    """Personal unigram and bigram counts per day (typing and voice, no paste)."""
    uni = collections.defaultdict(collections.Counter)
    bi = collections.defaultdict(collections.Counter)
    prev = {}
    for day, sess, w, _src in history.words:
        if w:
            uni[day][w] += 1
            if prev.get(sess):
                bi[day][(prev[sess], w)] += 1
        prev[sess] = w
    return uni, bi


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
        seen.update(CTX['idx'].get(dl, ()))
    return [(w, d) for w in seen for d in (G.osa(t, w),) if d <= 2]


def featurize(e):
    """(feature rows, candidates, the engine's pick), or None when the phone would not ask the gate."""
    T, t = CTX['tables'], e['typed']
    if t in CTX['engine'].b.shortcuts or not e['taps'] or len(e['taps']) != len(t):
        return None
    cur = CTX['engine'].commit(t, e['prev'], e['taps'])
    if ' ' in cur:
        return None
    day = e['day']
    T.excl_uni, T.excl_bi, T.excl_prevtot = (CTX[k].get(day) for k in ('uni', 'bi', 'prevtot'))
    dec = T.decoder_top(t, e['taps'], e['prev'], retrieve(t))
    cands = T.candidate_list(t, dec, cur)
    X = T.features(t, e['taps'], e['prev'], e['app'], cands, cur, dec)
    T.excl_uni = T.excl_bi = T.excl_prevtot = None
    return X, cands, cur


def is_ok(e, out):
    return out == e['want'] or (e['kind'] in FIXES and out.replace("'", '') == e['want'].replace("'", ''))


def score_picks(rows):
    """rows: (example, output). Per kind: how many, how many right, how many changed."""
    out = {}
    for k in KINDS:
        sub = [(e, o) for e, o in rows if e['kind'] == k]
        if sub:
            out[k] = dict(n=len(sub), ok=sum(is_ok(e, o) for e, o in sub),
                          changed=sum(o != e['typed'] for e, o in sub))
    return out


def fmt(name, s):
    return '%-14s ' % name + ' | '.join('%s %d/%d' % (k, v['ok'], v['n']) for k, v in s.items())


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
        if e['kind'].startswith('KEEP'):
            for c, dx, dy in e['taps']:
                if dx is not None:
                    acc[c].append((dx, dy))
    return {c: (round(sum(x for x, _ in v) / len(v), 4), round(sum(y for _, y in v) / len(v), 4))
            for c, v in acc.items() if len(v) >= 30}


def fit(history, engine, fit_days, a):
    """Tables and trees from `fit_days`. Returns (tables, booster, featurize-many function, X)."""
    import numpy as np
    import xgboost as xgb
    fit_days = set(fit_days)
    day_uni, day_bi = day_counts(history)
    train = [e for e in history.examples if e['day'] in fit_days]
    apps = [x for x, _ in collections.Counter(e['app'] for e in train).most_common(G.N_APPS)]
    T = build_tables(engine.b.freq, day_uni, day_bi, fit_days, fit_bias(train), apps)
    idx = collections.defaultdict(list)
    for w in set(engine.b.freq) | T.PERSONAL:
        if len(w) <= 24:
            for dl in deletes(w):
                idx[dl].append(w)
    # An example's own day never counts as evidence for it; pairs the table pruned stay pruned.
    bi = {d: {k: n for k, n in day_bi[d].items() if k in T.BI} for d in fit_days if d in day_bi}
    prevtot = {}
    for d, c in bi.items():
        prevtot[d] = collections.Counter()
        for (p, _w), n in c.items():
            prevtot[d][p] += n
    CTX.update(tables=T, engine=engine, idx=idx, uni={d: day_uni[d] for d in fit_days if d in day_uni},
               bi=bi, prevtot=prevtot)
    engine.b.within_two('warm')  # build the shared index before forking

    def many(examples):
        with multiprocessing.get_context('fork').Pool(a.jobs) as pool:
            feats = pool.map(featurize, examples, chunksize=200)
        return [(dict(e, kind=('KEEP_KNOWN' if T.known(e['typed']) else 'KEEP_NOVEL') if e['kind'] == 'KEEP' else e['kind']), *f)
                for e, f in zip(examples, feats) if f]

    data = many(train)
    X = np.array([r for _e, rows, _c, _k in data for r in rows], dtype=np.float32)
    y = np.array([float(is_ok(e, c)) for e, _r, cands, _k in data for c in cands], dtype=np.float32)
    model = xgb.XGBClassifier(n_estimators=a.trees, max_depth=a.depth, learning_rate=a.eta, subsample=0.8,
                              colsample_bytree=0.8, min_child_weight=3, eval_metric='logloss',
                              random_state=0, n_jobs=a.jobs)
    # Sam's own answers count double; a typed-through unknown word may just be a slip that got away.
    weight = {'KEPT': 2.0, 'REWORK': 2.0, 'SELF_FIX': 2.0, 'KEEP_NOVEL': 0.3}
    model.fit(X, y, sample_weight=np.array([weight.get(e['kind'], 1.0) for e, _r, cands, _k in data for _c in cands]))
    return T, model.get_booster(), many, X


def decide(booster, data, literal_bias=0.0):
    """The gate's pick for each featurized example."""
    import numpy as np
    import xgboost as xgb
    if not data:
        return []
    m = booster.predict(xgb.DMatrix(np.array([r for _e, rows, _c, _k in data for r in rows], dtype=np.float32)),
                        output_margin=True)
    out, i = [], 0
    for _e, _rows, cands, _cur in data:
        s = m[i:i + len(cands)].copy(); s[0] += literal_bias
        out.append(cands[int(np.argmax(s))]); i += len(cands)
    return out


def export(T, booster, X, report, outdir):
    trees = export_trees(booster)
    bm, report['export_max_err'] = base_margin(booster, trees, X)
    os.makedirs(outdir, exist_ok=True)
    gate = dict(contract=G.CONTRACT_VERSION, features=list(G.FEATURES), params=T.P,
                apps=T.APPS, bias={c: list(v) for c, v in sorted(T.BIAS.items())},
                two=sorted(G.TWO), decoder_top=G.DECODER_TOP, literal_bias=0.0,
                base_margin=bm, trees=trees, built=report['built'], dataset=report['dataset'])
    json.dump(gate, open(os.path.join(outdir, 'gate.json'), 'w'), separators=(',', ':'))
    with open(os.path.join(outdir, 'unigrams.tsv'), 'w') as f:
        for w, n in sorted(T.UNI.items()):
            f.write('%s\t%d\t%d\n' % (w, n, 1 if w in T.PERSONAL else 0))
    with open(os.path.join(outdir, 'bigrams.tsv'), 'w') as f:
        for (p, w), n in sorted(T.BI.items()):
            f.write('%s\t%s\t%d\n' % (p, w, n))
    report['shipped'] = dict(unigrams=len(T.UNI), personal=len(T.PERSONAL), bigrams=len(T.BI), bias_keys=len(T.BIAS))


def split_days(history, test_days):
    days = sorted({e['day'] for e in history.examples})
    return days[:-test_days], days[-test_days:]


def run(history, base, lexicon_for, out, a):
    """Score on the last days, then refit on all of them and export. `lexicon_for(days)` is the
    personal lexicon the engine would have had. Returns the report."""
    import engine as E
    before, window = split_days(history, a.test_days)
    old = sorted(d for d in history.days if d < window[0])
    report = dict(contract=G.CONTRACT_VERSION, built=time.strftime('%Y-%m-%dT%H:%M:%SZ', time.gmtime()),
                  dataset=a.build_id, depth=a.depth, trees=a.trees, eta=a.eta, window=[window[0], window[-1]])
    shipped = E.Engine(base, lexicon=lexicon_for(set(old)))
    _T, booster, many, _X = fit(history, shipped, old, a)
    test = many([e for e in history.examples if e['day'] in set(window)])
    picks = decide(booster, test)
    report['engine'] = score_picks([(e, cur) for e, _r, _c, cur in test])
    report['gate'] = score_picks([(e, p) for (e, *_), p in zip(test, picks)])
    print(fmt('engine', report['engine'])); print(fmt('gate', report['gate']))
    report['disagree'] = [dict(kind=e['kind'], prev=e['prev'], typed=e['typed'], want=e['want'], engine=cur, gate=p)
                          for (e, _r, _c, cur), p in zip(test, picks) if p != cur]
    days = history.days
    T, booster, _many, X = fit(history, E.Engine(base, lexicon=lexicon_for(set(days))), days, a)
    export(T, booster, X, report, os.path.join(out, 'gate'))
    json.dump(report, open(os.path.join(out, 'report.json'), 'w'), indent=1)
    return report


CTX = {}


def options(ap):
    ap.add_argument('--test-days', type=int, default=21)
    ap.add_argument('--depth', type=int, default=4)
    ap.add_argument('--trees', type=int, default=300)
    ap.add_argument('--eta', type=float, default=0.05)
    ap.add_argument('--jobs', type=int, default=os.cpu_count())


def main():
    import engine as E
    import learn as L
    ap = argparse.ArgumentParser()
    ap.add_argument('--dataset', type=Path, required=True)
    ap.add_argument('--out', required=True)
    options(ap)
    a = ap.parse_args()
    a.build_id = json.loads((a.dataset / 'DATASET.json').read_text()).get('build_id')
    h = L.History(a.dataset)
    base = E.Base(REPO)
    run(h, base, lambda days: L.lexicon(h, days, base.has), a.out, a)


if __name__ == '__main__':
    main()
