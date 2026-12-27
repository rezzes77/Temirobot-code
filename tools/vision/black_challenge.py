"""Paired synthetic stress cases for small dark training balls. Labels use pixels only.

The projected silhouette and reflections are deliberately approximate. Measurements
from this generator cannot establish a physical range, accuracy on a field or camera FPS.
"""
import math
from dataclasses import dataclass

import cv2
import numpy as np


@dataclass(frozen=True)
class Trial:
    part: str
    index: int
    diameter: int
    step: int
    scenario: str
    clutter: str
    blur: int
    seed: int

    def frames(self):
        rnd=np.random.default_rng(self.seed)
        # Blue carpet, mild perspective/texture and two opposite lighting gradients.
        b=rnd.uniform(150,244)
        g=rnd.uniform(.31,.58)*b
        r=rnd.uniform(.018,.089)*b
        tint=np.float32([b,g,r])
        floor=rnd.normal(1,rnd.uniform(.015,.063),(480,640)).astype(np.float32)
        floor+=np.linspace(-.09,.09,480,dtype=np.float32)[:,None]*rnd.choice([-1,1])
        floor+=np.linspace(-.06,.06,640,dtype=np.float32)[None,:]
        floor=np.clip(floor[...,None]*tint,0,255).astype(np.uint8)
        if self.index%3:
            floor[:190]=tuple(map(round,(b,.84*b,.71*b)))
        cv2.line(floor,(52,458),(100,202),tuple(map(int,tint*.62)),2,cv2.LINE_AA)
        cv2.ellipse(floor,(514,417),(55,14),-12,0,360,tuple(map(int,tint*.66)),-1)
        y0=int(rnd.integers(231,332))
        sy=int(rnd.choice([-2,0,1])) if self.step else 0
        sx=int(rnd.choice([-1,1]))*self.step
        rad=self.diameter/2
        skin=sphere(self.diameter,tint,rnd)
        peer=sphere(self.diameter+6,tint,rnd)
        twist=int(rnd.integers(-80,80))
        gloss=rnd.uniform(.105,.39) if self.part=="check" else .21
        # Held-out clips include some flatter reflections and more contrast on flat objects.
        if self.part=="check" and self.index%3==1:
            for patch in (skin,peer):
                tint_dark=np.float32([.26,.13,.07])*b
                patch[:,:,:3]=(.7*patch[:,:,:3]+.3*patch[:,:,3:]/255*tint_dark).clip(0,255).astype(np.uint8)
        dropout=self.index%5==0
        for t in range(10):
            dx=int(round((t-4)*sx))
            dy=(t-4)*sy
            # A uniform background slide, then a labelled local object trajectory.
            # Avoid synthetic seams from wrapping image coordinates.
            frame=cv2.copyMakeBorder(floor,0,0,105,105,cv2.BORDER_REPLICATE)[:,105-dx:745-dx].copy()
            truth=[]
            if self.scenario in ("negative","mixed"):
                distract(frame,self.clutter,415+dx,y0+48+dy,self.diameter,twist,tint,gloss)
            if self.scenario!="negative" and t<8 and not (dropout and t==4):
                x=223+dx
                y=y0+dy
                paste(frame,x,y,skin)
                truth.append((4,x,y,rad))
                if self.scenario=="pair":
                    paste(frame,424+dx,347+dy,peer)
                    truth.append((4,424+dx,347+dy,rad+3))
            if self.blur==1:
                cv2.GaussianBlur(frame,(3,3),.8,dst=frame)
            elif self.blur>1:
                cv2.blur(frame,(self.blur,1),dst=frame)
            yield frame,truth


def trials(part,rounds=1):
    if part not in ("tune","check"):
        raise ValueError(part)
    if part=="tune":
        base,sizes,motion=994411,(14,18,22,28,44),(0,3,8,10,15)
    else:
        base,sizes,motion=992287,(13,16,19,21,26,35,51),(0,2,6,9,12,16)
    ix=0
    for cycle in range(rounds):
        for d in sizes:
            for step in motion:
                for kind in ("negative","mixed","solo","pair"):
                    # Rotate texture and blur independently of the four scenario labels.
                    obstacle=("flat","slot","pin","sock","gloss","stripe","cloth")[(ix*5+cycle*3+d)%7]
                    blur=(0,1,0,3,0,5,1,0,1)[(ix*7+cycle)%9]
                    yield Trial(part,ix,d,step,kind,obstacle,blur,base+ix)
                    ix+=1


def sphere(d,tint,rng):
    """A spherical mask with oblique illumination, dark perforations and carpet visible through some."""
    m=3
    pad=(d+1)//2+3
    n=2*pad+1
    r=m*d/2
    y,x=np.mgrid[:n*m,:n*m].astype(np.float32)
    x=(x-(n*m-1)/2)/r
    y=(y-(n*m-1)/2)/r
    mask=x*x+y*y<=1
    z=np.sqrt(np.maximum(0,1-x*x-y*y))
    offset=rng.uniform(-.46,.46)
    light=np.maximum(0,-.78*y+.45*z+offset*x)
    source=np.exp(-((x-offset)**2+(y+.49)**2)/rng.uniform(.03,.22))
    mat=np.float32([tint[0],.56*tint[0],.24*tint[0]])
    ink=(rng.uniform(.09,.22)+light*rng.uniform(.13,.33))[...,None]*mat
    ink+=source[...,None]*np.float32([41,49,33])
    ink+=rng.normal(0,3,size=ink.shape).astype(np.float32)
    phase=rng.uniform(-math.pi,math.pi)
    count=int(rng.integers(3,7))
    for j in range(count):
        theta=phase+2*math.pi*j/count
        radius=rng.uniform(.39,.66)
        u,v=np.cos(theta)*radius,np.sin(theta)*radius
        size=rng.uniform(.104,.209)
        rho=((x-u)/size)**2+((y-v)/(.85*size))**2
        ink[rho<=1]=mat*.07
        if j%2==0 or rng.uniform()<.4:
            ink[rho<=.5]=tint*rng.uniform(.59,.98)
    rgba=np.concatenate([ink*mask[...,None],255*mask[...,None]],axis=-1).clip(0,255).astype(np.uint8)
    return cv2.resize(rgba,(n,n),interpolation=cv2.INTER_AREA)


def paste(frame,x,y,stamp):
    r=len(stamp)//2
    patch=frame[y-r:y+r+1,x-r:x+r+1]
    patch[:]=(stamp[:,:,:3]+patch*(1-stamp[:,:,3:]/255.)).clip(0,255).astype(np.uint8)


def distract(frame,kind,x,y,d,angle,tint,contrast):
    """A disk, slotted fastener, cross-head, fabric and glossy object; never a labelled ball."""
    color=tuple(map(int,tint[0]*np.float32([.29,.14,.05])))
    light=tuple(map(int,tint[0]*np.float32([.29+contrast,.14+.67*contrast,.05+.24*contrast])))
    r=round(d/2)
    if kind=="sock":
        pts=np.float32([[-.4,-1], [.4,-1], [.3,.25], [1.1,.35], [1,.85], [-.3,.9]])
        cv2.fillPoly(frame,[np.round(pts*r+(x,y)).astype(np.int32)],color,cv2.LINE_AA)
        return
    if kind=="cloth":
        cv2.ellipse(frame,(x,y),(r,int(.64*r)),angle,0,360,color,-1,cv2.LINE_AA)
    else:
        cv2.circle(frame,(x,y),r,color,-1,cv2.LINE_AA)
    if kind=="gloss":
        cv2.circle(frame,(x-r//4,y-r//3),max(2,r//3),light,-1,cv2.LINE_AA)
    if kind in ("slot","stripe","pin","cloth"):
        for k in range(2 if kind=="pin" else 1):
            theta=math.radians(angle+k*90)
            a=round(.88*r*math.cos(theta))
            b=round(.88*r*math.sin(theta))
            v=2 if kind=="stripe" else 0
            cv2.line(frame,(x+a,y+b+v),(x-a,y-b+v),light,max(2,r//5),cv2.LINE_AA)
