# Tones the pictures so that white letters can stand on them, and writes them as the app's webp files.
from PIL import Image
import os,sys
import numpy as np
W,H=1440,1030
def dream(im):
    # dusk is held down in rose, never in grey: a gradient takes over the sky and its light on the water, by how bright they were
    a=np.asarray(im).astype(np.float32)/255; y,x=np.mgrid[0:H,0:W].astype(np.float32); x=x*475/W; y=50+y*340/H
    L=a.max(-1); m=np.clip((L-.57)/.14,0,1)
    keep=np.zeros_like(L)
    for l,t,r,e in((217,95,252,157),(212,186,258,244),(414,88,440,110)): keep=np.maximum(keep,np.clip(np.minimum(np.minimum(x-l,r-x),np.minimum(y-t,e-y))/2+1,0,1))
    keep=keep*np.clip((a.min(-1)-.45)/.12,0,1)
    warm=np.clip((205-x)/60,0,1)
    ys=[50,115,130,139,150,163,176,186,215,260]; cs=[(104,54,84),(150,76,96),(150,76,94),(128,68,90),(130,68,90),(196,112,92),(214,128,92),(150,82,92),(120,68,92),(84,56,92)]
    g=np.stack([np.interp(y,ys,[c[i]/255 for c in cs]) for i in range(3)],-1)*(.80+.28*L)[...,None]
    cool=a*np.minimum(1,(.36+(L-.36)*.25)/np.maximum(L,.01))[...,None]*np.array([.86,.86,1.06])
    t=g*warm[...,None]+cool*(1-warm[...,None]); k=(m*(1-keep))[...,None]; a=a*(1-k)+t*k
    even=np.array([.72,.66,.80])*(1-.0*L[...,None]); K=keep[...,None]; a=a*.92*K+(a*even+(1-even)*a*k)*(1-K)
    return Image.fromarray((np.clip(a,0,1)*255).astype(np.uint8))
OUT=sys.argv[1]
os.makedirs(OUT,exist_ok=True)
for k in range(3):
    for n in('hall','silk','dial'):
        im=Image.open(f'img/{n}{k}.png').convert('RGB').resize((W,H))
        if n=='hall': im=dream(im)
        im.save(f'{OUT}/{n}{k}.webp',quality=86,method=6)
