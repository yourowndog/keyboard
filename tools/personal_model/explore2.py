import sys,os,pickle,argparse,json,time
from pathlib import Path
from collections import Counter
R=Path(sys.argv[1]); sys.path[:0]=[str(R/'tools/personal_model'),str(R/'training/correction_gate')]
import engine as E, learn as L, build_gate as B
import xgboost,numpy
ap=argparse.ArgumentParser(); B.options(ap); a=ap.parse_args([]); a.build_id='x'
P=Path.home()/'omniboard-nightly/dev/hist3.pkl'
if P.exists(): h=pickle.load(open(P,'rb'))
else: h=L.History(Path.home()/'datasets/sam-keylog/derived/current'); os.umask(0o077); pickle.dump(h,open(P,'wb'))
base=E.Base(R)
c={};l=set();r=[]
for line in open(Path.home()/'omniboard-harvest/seed/personal_lexicon_seed.bak-20261212.tsv'):
    x=line.rstrip('\n').split('\t')
    if x[0]=='c': c[x[1]]=int(x[2])
    elif x[0]=='l': l.add(x[1])
    elif x[0]=='r': r.append((x[1],x[2]))
seed=E.Lexicon(c,l,r)
CUT='2026-12-10'
tr={d for d in h.days if d<CUT}; te=[e for e in h.examples if e['day']>=CUT]
lx=L.lexicon(h,tr,seed); lp=L.lexicon(h,tr,seed); pv=L.proven(h,tr); lp.proven=set(pv); print(len(pv),pv); print('all days',L.proven(h,set(h.days)))
def ok(e,o): return B.is_ok(e,o)
def run(en): return [en.commit(e['typed'],e['prev'],e['taps']) for e in te]
o0=run(E.Engine(base,lexicon=lx,habitual=False))
for nm,en in(('proven',E.Engine(base,lexicon=lp,habitual=False)),('split',E.Engine(base,lexicon=lx))):
    o=run(en); d=[(e,a,b) for e,a,b in zip(te,o0,o) if a!=b]
    print(nm,Counter((e['kind'],ok(e,a),ok(e,b)) for e,a,b in d),[(e['kind'],e['typed'],e['want'],a,b) for e,a,b in d][:60])
if len(sys.argv)>2: sys.exit()
rep=B.run(h,base,lambda d:L.lexicon(h,d,seed),str(P.parent/'g'),a)
print(rep['window'],rep['shipped'],rep['export_max_err'])
d=rep['disagree']; print(len(d),Counter((x['kind'],x['gate']==x['want'],x['engine']==x['want']) for x in d))
for k in ('KEEP_KNOWN','STUCK','KEPT','SELF_FIX','REWORK','KEEP_NOVEL'): print(k,[(x['prev'],x['typed'],x['want'],x['engine'],x['gate']) for x in d if x['kind']==k][:45])
