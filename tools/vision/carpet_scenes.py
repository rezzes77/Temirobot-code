"""Independent, labelled synthetic blue-floor stress scenes. No external media.

Geometry, shell shading, hole positions, carpet texture and seeds differ from season_scenes.
A sequence is a sampling unit. These are software perturbations, not measured arena conditions.
"""
import math
import cv2
import numpy as np

# Fixed before deciding on mask parameters. Never mix splits during a sequence.
TUNE = 380531
TEST = 641297
W, H = 320, 240
CASES = ('worn','ordinary','similar','very_close','high_saturation','glare','low_light',
         'distant','partial','moving','noise','compression','solid','printed','dark_ball',
         'stripes','empty','striped_floor')
NEGATIVE = ('solid','printed','dark_ball','stripes','empty')
DURATION = 5
REPLICAS = 24


def bgr(hue,sat,value):
    pixel=np.uint8([[[hue,sat,value]]])
    return tuple(int(x) for x in cv2.cvtColor(pixel,cv2.COLOR_HSV2BGR)[0,0])


def carpet(rng,kind,sphere):
    # One dominant hue and a slow independent change of brightness across the image.
    low,high={'worn':(125,166),'ordinary':(165,195),'similar':(194,212),
              'very_close':(214,231),'high_saturation':(237,255)}.get(kind,(152,240))
    sat=int(rng.integers(low,high))
    hue=int(rng.integers(107,123))
    if kind in ('very_close','similar'):
        hue=sphere[0]+int(rng.integers(-2,3))
    if kind=='very_close':
        sat=max(0,min(255,sphere[1]+int(rng.integers(-4,5))))
    value=int(rng.integers(116,207))
    image=np.empty((H,W,3),dtype=np.uint8)
    image[:]=bgr(hue,sat,value)
    if kind=='striped_floor':
        image[:,W//2:]=bgr(hue+6,max(80,sat-34),value+20)
    for x in (41,174,282):
        cv2.line(image,(x,0),(x-14,H),bgr(hue,sat,int(.79*value)),1)
    cv2.line(image,(0,96),(W,88),bgr(hue,min(255,sat+3),int(.84*value)),2)
    cv2.line(image,(5,0),(23,H),(212,216,223),6)
    cv2.rectangle(image,(0,0),(W,24),(87,90,90),-1)
    cv2.line(image,(0,24),(W,24),(223,223,231),3)
    cv2.line(image,(92,6),(267,11),bgr(116,228,201),4)
    # Long shadow and a slow illumination ramp, with no clipping of dark material.
    xx,yy=np.meshgrid(np.linspace(-1,1,W,dtype=np.float32),np.linspace(-1,1,H,dtype=np.float32))
    light=.92+rng.uniform(-.14,.14)*xx+rng.uniform(-.13,.13)*yy
    shadow=np.exp(-((yy-.55*xx-rng.uniform(-.8,.3))/.23)**2)
    light-=rng.uniform(.08,.29)*shadow
    rough=rng.normal(0,1.9 if kind!='noise' else 5,(H,W,1)).astype(np.float32)
    value=image.astype(np.float32)*light[...,None]+rough
    image=np.clip(value,0,255).astype(np.uint8)
    if kind=='stripes':
        for _ in range(19):
            px=int(rng.integers(0,W));py=int(rng.integers(25,H))
            tint=bgr(int(rng.integers(105,122)),int(rng.integers(154,251)),int(rng.integers(85,243)))
            cv2.line(image,(px,py),(px+int(rng.integers(-31,30)),py+int(rng.integers(6,55))),
                     tint,int(rng.integers(1,5)),cv2.LINE_AA)
    return image


def sphere_patch(image,cx,cy,r,shell,phase,shape,azimuth):
    """Projected analytic sphere. A ring of inclined holes and an off-centre aperture."""
    tint=np.array(shell,dtype=np.float32)
    cv2.ellipse(image,(cx+r//4,cy+r),(r+2,max(2,r//4)),-6,0,360,(51,44,28),-1,cv2.LINE_AA)
    x0,y0=cx-r-1,cy-r-1
    crop=image[y0:cy+r+2,x0:cx+r+2]
    ys,xs=np.mgrid[-r-1:r+2,-r-1:r+2].astype(np.float32)/r
    rsq=xs*xs+ys*ys
    z=np.sqrt(np.maximum(0,1-rsq))
    cos,sin=math.cos(azimuth),math.sin(azimuth)
    lx=cos*xs+sin*ys
    ly=cos*ys-sin*xs
    diffuse=np.maximum(0.,.62*z-.40*lx-.30*ly)
    rgb=tint*(.45+.78*diffuse[...,None])
    rgb+=np.exp(-40*((lx+.32)**2+(ly+.21)**2))[...,None]*43
    if shape!='solid':
        dots=np.zeros_like(z)
        for i in range(7):
            a=i*math.tau/7+phase
            px=.59*math.cos(a)+.08*math.sin(phase)
            py=.62*math.sin(a)+.055*math.cos(phase)
            dx,dy=xs-px,ys-py
            radial=dx*math.cos(a)+dy*math.sin(a)
            lateral=dy*math.cos(a)-dx*math.sin(a)
            d2=(radial/.119)**2+(lateral/.163)**2
            dots=np.maximum(dots,np.clip((1-d2)*r*.08+.45,0,1))
        center=(xs-.18*math.cos(phase))**2+(ys+.18*math.sin(phase))**2
        dots=np.maximum(dots,np.clip((.024-center)*r*3.7+.45,0,1))
        rgb=rgb*(1-.79*dots[...,None])+3*dots[...,None]
    alpha=np.clip((1-rsq)*r*.6+.5,0,1)[...,None]
    crop[:]=np.clip(rgb*alpha+crop*(1-alpha),0,255).astype(np.uint8)


def sequence(kind,index,split):
    rng=np.random.default_rng(np.random.SeedSequence([split,CASES.index(kind),index]))
    shell=(int(rng.integers(110,119)),int(rng.integers(211,235)),int(rng.integers(167,236)))
    canvas=carpet(rng,kind,shell)
    r=int(rng.integers(5,9) if kind=='distant' else rng.integers(13,29) if kind in NEGATIVE else rng.integers(8,29))
    x=int(rng.integers(93,227));y=int(rng.integers(80,181))
    azimuth=rng.uniform(-1.8,1.8)
    angle=rng.uniform(0,math.tau)
    gain=rng.uniform(.42,.66) if kind=='low_light' else rng.uniform(1.20,1.50) if kind=='glare' else 1.
    for step in range(DURATION):
        cx=x+(step-2)*(9 if kind=='moving' else 2)
        cy=y+round(math.sin(step+.5)*2)
        frame=canvas.copy()
        if kind=='printed':
            cv2.circle(frame,(cx,cy),r,bgr(*shell),-1,cv2.LINE_AA)
            if index%2:
                cv2.line(frame,(cx-r,cy-2),(cx+r,cy+2),(127,79,35),1)
        elif kind not in ('stripes','empty'):
            tint=bgr(*shell) if kind!='dark_ball' else (32,29,27)
            sphere_patch(frame,cx,cy,r,tint,angle+.23*step,kind,azimuth)
        if kind=='partial':
            cv2.rectangle(frame,(cx-r-5,cy+int(r*.47)),(cx+r+5,cy+r+3),(77,76,81),-1)
        if gain!=1:
            frame=cv2.convertScaleAbs(frame,alpha=gain)
        if kind=='moving':
            frame=cv2.filter2D(frame,-1,np.ones((1,5),np.float32)*.2)
        else:
            frame=cv2.GaussianBlur(frame,(3,3),.6)
        if kind in ('noise','low_light'):
            noise=rng.normal(0,3 if kind=='low_light' else 6,frame.shape).astype(np.int16)
            frame=cv2.add(frame,noise,dtype=cv2.CV_8U)
        if kind=='compression':
            ok,data=cv2.imencode('.jpg',frame,[cv2.IMWRITE_JPEG_QUALITY,76])
            if not ok:
                raise RuntimeError('JPEG encoder')
            frame=cv2.imdecode(data,cv2.IMREAD_COLOR)
        truth=[] if kind in NEGATIVE else [(3,cx,cy,r)]
        yield frame,truth
