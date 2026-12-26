"""Offline synthetic masks. No robot, no camera or image files required."""
import sys
from pathlib import Path
import numpy as np
import cv2
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "limelight"))
import black_balls as bb

def scene(w=320):
    return np.full((w*3//4, w, 3), (165, 77, 21), np.uint8)

def ball(a,x,y,r):
    cv2.circle(a,(x,y),r,(27,27,26),-1)

cases=0
def test(a,n,name):
    global cases
    first, _, values=bb.runPipeline(a,[])
    got=(int(values[4]>0)+int(values[7]>0))
    assert len(values)==8 and values[:2]==[7301,cases+1] and got==n, (name,values)
    assert (first.size>0)==(n>0)
    cases+=1
    return values

test(scene(),0,"blue only")
a=scene()
ball(a,90,150,18)
cv2.circle(a,(87,145),6,(248,248,248),-1)
v=test(a,1,"glint")
assert v[2]<0 and abs(v[3]-150/240)<.02
a=scene()
cv2.ellipse(a,(120,147),(68,14),18,0,360,(18,17,18),-1)
cv2.circle(a,(245,132),30,(52,24,7),-1)
test(a,0,"shadow")
a=scene()
cv2.rectangle(a,(50,105),(100,155),(22,22,22),-1)
cv2.rectangle(a,(151,106),(290,160),(22,22,22),-1)
test(a,0,"rectangles")
a=scene()
ball(a,160,17,14)
ball(a,2,96,14)
ball(a,170,130,2)
test(a,0,"edge/ROI/noise")
a=scene()
ball(a,100,140,16)
ball(a,201,167,24)
v=test(a,2,"pair")
assert v[2]>0 and v[5]<0
a=scene()
ball(a,100,140,20)
ball(a,138,140,20)
test(a,2,"touching")
a=scene(640)
ball(a,240,230,13)
test(a,1,"resolution change")
a=scene()
a[:]=(173,175,170)
ball(a,140,125,25)
test(a,0,"not on floor")
a=scene()
for x,color in [(70,(0,0,220)),(140,(0,230,240)),(220,(215,210,218))]:
    cv2.circle(a,(x,150),20,color,-1)
test(a,0,"other colours")
a=scene()
cv2.rectangle(a,(40,80),(260,210),(190,190,190),-1)
ball(a,160,145,18)
test(a,0,"ramp")
for width in [320,640]:
    for radius in [int(width*.034),int(width*.14)]:
        a=scene(width)
        a[:]=(213,61,33)
        x,y=width//2,width//2
        cv2.circle(a,(x,y),radius,(73,23,20),-1)
        cv2.ellipse(a,(x,y-radius//2),(int(.76*radius),int(.39*radius)),0,0,360,(149,71,100),-1)
        for dx,dy in [(-.4,-.38),(.28,-.24),(.05,.33)]:
            cv2.circle(a,(int(x+dx*radius),int(y+dy*radius)),max(1,radius//7),(172,44,26),-1)
        rng=np.random.RandomState(73)
        a=np.clip(a.astype(np.int16)+rng.randint(-9,10,a.shape),0,255).astype(np.uint8)
        v=test(a,1,"blue cast and holes")
        assert abs(v[2])<.04 and abs(v[4]-2*radius/width)<.04
a=scene(640)
a[:]=(212,61,33)
cv2.circle(a,(303,297),86,(78,23,12),-1)
test(a,0,"round blue carpet shadow")
bb.SHOW_MASK=True
a=scene()
ball(a,190,148,20)
assert test(a,1,"diagnostic mask")[2]>0
bb.SHOW_MASK=False
print("SnapScript PASS",cases,"scenes")

if len(sys.argv)==2:
    with open(sys.argv[1], "w", encoding="ascii") as f:
        for i in range(41):
            image=scene()
            if 6<=i<22:
                n=min(10,i-6)
                ball(image,160,108+8*n,11+n)
            _,_,out=bb.runPipeline(image,[])
            f.write(",".join(map(str,out))+"\n")
