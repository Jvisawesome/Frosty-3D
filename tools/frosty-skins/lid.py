import numpy as np, sys, os, json
from scipy.ndimage import gaussian_filter as gf
from PIL import Image
P=json.loads(os.environ['SKIN']);OUT=sys.argv[1]
W,H=1972,1248;S=2
Y,X=np.mgrid[0:H*S,0:W*S].astype(np.float32);X=(X+.5)/S;Y=(Y+.5)/S
def col(hx): return np.array([int(hx[i:i+2],16)/255 for i in(1,3,5)],np.float32)**2.2
def rr(x,y,ww,hh,r):
    qx=np.abs(X-(x+ww/2))-(ww/2-r);qy=np.abs(Y-(y+hh/2))-(hh/2-r)
    return -(np.hypot(np.maximum(qx,0),np.maximum(qy,0))+np.minimum(np.maximum(qx,qy),0)-r)
circ=lambda x,y,r:r-np.hypot(X-x,Y-y)
aa=lambda d:np.clip(d*S+.5,0,1)
mix=lambda a,b,m:a*(1-m)+b*m
rng=np.random.default_rng(3)
N1=gf(rng.standard_normal((H*S,W*S)).astype(np.float32),.62*S);N1/=N1.std()
base=col(P['shell'])
alb=np.zeros((H*S,W*S,3),np.float32)+base;gloss=np.full((H*S,W*S),P['gloss'],np.float32)
HINGE=150  # the hinge is along the top; the lid below it
# lid shape: a gentle dome, a soft bevel to the edges and to the hinge gap
LT=HINGE+8;lid=rr(0,LT,W,H-LT,96)
Hm=np.where(lid>0,10*np.sqrt(1-np.clip(1-lid/38,0,1)**2)-((X-W/2)/W)**2*14-((Y-(LT+H)/2)/H)**2*10,-6)
# hinge barrel at the bottom
q=np.clip((Y-86)/66,-1,1);hb=rr(70,24,W-140,124,62)
Hm=np.where(hb>0,-2+10*np.sqrt(1-q**2),Hm);alb=mix(alb,alb*.82,aa(hb)[...,None])
alb=mix(alb*.42,alb,np.maximum(aa(lid),aa(hb))[...,None])
# fine inset line around the lid top
g=rr(46,LT+46,W-92,H-LT-92,64);Hm-=1.4*np.exp(-(g/1.2)**2)
# cameras in a dark glossy strip, so they read from a distance
CY=H-156  # away from the hinge, which is on the right once the lid is turned
d=rr(W/2-270,CY-54,540,108,54);Hm=np.where(d>0,Hm-1,Hm);alb=mix(alb,col('#0d0d10'),aa(d)[...,None]);gloss=mix(gloss,.95,aa(d))
for cx in(W/2-180,W/2+180):
    d=circ(cx,CY,40);Hm=np.where(d>0,Hm-1.5,Hm);alb=mix(alb,col('#5b5b63'),aa(d)[...,None]);gloss=mix(gloss,.8,aa(d))
    d=circ(cx,CY,28);Hm=np.where(d>0,Hm-3,Hm);alb=mix(alb,col('#050507'),aa(d)[...,None]);gloss=mix(gloss,1,aa(d))
    d=circ(cx-8,CY-8,8);alb=mix(alb,col('#3a4660'),(aa(d)*.6)[...,None])
d=circ(W/2,CY,7);alb=mix(alb,col('#2a3550'),aa(d)[...,None])
# embossed snowflake
def seg(x1,y1,x2,y2,r):
    vx,vy=x2-x1,y2-y1;t=np.clip(((X-x1)*vx+(Y-y1)*vy)/(vx*vx+vy*vy),0,1);return r-np.hypot(X-x1-t*vx,Y-y1-t*vy)
fl=np.full_like(X,-99);cx,cy,R=W/2,HINGE*.47,118
for k in range(6):
    a=np.pi/3*k+np.pi/2;c,s=np.cos(a),np.sin(a);pt=lambda u,v:(cx+u*c-v*s,cy+u*s+v*c)
    for p1,p2 in(((0,0),(R,0)),((R*.5,0),(R*.74,R*.24)),((R*.5,0),(R*.74,-R*.24))): fl=np.maximum(fl,seg(*pt(*p1),*pt(*p2),7))
# no emblem: the XL lid only has the two cameras
# flake in the paint
fk=np.clip(N1-1.9,0,1);alb*=(1+P['flake']*fk)[...,None]
Hl=gf(Hm,.6*S)+N1*.02*(1-P['gloss'])
gy,gx=np.gradient(Hl,1/S);nz=1/np.sqrt(gx**2+gy**2+1);nx=-gx*nz;ny=-gy*nz
L=np.array([-.36,-.62,.70]);L/=np.linalg.norm(L)
dif=np.clip(nx*L[0]+ny*L[1]+nz*L[2],0,1)
ao=np.clip(1-np.clip(gf(Hm,10*S)-Hm,0,20)*.03,.3,1)
sky=.5+.5*(-ny*.8+nz*.35)
out=alb*(dif[...,None]*np.array([1,.975,.94])*.95+(sky*ao)[...,None]*np.array([.36,.38,.43])*.85)
hv=L+np.array([0,0,1]);hv/=np.linalg.norm(hv);nh=np.clip(nx*hv[0]+ny*hv[1]+nz*hv[2],0,1)
out+=(nh**(12+gloss*150)*(.04+gloss*.34))[...,None]
# a soft window reflection in the clear coat, only on glossy shells
refl=np.clip(1-np.abs((X*.55+Y*.83)-520)/260,0,1)**2*np.clip(lid,0,1)
out+=(refl*np.clip(P['gloss']-.4,0,1)*.10)[...,None]
out*=(1.05-.14*Y/H-.05*X/W)[...,None]
out=np.clip(out,0,None);out=out/(1+out*.12)
im=Image.fromarray((np.clip(out,0,1)**(1/2.2)*255).astype(np.uint8)).resize((W,H),Image.LANCZOS)
im=np.asarray(im).astype(float)+rng.normal(0,.8,(H,W,1));Image.fromarray(np.clip(im,0,255).astype(np.uint8)).save(OUT,quality=92)
