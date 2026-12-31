import sys,time,pickle,os
sys.path.insert(0,sys.argv[1]+'/tools/personal_model')
import engine as E, learn as L
from collections import Counter
from pathlib import Path
t0=time.time()
P=Path.home()/'omniboard-nightly/dev/hist.pkl'
if P.exists(): h=pickle.load(open(P,'rb'))
else:
    h=L.History(Path.home()/'datasets/sam-keylog/derived/current'); os.umask(0o077); pickle.dump(h,open(P,'wb'))
print('load',round(time.time()-t0),len(h.words),len(h.examples),Counter(e['kind'] for e in h.examples),Counter(u['fate'] for u in h.undos))
CUT=os.environ.get('CUT','2026-12-03')
tr={d for d in h.days if d<CUT}; te=[e for e in h.examples if e['day']>=CUT]
print(Counter(e['kind'] for e in te))
base=E.Base(Path(sys.argv[1]))
def loadlex(p):
    c={};l=set();r=[]
    for line in open(p):
        x=line.rstrip('\n').split('\t')
        if x[0]=='c': c[x[1]]=int(x[2])
        elif x[0]=='l': l.add(x[1])
        elif x[0]=='r': r.append((x[1],x[2]))
    return E.Lexicon(c,l,r)
seed=loadlex(Path.home()/'omniboard-harvest/seed/personal_lexicon_seed.bak-20261212.tsv')  # Nov 12 seed
phone=loadlex(Path.home()/'omniboard-harvest/seed/personal_lexicon_seed.tsv')
def ok(e,o): return o==e['want'] or (e['kind'] in('STUCK','REWORK','SELF_FIX') and o.replace("'",'')==e['want'].replace("'",''))
def run(en,ex=te):
    return [en.commit(e['typed'],e['prev'],e['taps']) for e in ex]
def summ(name,outs,ref=None,ex=te):
    n=Counter();g=Counter();w=l=0
    for i,(e,o) in enumerate(zip(ex,outs)):
        n[e['kind']]+=1;g[e['kind']]+=ok(e,o)
        if ref: w+=ok(e,o)>ok(e,ref[i]); l+=ok(e,o)<ok(e,ref[i])
    print('%-22s'%name,' '.join('%s %d/%d'%(k,g[k],n[k]) for k in('KEEP','KEPT','STUCK','REWORK','SELF_FIX')),'W%d L%d'%(w,l),round(time.time()-t0),flush=True)
# fidelity vs phone since current lexicon install
fid=[e for e in h.examples if e['day']>='2026-12-20']
o=run(E.Engine(base,lexicon=phone),fid)
print('agree with phone outcome',Counter((e['kind'],a==e['phone']) for e,a in zip(fid,o) if e['phone']))
ge=[(e,a) for e,a in zip(fid,o) if e['engine'].get('typed','').lower()==e['typed']]
print('agree with logged engine pick',sum((e['engine']['engine'] or '').lower()==a for e,a in ge),len(ge))
print([ (e['prev'],e['typed'],a,e['engine']['engine']) for e,a in ge if (e['engine']['engine'] or '').lower()!=a][:25])
lx=L.lexicon(h,tr,seed)
b0=run(E.Engine(base,lexicon=lx)); summ('today',b0)
lp=L.lexicon(h,tr,seed); pv=L.proven(h,tr); lp.proven=set(pv); print('proven',len(pv),sorted(pv.items(),key=lambda x:-x[1][0])[:70])
summ('+proven',run(E.Engine(base,lexicon=lp)),b0)
for mc,ty in((2,False),(3,False),(2,True)):
    bg=L.bigrams(h,tr,base.bigrams,lambda w:len(w)==1 and w in 'aiu' or base.has(w) or lx.known(w),mc,ty); bo=run(E.Engine(base,bg,lx)); summ('+bigrams %d %s %d'%(mc,ty,sum(map(len,bg.values()))),bo,b0); print([(e['kind'][:4],e['prev'],e['typed'],e['want'],a,b) for e,a,b in zip(te,b0,bo) if ok(e,a)!=ok(e,b)][:45])
    if mc==2 and not ty: B=bg
bias=L.tap_bias(h,tr); print(bias); summ('+bias',run(E.Engine(base,lexicon=lx,bias=bias)),b0)
for wt in(1,2,4):
    hb=L.habits(h,tr,wt); summ('+habits %d n=%d'%(wt,len(hb)),run(E.Engine(base,lexicon=lx,habits=hb)),b0)
print(sorted(hb.items(),key=lambda x:-x[1])[:40])
summ('all',run(E.Engine(base,B,lp,bias,L.habits(h,tr,2))),b0)
# next word
pairs=[];prev={}
for d,s,w,src in h.words:
    if d>=CUT and w and src!='VOICE' and prev.get(s): pairs.append(prev[s]+(w,))
    prev[s]=(prev.get(s,(None,None))[-1],w) if w else (None,None)
pairs=[p for p in pairs if p[1]]
ph=L.phrases(h,tr); ph2=L.phrases(h,tr,2)
def hit(f): return round(100*sum(p[2] in f(p) for p in pairs)/len(pairs),2)
e0=E.Engine(base);e1=E.Engine(base,B)
def tri(P,en):
    def f(p):
        r=[w for w,_ in sorted(P.get((p[0],p[1]),{}).items(),key=lambda x:-x[1])]
        return (r+[w for w in en.predict(p[1],6) if w not in r])[:3]
    return f
print('next word @3',len(pairs),'today',hit(lambda p:e0.predict(p[1])),'bigrams',hit(lambda p:e1.predict(p[1])),'tri3',hit(tri(ph,e1)),'tri2',hit(tri(ph2,e1)))
