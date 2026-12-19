import numpy as np, sys, os, json
from scipy.ndimage import gaussian_filter as gf, zoom
from PIL import Image, ImageDraw, ImageFont
S=int(sys.argv[1]) if len(sys.argv)>1 else 1
OUT=sys.argv[2] if len(sys.argv)>2 else 'skin_out'
os.makedirs(OUT,exist_ok=True)
W,H=1848,2448
T=(224,140,1400,840);B=(484,1092,880,660)
PAD=(228,1266);DP=(228,1640);FX,FY,FR=1620,1266,128
FACE=[(FX,FY-FR,'X'),(FX-FR,FY,'Y'),(FX+FR,FY,'A'),(FX,FY+FR,'B')]
SMALL=[(1620,1580,'start'),(1620,1744,'select')]
FF=(924,1836)
KY=2226;KEYS=[(344,'SAVE'),(634,'SWAP'),(924,'MENU'),(1214,'HOME'),(1504,'LOAD')]
LCD=(260,1984,1328,108)
def col(hx): return np.array([int(hx[i:i+2],16)/255 for i in(1,3,5)],np.float32)**2.2
def mix(a,b,m): return a*(1-m)+b*m
def rnd(d,r,H0):
    t=np.clip(d/r,0,1);return H0*np.sqrt(1-(1-t)**2)
import json as _j
P=_j.loads(os.environ['SKIN'])
SH=P['shell'];DECK=P['deck'];DARK=P['btn'];LAB=P['label'];PRN=P['icon']
rng=np.random.default_rng(7)
N1=gf(rng.standard_normal((H*S,W*S)).astype(np.float32),.62*S);N1/=N1.std()
N2=gf(rng.standard_normal((H*S//8+1,W*S//8+1)).astype(np.float32),14);N2=zoom(N2/N2.std(),8,order=1)[:H*S,:W*S]
N3=rng.normal(0,.8,(H,W,1)).astype(np.float32)
shell=lambda x,y:17-((x-W/2)/W)**2*12-((y-1224)/1300)**2*8
def render(win=(0,0,W,H),press=0,tilt=(0,0),cap=False):
    x0,y0,ww0,hh0=win;w,h=ww0*S,hh0*S
    Y,X=np.mgrid[0:h,0:w].astype(np.float32);X=(X+.5)/S+x0;Y=(Y+.5)/S+y0
    def rr(x,y,ww,hh,r):
        qx=np.abs(X-(x+ww/2))-(ww/2-r);qy=np.abs(Y-(y+hh/2))-(hh/2-r)
        return -(np.hypot(np.maximum(qx,0),np.maximum(qy,0))+np.minimum(np.maximum(qx,qy),0)-r)
    circ=lambda x,y,r:r-np.hypot(X-x,Y-y)
    aa=lambda d:np.clip(d*S+.5,0,1)
    Hm=np.zeros((h,w),np.float32)-30;alb=np.zeros((h,w,3),np.float32)+col('#15131a');gloss=np.zeros((h,w),np.float32)+.1;grain=np.zeros((h,w),np.float32)
    def put(d,height,color,gl,gr):
        nonlocal Hm,alb,gloss,grain
        m=aa(d);Hm=mix(Hm,height,m);alb=mix(alb,col(color),m[...,None]);gloss=mix(gloss,gl,m);grain=mix(grain,gr,m)
    d=rr(4,4,W-8,H-8,92)
    for nx_ in(-60,W-168): d=np.minimum(d,-rr(nx_,908,228,152,20))
    put(d,rnd(d,20,17)+shell(X,Y)-17,SH,P['gloss'],P.get('grain',.7))
    fl=np.clip(N1[(slice(y0*S,y0*S+h),slice(x0*S,x0*S+w))]-1.9,0,1)*aa(d)
    alb=alb*(1+P['flake']*fl)[...,None]
    if DECK:
        dk=np.minimum(rr(24,24,W-48,H-48,74),d-22)
        put(dk,Hm-1.2,DECK,.2,1.1)
    o=rr(4,4,W-8,H-8,92)-(24 if DECK else 21);o=np.where((Y>880)&(Y<1090),99,o);Hm-=1.6*np.exp(-(o/1.3)**2)
    Hm-=2.6*np.exp(-((Y-1034)/1.7)**2)*np.clip((X-176)/8,0,1)*np.clip((W-176-X)/8,0,1)
    for f in(0,1):
        xx=(W-X) if f else X
        e=np.where((xx<112)&(Y<1010),(1-np.hypot((xx-112)/106,(Y-1010)/94))*96,99)
        d=np.minimum(rr(W-160 if f else 6,916,154,136,16),e);put(d,rnd(d,15,17)-1-9*press,P.get('sh_btn') or SH,P['gloss'] if not P.get('sh_btn') else .42,.6)
    for(x,y,ww,hh)in(T,B):
        d=rr(x,y,ww,hh,1.5);Hm-=5*np.clip((d+3)/3,0,1)
    if win==(0,0,W,H):
        for cx in(98,W-98):
            for j in range(-7,8):
                for i in range(3 if j%2==0 else 2):
                    a0=cx+(i-(1 if j%2==0 else .5))*19;b0=562+j*16.5
                    s=(slice(int((b0-12)*S),int((b0+12)*S)),slice(int((a0-12)*S),int((a0+12)*S)))
                    dd=4.1-np.hypot(X[s]-a0,Y[s]-b0);m=aa(dd);Hm[s]=mix(Hm[s],Hm[s]-9*np.clip(dd/1.6,0,1),m);alb[s]=mix(alb[s],col(P.get('hole','#060608')),m[...,None]);gloss[s]*=(1-m*.8);grain[s]*=(1-m)
    def hole(d,lip=2.2):
        nonlocal Hm
        Hm-=np.where(d>-lip*2,np.clip((d+lip*2)/(lip*2),0,1)**1.5*2.2,0);put(d,Hm-12,'#100e15',.05,0)
    for x,y,ww,hh,r in[(*FF,104,84,16)]+[(x,KY,148,96,20) for x,_ in KEYS]:
        hole(rr(x-ww/2-3.5,y-hh/2-3.5,ww+7,hh+7,r+3),1.6);d=rr(x-ww/2,y-hh/2,ww,hh,r);put(d,shell(x,y)-5-7*press+rnd(d,9,14),DARK,.42,.5)
    x,y,ww,hh=LCD
    d=rr(x-5,y-5,ww+10,hh+10,23);Hm-=3*np.clip((d+3)/3,0,1);put(d,Hm-5,'#0c0b10',.1,0)
    d=rr(x,y,ww,hh,18);put(d,shell(W/2,y)-2.5+rnd(d,3,1.2),'#121118',1,0)
    FC=P.get('fc') or {k:P['face'] for k in 'XYAB'}
    for x,y,l in FACE:
        hole(circ(x,y,66));d=circ(x,y,62.5);q=np.hypot(X-x,Y-y)/62.5
        put(d,shell(x,y)-5-10*press+rnd(d,12,21)+5*(1-np.clip(q,0,1)**2),FC[l],.62,.12)
    for x,y,_ in SMALL:
        hole(circ(x,y,46));d=circ(x,y,43);q=np.hypot(X-x,Y-y)/43
        put(d,shell(x,y)-5-6*press+rnd(d,8,12)+2.5*(1-np.clip(q,0,1)**2),DARK,.42,.5)
    def cross(a,b,r): return np.maximum(rr(DP[0]-a,DP[1]-b,2*a,2*b,r),rr(DP[0]-b,DP[1]-a,2*b,2*a,r))
    hole(cross(133,44,11));d=cross(129.5,40.5,9)
    q=np.hypot(X-DP[0],Y-DP[1]);ax=np.maximum(np.abs(X-DP[0]),np.abs(Y-DP[1]))
    tl=-((X-DP[0])*tilt[0]+(Y-DP[1])*tilt[1])/130*11-(2 if any(tilt) else 0)
    put(d,shell(*DP)-5+rnd(d,9,19)+3.5*np.clip(ax/130,0,1)**2-3.2*np.exp(-(q/26)**2)+tl,DARK,.42,.5)
    for dx,dy in((0,-84),(0,84),(-84,0),(84,0)):
        a,b=(6,27) if dx==0 else(27,6);g=rr(DP[0]+dx-a,DP[1]+dy-b,2*a,2*b,6);Hm-=6.5*np.clip((g+1)/3,0,1);alb=mix(alb,col(P.get('groove','#151419')),aa(g-1)[...,None]*.75)
    x,y=PAD;z=shell(x,y);q=np.hypot(X-x,Y-y)
    d=circ(x,y,160);Hm-=np.where(d>-6,np.clip((d+6)/6,0,1)*2,0)
    put(d,z-4-20*np.clip(d/46,0,1)**.8,P.get('socket','#0d0d10'),.2,.5)
    if cap:
        d=circ(x,y,107);put(d,z+5+rnd(d,13,12)-7.5*np.clip(1-(q/88)**2,0,1)**.8,P['cap'],.18,1.8);Hm-=1.3*np.exp(-((q-90)/1.6)**2)
    def seg(x1,y1,x2,y2,r):
        vx,vy=x2-x1,y2-y1;t=np.clip(((X-x1)*vx+(Y-y1)*vy)/(vx*vx+vy*vy),0,1);return r-np.hypot(X-x1-t*vx,Y-y1-t*vy)
    def text(items):
        im=Image.new('L',(w,h),0);dr=ImageDraw.Draw(im);F=os.path.expanduser('~/.fonts/barlow-latin-500-normal.ttf')
        for s,x,y,sz,tr in items:
            f=ImageFont.truetype(F,int(sz*S));L=sum(f.getlength(c) for c in s)+tr*S*(len(s)-1);px=(x-x0)*S-L/2
            for c in s: dr.text((px,(y-y0)*S),c,font=f,fill=255,anchor='ls');px+=f.getlength(c)+tr*S
        return np.asarray(im,np.float32)/255
    for items,c,o,dp in(([(l,x,y+18,52,0) for x,y,l in FACE if l!='B'],P['letter'],.85,.5),([('B',FACE[3][0],FACE[3][1]+18,52,0)],P.get('letterB',P['letter']),.9,.5),([('L',96,1004,44,0),('R',W-96,1004,44,0)],P['lr'],.8,0),
      ([('START',SMALL[0][0],1660,23,2.2),('SELECT',SMALL[1][0],1824,23,2.2)]+[(l,x,KY+88,23,2.2) for x,l in KEYS],LAB,.9,0)):
        m=text(items);alb=mix(alb,col(c),m[...,None]*o);Hm-=m*dp
    ic=np.full_like(X,-99)
    def ln(*p,r=2.5):
        nonlocal ic
        for a,b in zip(p,p[1:]): ic=np.maximum(ic,seg(*a,*b,r))
    for o in(-19,3): x,y=FF[0]+o,FF[1];ln((x,y-15),(x+17,y),(x,y+15),(x,y-15))
    cx,cy,R_=KEYS[2][0],KY,27
    for k in range(6):
        c_,s_=np.cos(np.pi/3*k+np.pi/2),np.sin(np.pi/3*k+np.pi/2);pt=lambda u,v:(cx+u*c_-v*s_,cy+u*s_+v*c_)
        for a,b in(((0,0),(R_,0)),((R_*.5,0),(R_*.74,R_*.24)),((R_*.5,0),(R_*.74,-R_*.24))): ln(pt(*a),pt(*b),r=2.3)
    for x,up in((KEYS[0][0],0),(KEYS[4][0],1)):
        ln((x-21,KY+9),(x-21,KY+20),(x+21,KY+20),(x+21,KY+9));ln((x,KY-22),(x,KY+7))
        t,o=(KY-22,1) if up else(KY+7,-1);ln((x-11,t+o*11),(x,t),(x+11,t+o*11))
    x=KEYS[1][0];ln((x-13,KY+18),(x-13,KY-18));ln((x-23,KY-8),(x-13,KY-18),(x-3,KY-8));ln((x+13,KY-18),(x+13,KY+18));ln((x+3,KY+8),(x+13,KY+18),(x+23,KY+8))
    x=KEYS[3][0];ln((x-24,KY),(x,KY-21),(x+24,KY));ln((x-16,KY-6),(x-16,KY+19),(x+16,KY+19),(x+16,KY-6))
    alb=mix(alb,col(PRN),(aa(ic)*.85)[...,None])
    if press:
        dk=np.full_like(X,-99)
        for x,y,ww,hh,r in[(*FF,104,84,16)]+[(x,KY,148,96,20) for x,_ in KEYS]: dk=np.maximum(dk,rr(x-ww/2,y-hh/2,ww,hh,r))
        for x,y,_ in FACE: dk=np.maximum(dk,circ(x,y,62.5))
        for x,y,_ in SMALL: dk=np.maximum(dk,circ(x,y,43))
        for f in(0,1): dk=np.maximum(dk,rr(W-160 if f else 6,916,154,136,16))
        alb=alb*(1-.34*aa(dk))[...,None]
    if any(tilt):
        along=np.clip(((X-DP[0])*tilt[0]+(Y-DP[1])*tilt[1])/90,0,1);alb=alb*(1-.42*aa(cross(129.5,40.5,9))*along)[...,None]
    # lighting
    cut=(slice(y0*S,y0*S+h),slice(x0*S,x0*S+w))
    Hl=gf(Hm,.55*S)+N1[cut]*grain*.026
    gy,gx=np.gradient(Hl,1/S);nz=1/np.sqrt(gx**2+gy**2+1);nx=-gx*nz;ny=-gy*nz
    Lv=np.array([-.36,-.62,.70]);Lv/=np.linalg.norm(Lv)
    dif=np.clip(nx*Lv[0]+ny*Lv[1]+nz*Lv[2],0,1)
    Hs=gf(Hm,1.0*S);sh=np.zeros_like(Hs);sx,sy=-Lv[0]/np.hypot(*Lv[:2]),-Lv[1]/np.hypot(*Lv[:2])
    for t in np.r_[1:12:1.5,12:44:3]:
        a=np.roll(Hs,(int(round(sy*t*S)),int(round(sx*t*S))),(0,1));sh=np.maximum(sh,np.clip((a-Hs-t*1.05)/(2.2+t*.22),0,1))
    sh=gf(sh,2.0*S);ao=np.ones_like(Hs)
    for r,k in((4,.030),(12,.028),(32,.016)): ao-=np.clip(gf(Hm,r*S)-Hm,0,18)*k
    ao=np.clip(ao,.25,1)
    k_=dif*(1-.72*sh);sky=.5+.5*(-ny*.8+nz*.35)
    out=alb*(k_[...,None]*np.array([1.0,.975,.94])*.95+(sky*ao)[...,None]*np.array([.36,.38,.43])*.85)*(1+N2[cut][...,None]*.008)
    hv=Lv+np.array([0,0,1]);hv/=np.linalg.norm(hv);nh=np.clip(nx*hv[0]+ny*hv[1]+nz*hv[2],0,1)
    spec=nh**(12+gloss*150)*(.04+gloss*.34)*(1-sh)
    box=np.clip((-ny-.16)/.05,0,1)*np.clip((.52-(-ny))/.06,0,1)*np.clip((.34-np.abs(nx+.1))/.06,0,1)
    spec+=box*np.clip(gloss-.35,0,1)*.34*(1-sh)*(gloss<.95)
    out+=spec[...,None]*np.array([1,.985,.96])
    out*=(1.05-.16*np.clip(Y/H,0,1)-.05*np.clip(X/W,0,1))[...,None]
    out=np.clip(out,0,None);out=out/(1+out*.12)
    im=Image.fromarray((np.clip(out,0,1)**(1/2.2)*255).astype(np.uint8))
    if S>1: im=im.resize((ww0,hh0),Image.LANCZOS)
    return (np.asarray(im).astype(float)+N3[y0:y0+hh0,x0:x0+ww0]).clip(0,255)
def grow(r,m):
    x,y,ww,hh=r;a,b=max(0,x-m),max(0,y-m);return(a,b,min(W,x+ww+m)-a,min(H,y+hh+m)-b)
def box(x,y,a,b): return(int(x-a/2),int(y-b/2),int(a),int(b))
def save(name,a,rect,win):
    ox,oy=rect[0]-win[0],rect[1]-win[1];a=a[oy:oy+rect[3],ox:ox+rect[2]]
    Image.fromarray(a.round().astype(np.uint8),'RGBA' if a.shape[2]==4 else 'RGB').save(f'{OUT}/{name}.webp',quality=95,alpha_quality=100,method=6)
def feather(rect,win,body,r):   # opaque over the key and its shadow, then fades
    Y,X=np.mgrid[0:win[3],0:win[2]]+.5;X=X+win[0];Y=Y+win[1];x,y,ww,hh=body
    dd=np.hypot(np.maximum(np.abs(X-x-ww/2)-ww/2+r,0),np.maximum(np.abs(Y-y-hh/2)-hh/2+r,0))-r
    return (np.clip((36-dd)/14,0,1)*255)[...,None]
spec=dict(width=W,height=H,background='background.webp',top=T,bottom=B,buttons=[],display=LCD)
keys=[(l.lower(),box(x,y,125,125),62,(156,156)) for x,y,l in FACE]+[(n,box(x,y,86,86),43,(140,124)) for x,y,n in SMALL]
keys+=[('turbo',box(*FF,104,84),16,(190,120))]+[(l.lower(),box(x,KY,148,96),20,(230,170)) for x,l in KEYS]
keys+=[('l',(6,916,154,136),16,None),('r',(W-160,916,154,136),16,None)]
for n,body,r,t in keys:
    sp=grow(body,38);win=grow(sp,100);a=render(win,press=1);save('pressed_'+n,np.dstack([a,feather(sp,win,body,r)]),sp,win)
    cx,cy=body[0]+body[2]/2,body[1]+body[3]/2
    touch=box(cx,cy,*t) if t else((0,876,200,210) if n=='l' else(W-200,876,200,210))
    spec['buttons'].append(dict(id=n,touch=touch,pressed=sp))
body=box(*DP,259,259);sp=grow(body,38);win=grow(sp,100)
for n,t in dict(u=(0,-1),d=(0,1),l=(-1,0),r=(1,0),ul=(-.75,-.75),ur=(.75,-.75),dl=(-.75,.75),dr=(.75,.75)).items():
    save('dpad_'+n,np.dstack([render(win,tilt=t),feather(sp,win,body,16)]),sp,win)
spec['dpad']=dict(touch=box(*DP,330,330),pressed=sp)
# circle pad: the cap with its own shadow
sp=box(*PAD,320,320);win=grow(sp,90);a0=render(win);a1=render(win,cap=True)
yy,xx=np.mgrid[0:win[3],0:win[2]]+.5;q=np.hypot(xx+win[0]-PAD[0],yy+win[1]-PAD[1]);m=np.clip(107.2-q,0,1)
sha=gf(np.clip(1-a1.mean(2)/np.maximum(a0.mean(2),1),0,1),1.2)*np.clip((158-q)/22,0,1)
al=m+(1-m)*sha;rgb=a1*(m/np.maximum(al,1e-4))[...,None]
save('stick',np.dstack([rgb,al*255]),sp,win)
spec['stick']=dict(touch=box(*PAD,380,380),cap=sp,range=135,travel=50,socket=(*PAD,159))
save('background',render(),(0,0,W,H),(0,0,W,H))
json.dump(spec,open(OUT+'/skin.json','w'),separators=(',',':'))

from PIL import ImageDraw as _D
_b=Image.open(OUT+'/background.webp').convert('RGBA');_s=Image.open(OUT+'/stick.webp').convert('RGBA')
_b.alpha_composite(_s,tuple(spec['stick']['cap'][:2]));_d=_D.Draw(_b)
for x,y,ww,hh in(T,B): _d.rectangle((x,y,x+ww-1,y+hh-1),fill=(14,14,18,255))
_b.convert('RGB').resize((360,477),Image.LANCZOS).save(OUT+'/thumb.webp',quality=90)
_b.convert('RGB').save(OUT+'/preview_full.png')
