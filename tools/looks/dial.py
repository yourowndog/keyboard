# A watch dial drawn by arithmetic: a silver sunburst, engine turned inside a polished ring, brushed outside it.
import numpy as np, sys
from PIL import Image
k=int(sys.argv[1]); W,H=2880,2060; u=W/475
y,x=np.mgrid[0:H,0:W].astype(np.float32); x=x/u-237.5; s=y/(H/340)+50; y=(s-176)*1.094  # the phone stretches the sheet upwards: this keeps the dial round
r=np.hypot(x,y); t=np.arctan2(y,x); R=104.
turn=np.radians([-35,-17.5,0,17.5,35][k]); disc=-turn*.43  # the light swings one way and the engine turning the other
def burst(t,p): # four quiet lobes of light, as metal brushed from the middle shows them
    a=t+turn; return .5+.5*np.cos(2*(a+.62)) if p==1 else (.5+.5*np.cos(2*(a+.62)))**p
light=burst(t,2.6)+.10*(.5+.5*np.cos(5*(t+turn)+1.1))
# the rosette: petals whose rings lean one way and the other
n=36; amp=3.2*np.clip(r/R,0,1); ph=2*np.pi*(r+amp*np.sin(n*t))/5.
slope=np.cos(ph); tang=np.cos(n*t)
rel=(slope*np.cos(t+disc*2.4-2.2)+.55*slope*tang*np.sin(t+disc*2.4-2.2))
inside=np.clip((R-r)*2,0,1); fade=np.clip(r/26,0,1)
grain=np.random.default_rng(3).normal(size=1440).astype(np.float32); g=np.interp((t+np.pi)/(2*np.pi)*1440,np.arange(1440),grain)
v=.70+.27*light+inside*fade*rel*.030+(1-inside)*g*.006
# the ring, and the minute track outside it
def line(d,w): return np.clip(1-np.abs(d)/w,0,1)
v+=.10*line(r-R,1.1)-.13*line(r-R-1.7,.8)
a60=(t/(2*np.pi)*60+.5)%1-.5; arc=np.abs(a60)*2*np.pi*r/60
five=(np.round(t/(2*np.pi)*60)%5==0)
v-=.12*np.clip(1.4-arc/.55,0,1)*((r>R+3.5)&(r<np.where(five,R+9,R+6.5)))
py=s; v=np.where(py<51,.60,np.where(py<52.2,.965,v))
v=np.clip(v,0,1)[...,None]; c=np.concatenate([v*.965,v*.985,np.clip(v*1.012,0,1)],-1)
Image.fromarray((c*255).astype(np.uint8)).resize((W//2,H//2),Image.LANCZOS).save(f'img/dial{k}.png')
