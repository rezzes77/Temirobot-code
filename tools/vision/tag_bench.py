"""Desktop only. Synthesise 36h11 camera pixels and measure OpenCV pose error.
No device access. Not an implementation of Limelight's proprietary detector.
"""
import argparse
from collections import defaultdict
import hashlib
import json
import math
from pathlib import Path
import time

import cv2
import numpy as np

ROOT=Path(__file__).resolve().parents[2]
CONFIG=ROOT/'limelight/next-config.json'
SIDE_CM=3.25*2.54
OFFSET_CM=np.array([-6.50,-2.75,2.75,6.50])*2.54
DICTIONARY=cv2.aruco.getPredefinedDictionary(cv2.aruco.DICT_APRILTAG_36h11)
MARKERS={i:cv2.aruco.generateImageMarker(DICTIONARY,i,128) for i in range(30,46)}
# OpenCV camera axes +right, +down, +forward. Clockwise from top left.
SQUARE=np.array([[-1.,-1.,0],[1.,-1.,0],[1.,1.,0],[-1.,1.,0]])*SIDE_CM/2
SEED=260192
OUTPUT=ROOT/'data/vision/tags_benchmark.json'
cv2.setNumThreads(1)


def intrinsic(width):
    # Illustrative full-frame pinhole, proportional to the team's 4:3 reference.
    f=width/1280
    return np.array([[1221.445*f,0,(637.226+.5)*f-.5],[0,1223.398*f,(502.549+.5)*f-.5],[0,0,1.]])


def transform(angle,tilt,pitch):
    a,b,c=map(math.radians,(angle,tilt,pitch))
    return (cv2.Rodrigues(np.array([0.,0.,a]))[0] @ cv2.Rodrigues(np.array([0.,b,0.]))[0]
            @ cv2.Rodrigues(np.array([c,0.,0.]))[0])


def project(points,k,r,t):
    camera=(r@points.T).T + t
    xy=camera@k.T
    return xy[:,:2]/xy[:,2:3]


def paint(image,marker,uv):
    # Anti-alias in a small local ROI only. White border belongs to the background.
    h,w=image.shape
    x0,y0=np.maximum(np.floor(uv.min(axis=0)).astype(int)-2,0)
    x1,y1=np.minimum(np.ceil(uv.max(axis=0)).astype(int)+3,(w,h))
    if x1<=x0 or y1<=y0:
        return
    src=np.float32([[-.5,-.5],[127.5,-.5],[127.5,127.5],[-.5,127.5]])
    dst=np.float32((uv-(x0,y0)+.5)*3-.5)
    tr=cv2.getPerspectiveTransform(src,dst)
    large=cv2.warpPerspective(marker,tr,((x1-x0)*3,(y1-y0)*3),flags=cv2.INTER_LINEAR,borderValue=255)
    patch=cv2.resize(large,(x1-x0,y1-y0),interpolation=cv2.INTER_AREA)
    image[y0:y1,x0:x1]=np.minimum(image[y0:y1,x0:x1],patch)


def synth(width,distance,index):
    gen=np.random.default_rng(SEED+index+int(distance)*41)
    first=30+(index%4)*4
    # Every class faces both up and down. Include pitch, slant, and incomplete stickers.
    roll=gen.uniform(-13,13) + (180 if (index//4)%2 else 0)
    tilt=gen.uniform(-29,29)
    pitch=gen.uniform(-16,16)
    t=np.array([gen.uniform(-.075,.075)*distance,gen.uniform(-.085,.085)*distance,distance])
    k=intrinsic(width)
    r=transform(roll,tilt,pitch)
    image=np.full((width*3//4,width),255,np.uint8)
    centers={}
    for j,d in enumerate(OFFSET_CM):
        if index%6==4 and j==1 or index%6==5 and j>1:
            continue
        origin=np.array([d,0.,0.])
        obj=SQUARE+origin
        quad=project(obj,k,r,t)
        assert quad[:,0].min()>0 and quad[:,1].min()>0 and quad[:,0].max()<width and quad[:,1].max()<len(image)
        paint(image,MARKERS[first+j],quad)
        centers[first+j]=r@origin+t
    # Generate in the same order across resolutions, then add independent sensor noise.
    if index%4:
        image=cv2.GaussianBlur(image,(3,3),.38+.08*(index%4))
    image=np.clip(image*gen.uniform(.56,.86)+gen.uniform(4.,25.)+
                  gen.normal(0,2.3,image.shape),0,255).astype(np.uint8)
    return image,first,centers,t,roll


def pose(xyz,uv,k):
    ok,rv,tv=cv2.solvePnP(xyz,uv,k,None,flags=cv2.SOLVEPNP_IPPE)
    if not ok or not np.isfinite(tv).all() or tv[2,0]<=0:
        return None
    _,tv=cv2.solvePnPRefineLM(xyz,uv,k,None,rv,tv)
    return tv[:,0]


def pipeline(width,distance,index,detector):
    image,first,expected,t,roll=synth(width,distance,index)
    k=intrinsic(width)
    begin=time.perf_counter_ns()
    corners,ids,_=detector.detectMarkers(image)
    hits,objects,pixels,err,unknown=[],[],[],[],[]
    for label,poly in zip([] if ids is None else ids[:,0],corners):
        i=int(label)
        if i not in expected:
            unknown.append(i)
            continue
        uv=poly[0].astype(float)
        where=pose(SQUARE,uv,k)
        if where is None:
            continue
        offset=uv.mean(axis=0)-np.array([width/2,len(image)/2])
        row=dict(fID=i,fam='36h11',ta=cv2.contourArea(poly)*100/image.size,txp=float(offset[0]),typ=float(offset[1]),
                 t6t_cs=(where*.01).tolist()+[0.,0.,0.],pts=uv.tolist())
        hits.append(row)
        err.append(float(np.linalg.norm(where-expected[i])))
        objects.extend(SQUARE+[OFFSET_CM[i-first],0.,0.])
        pixels.extend(uv)
    dt=(time.perf_counter_ns()-begin)/1e6
    # Offline reference only. A joint solve uses the full layout and all visible corners.
    joint=naive=wrong=None
    if len(hits)>=2:
        xyz,uv=np.array(objects),np.array(pixels)
        where=pose(xyz,uv,k)
        if where is not None:
            joint=float(np.linalg.norm(where-t))
            naive=float(np.linalg.norm(np.mean([i['t6t_cs'][:3] for i in hits],axis=0)*100-t))
            wrong=float(np.linalg.norm(pose(2*xyz,uv,k)-t))
    return (dict(pID=2,pipelineType='Fiducial',v=int(bool(hits)),Fiducial=hits,cl=3,tl=12,
                 truth=dict(first=first,t=t.tolist(),width=width,count=len(expected),roll=roll)),
            err,unknown,dt,joint,naive,wrong)


class Trial:
    def __init__(self):
        self.expected=self.fp=self.detected=self.frames=self.two=0
        self.single=[]; self.times=[]; self.joint=[]; self.naive=[]; self.wrong=[]

    def add(self,packet,err,unknown,dt,joint,naive,wrong):
        self.frames+=1
        self.expected+=packet['truth']['count']
        self.detected+=len(err)
        self.fp+=len(unknown)
        self.single+=err
        self.times.append(dt)
        if joint is not None:
            self.two+=1
            self.joint.append(joint)
            self.naive.append(naive)
            self.wrong.append(wrong)

    def summary(self):
        def pct(items,q=95):
            return float(round(np.percentile(items,q),4)) if items else None
        return dict(frames=self.frames,expected=self.expected,detected=self.detected,fp=self.fp,
                    recall=round(self.detected/self.expected,5),atLeastTwo=self.two,
                    singleP95Cm=pct(self.single),jointP95Cm=pct(self.joint),meanCentersP95Cm=pct(self.naive),
                    wrongScaleP50Cm=pct(self.wrong,50),p95DetectAndPoseMs=pct(self.times))


def compare(sink=None):
    params=cv2.aruco.DetectorParameters()
    params.cornerRefinementMethod=cv2.aruco.CORNER_REFINE_SUBPIX
    params.cornerRefinementWinSize=3
    detector=cv2.aruco.ArucoDetector(DICTIONARY,params)
    rows=defaultdict(Trial)
    n=0
    for width in (320,640,960):
        for distance in (80,140,220):
            for index in range(24):
                result=pipeline(width,distance,index,detector)
                n+=1
                for key in ('all',str(width),f'{width}x{distance}'):
                    rows[key].add(*result)
                if sink:
                    json.dump(dict(result[0],ts=1000+60*n),sink,separators=(',',':'),allow_nan=False)
                    sink.write('\n')
    return {k:v.summary() for k,v in rows.items()}


def check_configuration():
    config=json.loads(CONFIG.read_text(encoding='utf-8'))
    colors,tags=config['colors'],config['tags']
    assert config['device']=='limelight' and config['reservedSlots']==[0,9]
    assert (colors['slot'],tags['slot'],config['pollHz'],config['maxAgeMs'])==(1,2,30,180)
    assert colors['signature']==7602 and colors['size']==[320,240]
    assert colors['scriptSha256']==hashlib.sha256((CONFIG.parent/colors['script']).read_bytes()).hexdigest()
    assert tags['family']=='36h11' and abs(tags['markerMm']-SIDE_CM*10)<1e-6
    assert tags['ids']==list(range(30,46)) and not tags['fixedFieldMap']


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--packets',type=Path)
    parser.add_argument('--save',type=Path)
    parser.add_argument('--check',action='store_true')
    args=parser.parse_args()
    check_configuration()
    if args.packets:
        with args.packets.open('w',encoding='utf-8') as f:
            report=compare(f)
    else:
        report=compare()
    for k,r in report.items():
        print('Tag',k,r['detected'],'/',r['expected'],'joint frames',r['atLeastTwo'],
              'mean / joint p95 cm',r['meanCentersP95Cm'],r['jointP95Cm'],'p95 ms',r['p95DetectAndPoseMs'])
    if args.check:
        ref=json.loads(OUTPUT.read_text(encoding='utf-8'))
        assert report['all']['fp']==0 and report['all']['frames']==216
        for w in ('320','640','960'):
            assert report[w]['detected']>=ref['results'][w]['detected']-8
        assert report['640']['recall']>.85 and report['640']['jointP95Cm']<4
        assert report['960']['jointP95Cm']<report['960']['meanCentersP95Cm']
        assert report['960']['wrongScaleP50Cm']>100
    if args.save:
        args.save.write_text(json.dumps(dict(seed=SEED,opencv=cv2.__version__,results=report),
                             indent=2,sort_keys=True,allow_nan=False)+'\n',encoding='utf-8')
    print('TagBench PASS synthetic images -> 36h11 -> pose (OpenCV desktop only)')


if __name__=='__main__':
    main()
