"""Third, locked synthetic renderer. No scale in metres and no optical calibration.

A perforated shell with distributed light, sideways and overhead lights, random
orientations of the visible holes and blue light reflected from below. The dark
distractors include specular buttons and folds. Each clip includes 10 exposures.
"""
import math
from dataclasses import dataclass
import cv2
import numpy as np


def paint(bgr):
    return tuple(int(v) for v in np.clip(np.rint(bgr),0,255))


def stamp(diameter,carpet,rng,light,object_kind):
    zoom=5
    size=2*int(diameter*.82)+5
    grid=np.arange(size*zoom,dtype=np.float32)
    grid=(grid-(size*zoom-1)*.5)/(diameter*zoom*.5)
    x,y=np.meshgrid(grid,grid)
    rho=x*x+y*y
    z=np.sqrt(np.maximum(0.,1.-rho))
    angle=rng.uniform(0,2*math.pi)
    c,s=math.cos(angle),math.sin(angle)
    a,b=c*x-s*y,s*x+c*y
    shell=rho<=1.
    mat=carpet*np.array([.40,.31,.20],np.float32)+[4,6,8]
    beam=np.array([math.sin(light),-math.cos(light),rng.uniform(.25,1.05)],np.float32)
    beam/=np.linalg.norm(beam)
    lambert=np.maximum(0.,beam[0]*x+beam[1]*y+beam[2]*z)
    expo=rng.uniform(.4,1.)
    highlight=np.exp(-((x-beam[0]*.56)**2+(y-beam[1]*.56)**2)/rng.uniform(.022,.153))
    ambient=rng.uniform(.23,.67)
    if object_kind=="ball":
        rgb=(ambient+expo*lambert)[:,:,None]*mat
        rgb+=highlight[:,:,None]*np.array([68,61,52])*rng.uniform(.45,1.3)
        rgb+=np.maximum(0,y[:,:,None]-.55)**2*carpet*.45
        # Fibonacci directions on the sphere, rotated to change visible perforations.
        n=int(rng.integers(20,37))
        spin=rng.uniform(0,2*math.pi)
        hole=math.cos(rng.uniform(.119,.212))
        for k in range(n):
            latitude=2*(k+.5)/n-1
            u=math.sqrt(1-latitude*latitude)
            theta=k*2.3999632+spin
            direction=u*math.cos(theta)*a+latitude*b+u*math.sin(theta)*z
            rgb[direction>hole]=mat*.095
            t=direction>1.-(1.-hole)*rng.uniform(.45,.87)
            rgb[t]=carpet*rng.uniform(.38,.96) if rng.random()<.71 else mat*.11
    else:
        level=rng.uniform(.29,.89)
        rgb=np.ones((len(grid),len(grid),3),np.float32)*mat*level
        shine=carpet*rng.uniform(.17,.72)
        if object_kind=="snap":
            rgb[(np.abs(a)<.113)&(np.abs(b)<.75)]+=shine
            rgb[(np.abs(b)<.125)&(np.abs(a)<.75)]+=shine*.9
        elif object_kind=="buckle":
            rgb[(rho>.135)&(rho<.36)]+=shine
        elif object_kind=="fold":
            shell=(a*a+1.92*b*b<1)|((a-.71)**2+(b-.44)**2<.4)
            rgb+=np.maximum(0,np.cos(a*6+b*2))[:,:,None]*shine*.71
        elif object_kind=="shiny":
            rgb+=highlight[:,:,None]*shine
        elif object_kind=="button":
            for h in (-.26,.26):
                for w in (-.26,.26):
                    rgb[(a-h)**2+(b-w)**2<.021]=carpet*.84
        elif object_kind=="shoe":
            shell=(.47*a*a+1.36*b*b<1)
            rgb[(np.abs(b)<.58)&(np.cos(a*14)>.45)]+=shine*.86
        elif object_kind=="coin":
            rgb+=np.maximum(0.,a[:,:,None]+.25)*mat*.58
            rgb[(rho>.42)&(rho<.66)]+=shine*.36
        else:
            raise ValueError(object_kind)
    rgb+=rng.normal(0,6,(size*zoom,size*zoom,1))
    premultiplied=np.dstack((np.clip(rgb,0,255)*shell[:,:,None],255*shell)).astype(np.uint8)
    return cv2.resize(premultiplied,(size,size),interpolation=cv2.INTER_AREA)


def place(image,x,y,pixels):
    pad=len(pixels)//2
    region=image[y-pad:y+pad+1,x-pad:x+pad+1]
    region[:]=(pixels[:,:,:3]+region*(1-pixels[:,:,3:]/255.)).clip(0,255).astype(np.uint8)


@dataclass(frozen=True)
class Indoor:
    index:int
    diameter:int
    step:int
    scenario:str
    clutter:str
    blur:int
    light:int
    seed:int

    def frames(self):
        rng=np.random.default_rng(self.seed)
        b=rng.uniform(148.,250.)
        floor=b*np.array([1.,rng.uniform(.36,.6),rng.uniform(.012,.098)],np.float32)
        orientation=math.radians(self.light+rng.uniform(-13,13))
        bg=rng.normal(1,.05,(480,840)).astype(np.float32)
        cast=cv2.resize(rng.uniform(.78,1.14,(6,8)).astype(np.float32),(840,480),interpolation=cv2.INTER_CUBIC)
        bg=np.clip(bg[:,:,None]*cast[:,:,None]*floor,0,255).astype(np.uint8)
        row=int(rng.integers(155,222))
        bg[:row]=paint(floor[0]*np.array([.93,.82,.68]))
        cv2.line(bg,(335,row),(302,479),paint(floor*.72),2)
        primary=stamp(self.diameter,floor,rng,orientation,"ball")
        secondary=stamp(self.diameter+5,floor,rng,orientation,"ball")
        other=stamp(self.diameter,floor,rng,orientation,self.clutter)
        # Separate phase, lens blur and light do not depend on the predicted category.
        phase=rng.uniform(0,2*math.pi)
        sign=int(rng.choice((-1,1)))
        slope=rng.uniform(-.24,.24)
        primary_y=int(rng.integers(row+19,334))
        use_jpeg=rng.random()<.21
        quality=int(rng.integers(72,94))
        drop=rng.random()<.25
        for t in range(10):
            dx=round(sign*self.step*(t-4)+2.3*math.sin(phase+.59*t))
            dy=round(slope*dx+1.8*math.sin(phase+.85*t))
            image=bg[:,100-dx:740-dx].copy()
            truth=[]
            if self.scenario in ("negative","mixed"):
                place(image,457+dx,351+dy,other)
            if self.scenario!="negative" and t<8 and not (drop and t==3):
                x,y=183+dx,primary_y+dy
                r=self.diameter*.5
                cv2.ellipse(image,(x+round(.2*r),y+round(.92*r)),(round(1.18*r),round(.26*r)),
                            0,0,360,paint(floor*.69),-1)
                place(image,x,y,primary)
                truth.append((4,x,y,r))
                if self.scenario=="pair":
                    x,y=399+dx,322+dy
                    place(image,x,y,secondary)
                    truth.append((4,x,y,r+2.5))
            if self.blur==1:
                cv2.GaussianBlur(image,(3,3),.74,dst=image)
            elif self.blur:
                cv2.blur(image,(self.blur,1),dst=image)
            if use_jpeg:
                ok,bytes_=cv2.imencode(".jpg",image,[cv2.IMWRITE_JPEG_QUALITY,quality])
                if not ok:
                    raise ValueError("JPEG")
                image=cv2.imdecode(bytes_,cv2.IMREAD_COLOR)
            yield image,truth


def independent():
    i=0
    rng=np.random.default_rng(145606)
    for light in (-105,-70,-35,0,35,70,105):
        for d in (13,17,21,25,30,42):
            for step in (0,3,8,11,15):
                for kind in ("solo","negative","pair","mixed"):
                    item=rng.choice(("snap","buckle","shiny","fold","shoe","coin","button"))
                    blur=int(rng.choice((0,0,0,1,1,3,5)))
                    yield Indoor(i,d,step,kind,str(item),blur,light,61183+i)
                    i+=1
