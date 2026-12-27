"""New synthetic blue-carpet sequences after tuning. Separate renderer and random streams.

Coordinates, motion and diameters use image pixels. No metre scale is assumed.
"""
from dataclasses import dataclass
import math

import cv2
import numpy as np


def paint(x):
    return tuple(int(k) for k in np.clip(np.round(x),0,255))


def points(x,y,r,t):
    return round(x+r*math.cos(t)),round(y+r*math.sin(t))


def stencil(radius,kind,tint,light,phase,seed):
    """Supersampled opaque disk with small features or a dark folded shape."""
    rnd=np.random.default_rng(seed)
    scale=4
    edge=int(math.ceil(radius*1.55))+2
    side=2*edge+1
    n=side*scale
    r=int(radius*scale)
    center=n//2
    xy=(center,center)
    mask=np.zeros((n,n),np.uint8)
    base=paint(tint*rnd.uniform(.11,.37)+[3,5,4])
    dark=paint(np.array(base)*.47)
    bright=paint(tint*light+[0,3,6])
    plate=np.full((n,n,3),base,np.uint8)
    if kind=="fold":
        cv2.ellipse(mask,xy,(round(1.26*r),round(.72*r)),math.degrees(phase),0,360,255,-1)
        cv2.circle(mask,points(*xy,r*.94,phase+.44),int(.49*r),255,-1)
    else:
        cv2.circle(mask,xy,r,255,-1)
    if kind=="ball":
        cv2.ellipse(plate,(center,center+round(.13*r)),(r,round(.93*r)),0,0,180,dark,-1)
        cv2.ellipse(plate,(center-round(.15*r),center-round(.43*r)),(int(.71*r),int(.34*r)),
                    15*math.cos(phase),0,360,bright,-1)
        direction=phase
        holes=int(rnd.integers(3,7))
        for j in range(holes):
            phi=direction+2*math.pi*j/holes
            u,v=points(*xy,r*rnd.uniform(.36,.72),phi)
            h=max(3,round(r*rnd.uniform(.12,.20)))
            cv2.ellipse(plate,(u,v),(h,round(.83*h)),math.degrees(phi),0,360,dark,-1)
            if j%3!=1:
                cv2.circle(plate,(u+1,v),int(h*.69),paint(tint*rnd.uniform(.49,.97)),-1)
    elif kind=="ring":
        cv2.circle(plate,xy,int(.36*r),paint(tint*.84),-1)
    elif kind=="button":
        for j in range(2):
            cv2.circle(plate,points(*xy,r*.33,phase+math.pi*j),int(r*.2),bright,-1)
    elif kind in ("cross","slot","fold"):
        for turn in range(2 if kind=="cross" else 1):
            theta=phase+turn*math.pi/2
            ends=[points(*xy,.86*r,theta+theta2) for theta2 in (0,math.pi)]
            cv2.line(plate,*ends,bright,max(2,round(r*rnd.uniform(.12,.5))))
    elif kind=="stud":
        cv2.ellipse(plate,points(*xy,.35*r,phase),(int(.46*r),int(.21*r)),
                    math.degrees(phase),0,360,bright,-1)
    else:
        raise ValueError(kind)
    grain=rnd.normal(0,rnd.uniform(1,12),(n,n,1)).astype(np.float32)
    plate=np.where(mask[:,:,None],plate+grain,0).clip(0,255).astype(np.uint8)
    combined=np.dstack((plate,mask))
    return cv2.resize(combined,(side,side),interpolation=cv2.INTER_AREA)


def overlay(frame,x,y,obj):
    m=len(obj)//2
    roi=frame[y-m:y+m+1,x-m:x+m+1]
    roi[:]=np.clip(roi*(1-obj[:,:,3:]/255.)+obj[:,:,:3],0,255).astype(np.uint8)


@dataclass(frozen=True)
class Field:
    index:int
    diameter:int
    step:int
    scenario:str
    clutter:str
    blur:int
    seed:int

    def frames(self):
        rnd=np.random.default_rng(self.seed)
        co=rnd.uniform(135,249)
        tint=np.array([co,co*rnd.uniform(.32,.62),co*rnd.uniform(.022,.091)],np.float32)
        # Two independent noise scales and illumination falling off towards one side.
        grain=rnd.normal(1,.039,(480,640)).astype(np.float32)
        grain*=cv2.resize(rnd.uniform(.89,1.1,(14,15)).astype(np.float32),(640,480))
        grain*=np.linspace(.93,1.07,640,dtype=np.float32)
        floor=np.clip(grain[:,:,None]*tint,0,255).astype(np.uint8)
        floor[:176]=paint(tint[0]*np.array([.96,.82,.62]))
        cv2.line(floor,(45,179),(55,465),paint(tint*.51),3)
        radius=.5*self.diameter
        phase=rnd.uniform(-math.pi,math.pi)
        shine=rnd.uniform(.37,.685)
        main=stencil(radius,"ball",tint,shine,phase,self.seed+2900)
        peer=stencil(radius+3,"ball",tint,shine,-phase,self.seed+5800)
        other=stencil(radius,self.clutter,tint,rnd.uniform(.29,.745),phase,self.seed+8700)
        direction=int(rnd.choice([-1,1]))
        # Horizontal slide with an off-axis component, plus small vertical jitter.
        base=int(rnd.integers(225,349))
        for t in range(10):
            dx=int(round(direction*self.step*(t-4)+1.75*math.sin(phase+.43*t))) if self.step else 0
            dy=int(round(.23*dx))+int(rnd.integers(-1,2))
            frame=cv2.copyMakeBorder(floor,0,0,100,100,cv2.BORDER_REPLICATE)[:,100-dx:740-dx].copy()
            if self.scenario in ("negative","mixed"):
                overlay(frame,441+dx,base+dy+34,other)
            truth=[]
            if self.scenario!="negative" and t<8 and not (self.index%7==0 and t==4):
                x,y=213+dx,base+dy
                cv2.ellipse(frame,(x+int(radius*.3),y+int(radius*.91)),(int(radius*.98),max(2,int(radius*.32))),
                            0,0,360,paint(tint*.65),-1)
                overlay(frame,x,y,main)
                truth.append((4,x,y,radius))
                if self.scenario=="pair":
                    overlay(frame,426+dx,310+dy,peer)
                    truth.append((4,426+dx,310+dy,radius+3))
            if self.blur:
                cv2.GaussianBlur(frame,(self.blur,3),self.blur/3.5,dst=frame)
            if (self.index+self.index//4)%8==1:
                # JPEG stress, similar to snapshots and with different intermediate colors.
                ok,data=cv2.imencode(".jpg",frame,[cv2.IMWRITE_JPEG_QUALITY,81])
                if not ok:
                    raise ValueError("JPEG fixture")
                frame=cv2.imdecode(data,cv2.IMREAD_COLOR)
            yield frame,truth


def independent():
    index=0
    for run in range(5):
        for d in (12,15,18,23,26,32,49):
            for step in (0,4,7,11,14):
                for j,scenario in enumerate(("mixed","negative","pair","solo")):
                    kind=("button","slot","cross","ring","fold","stud")[(run+d+step+(index//4)+j)%6]
                    blur=(0,3,5,0,3,0,3)[(index+run+step)%7]
                    yield Field(index,d,step,scenario,kind,blur,5070113+index)
                    index+=1
