# Black silk under one red light: a long S fold, two lesser ones that leave it, and nothing on the right.
import numpy as np, sys
from PIL import Image
k=int(sys.argv[1]); W,H=1440,1030
y,x=np.mgrid[0:H,0:W].astype(np.float32); x=x*475/W; y=50+y*340/H
def fold(pts,bright,body,crest,phase,lit=-1):
    # pts: (y, x) of the crest; the cloth rises to it from one side and drops off behind it
    P=np.array(pts,np.float32); ys=np.linspace(P[0,0],P[-1,0],600)
    # Catmull-Rom through the points
    def cr(t):
        i=np.clip(np.searchsorted(P[:,0],t)-1,0,len(P)-2); p1=P[i,1];p2=P[i+1,1];p0=P[np.maximum(i-1,0),1];p3=P[np.minimum(i+2,len(P)-1),1]
        u=(t-P[i,0])/(P[i+1,0]-P[i,0]); return .5*(2*p1+(p2-p0)*u+(2*p0-5*p1+4*p2-p3)*u*u+(3*p1-p0-3*p2+p3)*u**3)
    xs=cr(ys); g=np.gradient(xs,ys); X=np.interp(y,ys,xs); G=np.interp(y,ys,g)
    d=(x-X)/np.sqrt(1+G*G)*-lit            # >0 on the lit side
    s=(y-P[0,0])/(P[-1,0]-P[0,0]); along=np.exp(-((s-phase)/.34)**2); ends=np.clip(s/.16,0,1)*np.clip((1-s)/.16,0,1)
    wid=body*(.75+.5*np.clip(s,0,1))
    pl=.5+.5*np.sin(d*.42+s*7+np.sin(s*5)*1.3); pl2=.5+.5*np.sin(d*.17-s*5)
    b=np.where(d>0,np.exp(-d/wid*1.9)*(.72+.16*pl+.12*pl2),np.exp(d/1.1))
    c=np.exp(-np.abs(d-.6)/crest)
    return np.clip(ends,0,1)*((.55*b)*(.30+.78*along)+.62*c*(.10+1.0*along))*bright, np.where((d<0)&(d>-34),1-(1+d/34)*.75*np.clip(ends*3,0,1),1)
q=[.36,0,-.34][k]  # tilt the phone and the light runs along the folds
layers=[fold([(196,146),(232,150),(268,132),(304,96),(352,40)],.30,34,.9,.42+q),
 fold([(70,214),(112,252),(168,290),(225,276),(285,236),(365,214)],[.86,.62,.40][k],40,.9,.42+q),
 fold([(20,322),(75,284),(125,222),(180,190),(235,186),(290,148),(370,66)],1.,62,1.0,.44+q)]
v=np.zeros_like(x)
for l,sh in layers: v=np.maximum(v*sh,l)
stops=[(0,(4,1,2)),(.10,(22,3,8)),(.34,(78,6,15)),(.62,(140,8,22)),(1,(206,18,36))]
v=np.clip(v,0,1)*np.clip((y-50)/16,0,1); im=np.stack([np.interp(v,[a for a,_ in stops],[c[i] for _,c in stops]) for i in range(3)],-1)
im+=np.random.default_rng(1).normal(0,.6,im.shape[:2])[...,None]
Image.fromarray(np.clip(im,0,255).astype(np.uint8)).save(f'img/silk{k}.png')
