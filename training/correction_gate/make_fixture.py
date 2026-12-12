"""Write the Kotlin parity fixture for the correction gate.

    python make_fixture.py OUTDIR    (needs numpy + xgboost)

Everything here is synthetic: a toy dictionary, made-up personal counts, and a small model
trained on random labels. It exists only so CorrectionGateTest can check that the Kotlin
features, decoder, tree walk and pick match gate_features.py number for number. Commit the
output to app/src/test/resources/correction_gate/.
"""
import json, os, random, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import gate_features as G
import build_gate as B

DICT = {'the': 10000000, 'that': 4000000, 'than': 900000, 'then': 1200000, 'they': 2500000,
        'this': 3500000, 'thus': 80000, 'with': 3000000, 'what': 2200000, 'want': 900000,
        'wan': 4000, 'now': 1800000, 'up': 2000000, 'is': 5000000, 'os': 30000, 'of': 6000000,
        'if': 2500000, 'it': 5500000, 'in': 6000000, 'i': 9000000, 'a': 9500000, 'small': 300000,
        'smell': 40000, 'card': 200000, 'cart': 60000, 'pick': 150000, 'pink': 90000,
        "don't": 1500000, 'dont': 2000, 'going': 1000000, 'doing': 700000, 'good': 1600000,
        'food': 500000, 'mood': 120000, 'work': 1300000, 'word': 600000, 'worm': 20000}
UNI = {'the': 900, 'that': 400, 'then': 50, 'they': 120, 'this': 300, 'with': 200, 'what': 210,
       'want': 90, 'now': 150, 'up': 140, 'is': 500, 'of': 300, 'if': 80, 'it': 450, 'in': 300,
       'i': 800, 'a': 700, 'small': 9, 'card': 12, 'pick': 20, 'going': 70, 'good': 60,
       'work': 50, 'word': 5, 'herdr': 25, 'tmux': 40, 'chezmoi': 8}
BI = {('i', 'want'): 30, ('want', 'to'): 25, ('is', 'that'): 6, ('of', 'the'): 40, ('in', 'the'): 35,
      ('it', 'is'): 20, ('good', 'work'): 3, ('going', 'to'): 18, ('the', 'card'): 2, ('what', 'is'): 9}
BIAS = {'a': (0.05, 0.08), 'e': (-0.02, 0.11), 'o': (0.03, 0.06), 't': (0.0, 0.1), 'h': (-0.04, 0.05)}
APPS = ['com.Slack', 'com.termux', 'com.google.android.apps.messaging']


def taps_for(word, rng, noise=0.18):
    out = []
    for ch in word:
        if rng.random() < 0.15:
            out.append((ch, None, None))
        else:
            out.append((ch, round(rng.gauss(0, noise), 4), round(rng.gauss(0, noise), 4)))
    return out


CASES = [  # typed, prev, app, engine pick
    ('teh', None, 'com.Slack', 'the'), ('thst', 'is', 'com.Slack', 'that'), ('wan', 'i', None, 'wan'),
    ('npw', None, 'com.termux', 'now'), ('os', 'it', 'com.Slack', 'os'), ('smell', 'a', None, 'smell'),
    ('cart', 'the', 'com.google.android.apps.messaging', 'cart'), ('dont', 'i', 'com.Slack', "don't"),
    ('herdr', None, 'com.termux', 'herdr'), ('goimg', None, None, 'going'), ('wprk', 'good', None, 'work'),
    ('fpod', None, 'com.Slack', 'food'), ('tmux', None, 'com.termux', 'tmux'), ('pinj', None, None, 'pink'),
    ('thrn', 'it', None, 'then'), ('ib', None, None, 'in'),
]


def retrieve(T, t):
    return [(w, G.osa(t, w)) for w in sorted(set(T.D) | T.PERSONAL) if G.osa(t, w) <= 2]


def main(out):
    import numpy as np
    import xgboost as xgb
    rng = random.Random(7)
    uni, personal = G.personal_unigrams(UNI, DICT)
    T = G.Tables(DICT, uni, BI, BIAS, APPS, personal=personal)
    cases = []
    X = []
    for typed, prev, app, eng in CASES:
        taps = taps_for(typed, rng)
        r = retrieve(T, typed)
        dec = T.decoder_top(typed, taps, prev, r)
        cands = T.candidate_list(typed, dec, eng)
        rows = T.features(typed, taps, prev, app, cands, eng, dec)
        X += rows
        cases.append(dict(typed=typed, prev=prev, app=app, engine=eng, taps=[list(t) for t in taps],
                          dec=dec, cands=cands, rows=rows,
                          channel={w: T.channel(taps, w.replace("'", '')) for w in cands},
                          lm={w: T.lm_bigram(w, prev) for w in cands}))
    Xa = np.array(X, dtype=np.float32)
    y = np.array([rng.random() < 0.4 for _ in X], dtype=np.float32)
    m = xgb.XGBClassifier(n_estimators=25, max_depth=3, learning_rate=0.3, random_state=0, eval_metric='logloss')
    m.fit(Xa, y)
    booster = m.get_booster()
    trees = B.export_trees(booster)
    bm, _err = B.base_margin(booster, trees, Xa)
    margins = booster.predict(xgb.DMatrix(Xa), output_margin=True)
    i = 0
    for c in cases:
        n = len(c['cands'])
        c['margins'] = [float(v) for v in margins[i:i + n]]
        s = list(c['margins']); s[0] += 0.5
        c['pick'] = c['cands'][int(np.argmax(s))]
        i += n
    os.makedirs(out, exist_ok=True)
    gate = dict(contract=G.CONTRACT_VERSION, features=list(G.FEATURES), params=T.P, apps=APPS,
                bias={k: list(v) for k, v in sorted(BIAS.items())}, two=sorted(G.TWO),
                decoder_top=G.DECODER_TOP, literal_bias=0.5, base_margin=bm, trees=trees,
                built='fixture', dataset='synthetic')
    json.dump(gate, open(os.path.join(out, 'gate.json'), 'w'), separators=(',', ':'))
    with open(os.path.join(out, 'unigrams.tsv'), 'w') as f:
        for w, n in sorted(uni.items()):
            f.write('%s\t%d\t%d\n' % (w, n, 1 if w in personal else 0))
    with open(os.path.join(out, 'bigrams.tsv'), 'w') as f:
        for (p, w), n in sorted(BI.items()):
            f.write('%s\t%s\t%d\n' % (p, w, n))
    with open(os.path.join(out, 'dictionary.tsv'), 'w') as f:
        for w, n in sorted(DICT.items()):
            f.write('%s\t%d\n' % (w, n))
    json.dump(cases, open(os.path.join(out, 'cases.json'), 'w'), indent=0)


if __name__ == '__main__':
    main(sys.argv[1])
