"""Head-to-head detector benchmark. Python, OpenCV and NumPy only. All source scenes are synthetic."""
import argparse
import collections
import csv
import hashlib
import json
import math
import os
from pathlib import Path
import platform
import statistics
import sys
import time
for k in ('OPENBLAS_NUM_THREADS','OMP_NUM_THREADS','VECLIB_MAXIMUM_THREADS'):
    os.environ[k]='1'
import cv2
import numpy as np

import season_scenes as scenes

ROOT=Path(__file__).resolve().parents[2]
sys.path.insert(0,str(ROOT/'limelight'))
import biobuzz as detector

cv2.setNumThreads(1)
TRAIN=11
VALIDATE=23
TEST=89
METHODS=('HSV','Contours','Morphology','Tracking','MLP','SplitMLP','NoHoles','SplitTrack','SnapScript')
DEFAULT=ROOT/'data/vision/season_benchmark.json'


def acceptable(candidate,truth):
    k,x,y,r = candidate[:4]
    label,u,v,rad=truth
    return k==label and .60*rad <= r <= 1.45*rad and (x-u)**2+(y-v)**2 <= max(2.5,.40*rad)**2


def match(detected,truth):
    # One prediction cannot consume two labels, even if their disks overlap.
    costs=sorted(((d[1]-t[1])**2+(d[2]-t[2])**2,i,j) for i,d in enumerate(detected)
                  for j,t in enumerate(truth) if acceptable(d,t))
    taken,used,dist=set(),set(),[]
    for cost,i,j in costs:
        if i not in taken and j not in used:
            taken.add(i)
            used.add(j)
            dist.append(math.sqrt(cost))
    return taken,used,dist


def fit():
    # Candidate classifier (7 -> 8 tanh -> 1 sigmoid). Training split never enters validation or test.
    pairs=[]
    for kind in scenes.SCENARIOS:
        for i in range(6):
            for _,img,labels in scenes.sequence(kind,i,TRAIN,frames=2):
                candidates=[]
                detector._detect(img,collect=candidates,split=False)
                hits,_,_=match(candidates,labels)
                for index,c in enumerate(candidates):
                    pairs.append((c[-1],float(index in hits)))
    x=np.array([p[0] for p in pairs])
    y=np.array([p[1] for p in pairs]).reshape(-1,1)
    mean,sd=x.mean(0),x.std(0)+.0001
    z=(x-mean)/sd
    rng=np.random.default_rng(733)
    w=rng.normal(0,.5,(7,8))
    b=np.zeros(8)
    o=rng.normal(0,.3,(8,1))
    a=0.
    weights=np.where(y>0,.5/y.mean(),.5/(1-y.mean()))
    for _ in range(360):
        hid=np.tanh(z@w+b)
        pred=1/(1+np.exp(-(hid@o+a)))
        d=(pred-y)*weights/len(y)
        d_hidden=(d@o.T)*(1-hid**2)
        o-=.08*(hid.T@d)
        a-=.08*d.sum()
        w-=.08*(z.T@d_hidden)
        b-=.08*d_hidden.sum(0)
    def predict(v):
        logit=float(np.tanh(((np.array(v)-mean)/sd)@w+b)@o[:,0])+a
        return 1/(1+math.exp(-logit))
    return predict,dict(candidates=len(y),positives=int(y.sum()),negative=int(len(y)-y.sum()),parameters=73)


def hsv_only(img):
    output=[]
    for k,mask in enumerate(detector._masks(cv2.cvtColor(img,cv2.COLOR_BGR2HSV)),1):
        n,_,stats,centers=cv2.connectedComponentsWithStats(mask)
        for i in range(1,n):
            left,top,w,h,area=stats[i]
            if area>=15 and min(w,h)>=5 and max(w,h)<.57*img.shape[1]:
                output.append((k,centers[i,0],centers[i,1],max(w,h)*.5))
    return output


def decode(packet):
    assert len(packet)==32 and packet[0]==7602 and packet[31]==-packet[1]
    assert sum(packet[10:13])==packet[2] and packet[13]==min(4,packet[2])
    if packet[14] & 3:
        return []
    out=[]
    for j in (3,16,21,26)[:packet[13]]:
        k,u,v,d,q=packet[j:j+5]
        assert k in (1,2,3) and .5<=q<=1 and 0<u<1 and 0<v<1 and 0<d<=.56
        out.append((k,u*packet[8]-.5,v*packet[9]-.5,d*packet[8]/2,q))
    return out


def measure(method,frame,learned,history):
    if method=='HSV':
        return hsv_only(frame),[],None
    if method=='SnapScript':
        _,_,packet=detector.runPipeline(frame,[])
        return decode(packet),[],packet
    scorer=learned if method in ('MLP','SplitMLP') else detector._quality
    if method=='NoHoles':
        scorer=lambda features:detector._quality(features[:6]+(.35,))
    detected,flags=detector._detect(frame,morph=method=='Morphology',scoring=scorer,
                split=method in ('SplitTrack','SplitMLP','NoHoles'))
    if flags & 3:
        return [],[],None
    if method in ('Tracking','SplitTrack','SplitMLP','NoHoles'):
        detected,history=detector._tracked(detected,history)
    return detected,history,None


class Stats:
    def __init__(self):
        self.tp=self.fp=self.fn=self.frames=self.empty_fp=self.exact=self.flips=self.adjacent=0
        self.times=[]
        self.errors=[]
        self.before=None

    def add(self,found,labels,elapsed=None,first=False):
        hits,_,dist=match(found,labels)
        self.frames+=1
        self.tp+=len(hits)
        self.fn+=len(labels)-len(hits)
        self.fp+=len(found)-len(hits)
        self.exact+=len(hits)==len(found)==len(labels)
        self.empty_fp+=int(not labels and bool(found))
        e=(len(found)-len(labels), tuple(sorted(d[0] for d in labels)))
        if not first and self.before is not None and self.before[1]==e[1]:
            self.flips+=int(self.before[0]!=e[0])
            self.adjacent+=1
        self.before=e
        self.errors.extend(dist)
        if elapsed is not None:
            self.times.append(elapsed/1e6)

    def report(self):
        p=self.tp/max(1,self.tp+self.fp)
        r=self.tp/max(1,self.tp+self.fn)
        out=dict(tp=self.tp,fp=self.fp,fn=self.fn,precision=p,recall=r,
             f1=2*p*r/max(p+r,1e-9),exact=self.exact/self.frames,frames=self.frames,
             emptyFalseFrames=self.empty_fp,countFlip=self.flips/max(1,self.adjacent),
             centerP95px=float(np.percentile(self.errors,95)) if self.errors else None)
        if self.times:
            out.update(medianMs=statistics.median(self.times),meanMs=statistics.fmean(self.times),
                       p95Ms=float(np.percentile(self.times,95)),p99Ms=float(np.percentile(self.times,99)),
                       computeFPS=1000/statistics.fmean(self.times))
        return {k:round(v,5) if isinstance(v,float) else v for k,v in out.items()}


def compare(split,replicas,learned,packets=None):
    all_stats=collections.defaultdict(Stats)
    by_kind=collections.defaultdict(Stats)
    by_class=collections.defaultdict(Stats)
    rng=np.random.default_rng(610)
    core_ns=elapsed_ns=0
    for kind in scenes.SCENARIOS:
        for i in range(replicas):
            detector._previous=[]
            histories=collections.defaultdict(list)
            for f,(name,frame,labels) in enumerate(scenes.sequence(kind,i,split)):
                for method in rng.permutation(METHODS):
                    # A frame copy, test fixture generation and scoring are outside the timing window.
                    img=frame.copy() if method=='SnapScript' else frame
                    if method=='SnapScript':
                        cpu_start=time.process_time_ns()
                    start=time.perf_counter_ns()
                    detected,current,packet=measure(method,img,learned,histories[method])
                    elapsed=time.perf_counter_ns()-start
                    if method=='SnapScript':
                        core_ns+=time.process_time_ns()-cpu_start
                        elapsed_ns+=elapsed
                    histories[method]=current
                    all_stats[method].add(detected,labels,elapsed,first=f==0)
                    if method=='SnapScript':
                        by_kind[kind].add(detected,labels,first=f==0)
                        for k in range(1,4):
                            by_class[scenes.LABELS[k]].add([d for d in detected if d[0]==k],
                                 [d for d in labels if d[0]==k],first=f==0)
                        if packets is not None:
                            packets.write(json.dumps({'ts':1000+packet[1]*30,'pID':1,'v':int(bool(packet[2]) and not packet[14]),
                                'cl':4,'tl':13,'PythonOut':packet,'pipelineType':'Python'},separators=(',',':'))+'\n')
    # field_eval also imports this module on Windows. The host RAM probe is optional.
    try:
        import resource
        mem=resource.getrusage(resource.RUSAGE_SELF).ru_maxrss
        peak=round(mem/(1024*1024 if sys.platform=='darwin' else 1024),2)
    except ImportError:
        peak=None
    return {'snapScriptCPUPercentOfOneCore':round(core_ns*100/elapsed_ns,2),
            'peakWholeBenchmarkMiB':peak,
            'methods':{k:all_stats[k].report() for k in METHODS},
            'scenes':{k:v.report() for k,v in by_kind.items()},'colors':{k:v.report() for k,v in by_class.items()}}


def checked_examples():
    directory=ROOT/'data/vision/season'
    with (directory/'labels.csv').open(encoding='utf-8') as f:
        groups=collections.defaultdict(list)
        for row in csv.DictReader(f):
            groups[row['image']].append(row)
    assert len(groups)==2*len(scenes.SCENARIOS)
    for name,rows in groups.items():
        img=cv2.imread(str(directory/name))
        assert img.shape==(240,320,3)
        for r in rows:
            assert r['class'] in scenes.LABELS and r['split']=='example'
            if r['class']!='NONE':
                assert 0<float(r['cx'])<320 and 0<float(r['cy'])<240 and float(r['radius'])>0


def check_edges():
    for w,h in [(320,240),(640,480),(1280,960),(640,360),(80,60)]:
        for index,k in enumerate([1,2,3]):
            _,frame,_=next(scenes.sequence('clear',index,33))
            img=cv2.resize(frame,(w,h))
            _,_,packet=detector.runPipeline(img,[])
            assert packet[8:10]==[w,h]
            if w>=320:
                assert packet[2]==1 and packet[3]==k
                assert len(decode(packet))==1
    detector._seq=1000000
    none=np.zeros((240,320,3),dtype=np.uint8)
    _,_,p=detector.runPipeline(none,[])
    assert p[1]==1 and p[2]==0 and not decode(p)
    for shape in ((48,63,3),(240,320),(240,320,4)):
        assert detector.runPipeline(np.zeros(shape,np.uint8),[])[2][14]==2
    for invalid in (None, [], np.zeros(10,np.float32), np.array(0)):
        detector._previous=[(2,10,20,15)]
        blank,frame,rejected=detector.runPipeline(invalid,[])
        assert blank.size==0 and rejected[14]==2 and not detector._previous and frame.shape==(60,80,3)
    none.flags.writeable=False
    for view in (none,none[:,::-1],none.transpose(1,0,2)):
        assert detector.runPipeline(view,[])[2][14]==0
    for color in scenes.COLORS[1:]:
        for radius in (7,12,19,27):
            img=np.zeros((240,320,3),dtype=np.uint8)
            cv2.circle(img,(128,110),radius,(43,45,41),-1)
            cv2.circle(img,(128,110),radius,color,2)
            assert detector.runPipeline(img,[])[2][2]==0
    dots=np.zeros((240,320,3),dtype=np.uint8)
    dots[::8,::8]=scenes.COLORS[1]
    assert detector.runPipeline(dots,[])[2][14]==1
    for x in range(1,80):
        for y in [3,126,236]:
            img=np.zeros((240,320,3),np.uint8)
            cv2.circle(img,(x,y),12,scenes.COLORS[1],-1)
            decode(detector.runPipeline(img,[])[2])
    detector._seq=0
    detector._previous=[]


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--save',type=Path)
    p.add_argument('--packets',type=Path)
    p.add_argument('--validation',action='store_true')
    p.add_argument('--check',action='store_true')
    args=p.parse_args()
    checked_examples()
    check_edges()
    model,training=fit()
    split=VALIDATE if args.validation else TEST
    stream=args.packets.open('w',encoding='utf-8') if args.packets else None
    try:
        report=compare(split,9,model,stream)
    finally:
        if stream:
            stream.close()
    report.update(platform=platform.system()+' '+platform.machine(),python=platform.python_version(),
                  cv2=cv2.__version__,numpy=np.__version__,training=training,
                  seed=split,trainingSeed=TRAIN,source=hashlib.sha256(Path(detector.__file__).read_bytes()).hexdigest())
    for k,v in report['methods'].items():
        print('%12s  P %.4f R %.4f F1 %.4f  FP %d FN %d p95 %.3fms mean %.3fms' %
              (k,v['precision'],v['recall'],v['f1'],v['fp'],v['fn'],v['p95Ms'],v['meanMs']))
    print('Hard scenes',[(k,v['fp'],v['fn']) for k,v in report['scenes'].items() if v['fp'] or v['fn']])
    if args.check:
        assert not args.validation
        expected=json.loads(DEFAULT.read_text(encoding='utf-8'))
        assert report['source']==expected['source']
        q=report['methods']['SnapScript']
        assert q['precision']>.93 and q['recall']>.86 and q['emptyFalseFrames']<=4
        for k,v in report['colors'].items():
            assert v['recall']>.75 and v['precision']>.88,k
        for key in ('fn','fp'):
            assert q[key]<=expected['methods']['SnapScript'][key]+8
        assert report['scenes']['distant']['recall']>.80
        assert report['scenes']['touching']['recall']>.75
        assert report['scenes']['solid_toy']['fp']==0
        assert report['scenes']['loss']['emptyFalseFrames']==0
        assert q['fp']<report['methods']['NoHoles']['fp']
        print('SeasonVision PASS',q['frames'],'synthetic test frames in',9*len(scenes.SCENARIOS),'sequences')
    if args.save:
        args.save.write_text(json.dumps(report,indent=2,sort_keys=True,allow_nan=False)+'\n',encoding='utf-8')


if __name__=='__main__':
    main()
