"""Deterministic analytic scenes. No downloaded photographs. Units are pixels in BGR frames."""
import csv
import math
from pathlib import Path

import cv2
import numpy as np

SCENARIOS = ('clear','low_light','cast','occlusion','several','blur','moving','blue_floor',
             'distant','yellow_pipe','round_decoy','empty','glare','touching','busy','loss',
             'diagonal','muted','edge','blue_on_blue','saturated_carpet',
             'solid_toy','mixed','fast_pan')
# Reference-size crop for 320x240. The geometry test covers rescaling separately.
W, H = 320, 240
COLORS = ((0,0,0),(29,208,245),(42,43,228),(202,57,25))
LABELS = ('NONE','POLLEN','RED_NECTAR','BLUE_NECTAR')


def paint_ball(image, center, radius, base, phase, perforated=True):
    """Shaded sphere with perforations, shadows through holes and non-uniform highlights."""
    cx,cy=center
    cv2.ellipse(image,(cx+radius//5,cy+radius),(radius,max(2,radius//4)),0,0,360,(46,44,43),-1,cv2.LINE_AA)
    margin=radius+2
    x0,y0=max(0,cx-margin),max(0,cy-margin)
    patch=image[y0:cy+margin+1,x0:cx+margin+1]
    yy,xx=np.ogrid[:patch.shape[0],:patch.shape[1]]
    x=(xx+x0-cx)/radius
    y=(yy+y0-cy)/radius
    rr=x*x+y*y
    z=np.sqrt(np.maximum(0,1-rr))
    diffuse=np.clip(.44*z-.23*x-.32*y+.48,.32,1.20)
    glint=85*np.exp(-((x+.28)**2+(y+.42)**2)*36)
    color=np.clip(diffuse[...,None]*base+glint[...,None],0,255)
    rim=np.clip((1-rr)*radius*.8+.38,0,1)[...,None]
    patch[:]=patch*(1-rim)+color*rim
    if perforated and radius>=5:
        for a in range(6):
            phi=phase+a*math.pi/3
            hx=round(cx+radius*(.66*math.cos(phi)+.11*math.sin(phase*2)))
            hy=round(cy+radius*(.66*math.sin(phi)+.13*math.cos(phase)))
            hole=(max(1,round(radius*.12)),max(1,round(radius*.16)))
            cv2.ellipse(image,(hx,hy),hole,phi*180/math.pi,0,360,
                        tuple(int(v*.24+7) for v in base),-1,cv2.LINE_AA)
        if radius>=10:
            middle=(round(cx+.26*radius*math.sin(phase)),round(cy+.27*radius*math.cos(phase*1.7)))
            cv2.circle(image,middle,round(.145*radius),tuple(int(v*.17) for v in base),-1,cv2.LINE_AA)


def sequence(kind, index, split=17, frames=6):
    """New seed for each scene. No neighboring frames cross the training/test split."""
    seed=split*100000+SCENARIOS.index(kind)*1000+index
    rng=np.random.default_rng(seed)
    base=(149,143,139) if kind!='blue_floor' else (191,115,67)
    if kind=='busy':
        base=(87,106,69) if index%2 else (110,105,115)
    if kind=='blue_on_blue':
        base=(180,70+index%5,35+4*(index%6))
    if kind=='saturated_carpet':
        base=(155+index*6,61,5)
    canvas=np.full((H,W,3),base,np.uint8)
    cv2.line(canvas,(0,65),(W,71),(65,66,65),2)
    cv2.line(canvas,(70,0),(83,H),(92,91,89),1)
    cv2.line(canvas,(0,13),(W,13),(210,221,220),6)
    # Competing walls, alliance tape and a TU15 pipe remain present in negative scenes.
    cv2.rectangle(canvas,(3,17),(10,150),(184,59,37),-1)
    cv2.rectangle(canvas,(123,21),(290,25),(25,36,189),-1)
    if kind in ('yellow_pipe','busy','empty','round_decoy'):
        for x in (20,36,51):
            cv2.rectangle(canvas,(x,33),(x+5,142),(29,200,237),-1)
        cv2.ellipse(canvas,(37,36),(29,6),0,0,360,(33,218,230),4,cv2.LINE_AA)
        cv2.rectangle(canvas,(257,154),(299,196),COLORS[1+(index%3)],-1)
    if kind in ('empty','round_decoy','busy'):
        cv2.circle(canvas,(109,183),int(rng.integers(9,26)),COLORS[1+(index+1)%3],-1,cv2.LINE_AA)
        cv2.ellipse(canvas,(178,52),(28,11),0,0,360,COLORS[1+(index+2)%3],-1,cv2.LINE_AA)
    if kind=='busy':
        for _ in range(20):
            x=int(rng.integers(0,W)); y=int(rng.integers(100,H))
            cv2.line(canvas,(x,y),(x+int(rng.integers(3,42)),y+8),COLORS[int(rng.integers(1,4))],2)
    texture=rng.normal(0,3.0,(H,W,1))
    ambient=.84+.13*np.arange(W)/W+.08*rng.random()
    canvas=np.clip(canvas.astype(np.float32)*ambient[None,:,None]+texture,0,255).astype(np.uint8)
    code=1+index%3
    rad=int(rng.integers(11,34))
    focus=(int(rng.integers(98,226)),int(rng.integers(92,184)))
    targets=[(code,*focus,rad)]
    if kind in ('several','moving','cast','blue_floor','glare','muted','blue_on_blue','saturated_carpet'):
        targets=[(1+(index+j)%3, x+int(rng.integers(-7,8)),int(rng.integers(88,185)),
                  int(rng.integers(8,29))) for j,x in enumerate((69,159,244))]
    elif kind=='distant':
        # Diameter 305 px * (7.1 or 9.1) cm / 200 cm, plus size/foreshortening variation.
        targets=[(1+(index+j)%3, x,90+5*j,
                  round((5.4 if (index+j)%3==0 else 6.95)*rng.uniform(.78,1.12)))
                 for j,x in enumerate((79,136,196,256))]
    elif kind=='touching':
        targets=[(code,107,125,21),(code,146,128,21),(1+index%2,219,140,18)]
    elif kind=='diagonal':
        phi=math.radians(28+8*index)
        targets=[(code,109,112,20),(code,109+round(34*math.cos(phi)),112+round(34*math.sin(phi)),18)]
    elif kind=='edge':
        targets=[(code,308,100,14),(1+index%2,97,228,16)]
    elif kind in ('round_decoy','empty','solid_toy'):
        targets=[]
    elif kind=='mixed':
        targets=[(code,220,134,22)]
    elif kind=='fast_pan':
        targets=[(code,145,142,10+index),(1+index%2,242,103,12)]
    elif kind in ('yellow_pipe','busy'):
        targets=[(code,197,142,16+index%11)]
    light=(1,1,1)
    if kind=='low_light':
        light=(.35+.05*(index%6),)*3
    elif kind=='cast':
        light=(1.18,.82,.65) if index%2 else (.70,.90,1.23)
    elif kind=='glare':
        light=(1.48,1.45,1.39)
    jitter=rng.uniform(.87,1.10,(4,3))
    for f in range(frames):
        image=canvas.copy()
        labels=[]
        dx=round((f-2.5)*8) if kind=='moving' else round((f-2.5)*16) if kind=='fast_pan' else (f%3)-1
        dy=int(round(4*math.sin(f))) if kind=='moving' else f%2
        if kind in ('moving','fast_pan'):
            image=cv2.warpAffine(image,np.float32([[1,0,dx],[0,1,dy]]),(W,H),borderMode=cv2.BORDER_REFLECT)
        if kind in ('solid_toy','mixed'):
            paint_ball(image,(94+dx,128+dy),14+index*2,np.array(COLORS[code])*jitter[0],0,False)
        if not (kind=='loss' and 2<=f<=4):
            for j,(label,x,y,r) in enumerate(targets):
                cx,cy=x+dx,y+dy
                paint_ball(image,(cx,cy),r,np.array(COLORS[label])*jitter[j],f*.15+j+index*.21)
                if kind=='occlusion':
                    cut=round(r*(.24+.14*(index%4)))
                    cv2.rectangle(image,(cx-r-5,cy+cut),(cx+r+4,cy+r+6),(91,91,89),-1)
                labels.append((label,cx,cy,r))
        image=np.clip(image.astype(np.float32)*np.array(light,dtype=np.float32),0,255).astype(np.uint8)
        if kind in ('blur','moving','low_light','distant','glare'):
            if kind=='blur' and index%2:
                image=cv2.filter2D(image,-1,np.ones((1,7),np.float32)/7)
            else:
                image=cv2.GaussianBlur(image,(5,5),1.65 if kind=='blur' else .74)
        if kind=='low_light':
            image=cv2.add(image,rng.normal(0,3,image.shape).astype(np.int16),dtype=cv2.CV_8U)
        if kind=='fast_pan':
            image=cv2.filter2D(image,-1,np.ones((1,11),np.float32)/11)
        if kind=='muted':
            grey=cv2.cvtColor(cv2.cvtColor(image,cv2.COLOR_BGR2GRAY),cv2.COLOR_GRAY2BGR)
            alpha=.53+.05*(index%8)
            image=cv2.addWeighted(image,alpha,grey,1-alpha,0)
        yield f'{kind}_{index:02d}_{f}', image, labels


def export(folder):
    folder.mkdir(parents=True,exist_ok=True)
    with (folder/'labels.csv').open('w',newline='',encoding='utf-8') as out:
        w=csv.writer(out,lineterminator='\n')
        w.writerow(['image','scenario','split','width','height','class','cx','cy','radius'])
        for j,kind in enumerate(SCENARIOS):
            for name,frame,labels in sequence(kind,j%9,split=41,frames=2):
                if not cv2.imwrite(str(folder/(name+'.png')),frame,[cv2.IMWRITE_PNG_COMPRESSION,8]):
                    raise OSError(name)
                for k,x,y,r in labels or [(0,'','','')]:
                    w.writerow([name+'.png',kind,'example',W,H,LABELS[k],x,y,r])


if __name__=='__main__':
    cv2.setNumThreads(1)
    export(Path(__file__).resolve().parents[2]/'data'/'vision'/'season')
