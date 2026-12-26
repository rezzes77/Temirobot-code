"""Synthetic moving camera, paired exposures. SDK 12 + live Java logic, independent NumPy oracle.
No actual camera, gamepad, hardware map, actuator commands or physical robot parameters.
"""
import argparse
from collections import Counter
import hashlib
import json
import math
from pathlib import Path
import subprocess
import tempfile

import season_eval as ev
import lens_lab
import season_scenes as scene

np, cv = ev.np, ev.cv2
LENS = lens_lab.base((320,240))
TARGET = ev.ROOT/'data/vision/floor_benchmark.json'
BOARD = ev.ROOT/'sim/floor.js'
SEED = 671045
N, FRAMES, VISIBLE = 120, 30, 24
MODELS = [dict(name='d'+str(age), age=age) for age in (0,40,90,130,140,179,180,220)] + [
    dict(name='late20', age=90, bias=20), dict(name='early20', age=90, bias=-20),
    dict(name='slip', age=90, slip=.04),
    dict(name='pitchPlus', age=90, pitch=2), dict(name='pitchMinus', age=90, pitch=-2),
    dict(name='uncalibrated', age=90, mounted=False)]
ZERO = np.zeros(3)


def require(ok,detail):
    if not ok:
        raise AssertionError(detail)


def position(t, speed, yaw):
    """Constant speed curve, integrated analytically. This code does not import the Java model."""
    a = t*yaw
    if yaw==0:
        return speed*t,0.,0.
    return speed*math.sin(a)/yaw,speed*(1-math.cos(a))/yaw,a


def relative(x,y,a,b,h):
    dx,dy=x-a,y-b
    return math.cos(h)*dx+math.sin(h)*dy, math.cos(h)*dy-math.sin(h)*dx


def pixel(true,t):
    x,y,h=position(t,true['speed'],true['yaw'])
    forward,left=relative(true['x'],true['y'],x,y,h)
    along,lateral=relative(forward,left,6,2,math.radians(3))
    radius=true['radius']
    depth,down=relative(along,32-radius,0,0,math.radians(18))
    obj=np.array([[-lateral,down,depth]],np.float64)
    xy,_=cv.projectPoints(obj,ZERO,ZERO,LENS.matrix,LENS.distortion)
    u,v=xy.reshape(2)
    # Centre distortion is exact for the chosen intrinsics. A small circular silhouette
    # approximates the apparent size, without lens stretching or rolling shutter.
    radius_px=round(radius*LENS.matrix[0,0]/depth)
    return round(u),round(v),radius_px


def generate(path):
    rng=np.random.default_rng(SEED)
    ev.detector.DRAW=False
    truth=[]
    counts=Counter()
    with path.open('w',encoding='utf-8') as f:
        print(json.dumps(MODELS),file=f)
        for track in range(N):
            ev.detector._previous=[]
            ev.detector._seq=0
            ev.detector._dims=None
            kind=1+(track%3)
            batch=track//3
            side=('RED','BLUE')[batch%2]
            speed=float(rng.uniform(18,56))
            yaw=0 if batch%7==0 else float(rng.uniform(-.14,.14))
            plane=batch%10!=4
            onboard=4 if batch%10==7 else batch%4
            pulse=batch%4 in (0,3)
            background=('blue','grey')[(batch//2)%2]
            true=dict(x=float(rng.uniform(144,215)),y=float(rng.uniform(-16,16)),yaw=yaw,speed=speed,
                      radius=3.55 if kind==1 else 4.55, kind=scene.LABELS[kind],plane=plane,side=side,
                      onboard=onboard,pulse=pulse,bg=background,valid=[],in_view=[])
            truth.append(true)
            mat=(148,84,37) if background=='blue' else (111,108,107)
            cloth=np.clip(np.array(mat)+rng.normal(0,4,(240,320,1)),0,255).astype('uint8')
            color=np.array(scene.COLORS[kind])*rng.uniform(.92,1.07,3)
            gain=float(rng.uniform(.69,1.16))
            stream=[]
            for i in range(FRAMES):
                image=np.roll(cloth,(-2*i,(batch%3-1)*i),axis=(0,1))
                u,v,r=pixel(true,.04*i)
                show=(i<VISIBLE and r+1<=u<319-r and r+1<=v<239-r)
                if show:
                    scene.paint_ball(image,(u,v),r,color,.12*track)
                image=cv.convertScaleAbs(image,alpha=gain+.04*math.sin(.26*i))
                if (batch+i)%5==2:
                    cv.GaussianBlur(image,(3,3),.82,dst=image)
                contour,_,packet=ev.detector.runPipeline(image,[])
                sdk={'pID':1,'ts':15000+i*40,'pipelineType':'Python','cl':0,'tl':0,
                     'v':int(contour.size>0),'PythonOut':packet}
                if i==9 and batch%4==1:
                    sdk=None
                if i==15 and batch%5==1:
                    sdk=stream[-1]
                current=sdk is not None and sdk['ts']==15000+i*40
                stream.append(sdk)
                true['valid'].append(current)
                true['in_view'].append(show)
                counts['images']+=1
                counts['truth']+=int(show)
                counts['onPlane']+=int(show and current and plane)
                counts['lost']+=int(sdk is None)
                counts['duplicates']+=int(sdk is not None and not current)
                counts['flags']+=int(packet[14]!=0)
                counts['rawDetections']+=int(packet[2])
            # No labels or unobserved coordinates in this file.
            print(json.dumps(dict(track=track,speed=speed,yaw=yaw,plane=plane,onboard=onboard,
                                  pulse=pulse,alliance=side,stream=stream),
                             allow_nan=False,separators=(',',':')),file=f)
    return truth,dict(counts)


class Summary:
    def __init__(self,model):
        self.model=model
        self.stats=Counter()
        self.errors=[]
        self.episodes=set()
        self.by_target=Counter()
        self.seen=set()
        self.tracks=Counter()
        self.records={}

    def observe(self,track,t,row):
        i=int(row[0])
        kind=row[1]
        oldf,oldl,f,l,x,y=map(float,row[2:])
        key=(track,i)
        require(key not in self.seen and t['valid'][i] and t['plane'], ('bad proof',key))
        self.seen.add(key)
        self.tracks[track]+=1
        if not t['in_view'][i] or kind!=t['kind']:
            self.stats['false']+=1
            return
        self.records[key]=(x,y)
        self.by_target[t['kind']+'_'+t['bg']]+=1
        now=.04*i+self.model['age']*.001
        fx,fy=relative(t['x'],t['y'],*position(now,t['speed'],t['yaw']))
        err=math.hypot(f-fx,l-fy)
        field_err=math.hypot(x-t['x'],y-t['y'])
        before=math.hypot(oldf-fx,oldl-fy)
        da=math.degrees(abs(math.atan2(f*fy-l*fx,f*fx+l*fy)))
        if not self.model.get('slip'):
            require(abs(err-field_err)<1.e-7,'non-rigid solution')
        self.errors.append([before,err,da,field_err])

    def finish(self,track,t,row):
        require(track not in self.episodes,'multiple summaries')
        self.episodes.add(track)
        reported,warming,duplicate,offline,stale,first=map(int,row[:6])
        require(reported==self.tracks[track],'invalid SDK count')
        attempted=row[6]
        collected=int(row[7])
        exact=row[8]=='true'
        if first>=0:
            require((track,first) in self.records and t['in_view'][first] and first>=3,
                    'collected without visible target')
            require(t['onboard']<4 and t['plane'] and attempted==t['kind'] and
                    (attempted=='POLLEN' or attempted==t['side']+'_NECTAR'), 'wrong reservation')
            require(collected==int(t['pulse']) and exact==t['pulse'],'incorrect evidence')
        else:
            require(attempted=='UNKNOWN' and collected==0 and exact,'unexpected event')
        self.stats.update(dict(measured=reported,warming=warming,duplicate=duplicate,offline=offline,frozen=int(row[9]),
                               stale=stale,attempted=int(first>=0),collected=collected,unknown=int(not exact)))

    def report(self):
        require(len(self.episodes)==N,'missing episode')
        d={**self.model,**self.stats,'matched':len(self.errors),'targets':dict(self.by_target)}
        if self.errors:
            errors=np.array(self.errors)
            for i,name in enumerate(('uncompensatedCm','compensatedCm','bearingDeg','fieldCm')):
                a=errors[:,i]
                rms=np.sqrt(np.mean(a*a))
                d[name]=dict(rms=round(float(rms),4),median=round(float(np.median(a)),4),
                             p95=round(float(np.percentile(a,95)),4))
            d['improved']=int(np.sum(errors[:,0]>errors[:,1]+1e-6))
        return d


def trial(cp):
    with tempfile.TemporaryDirectory() as scratch:
        stream=Path(scratch)/'frames.jsonl'
        truth,counts=generate(stream)
        result=stream.with_suffix('.txt')
        with result.open('w',encoding='ascii') as out:
            subprocess.run(['java','-ea','-Xmx64m','-XX:ActiveProcessorCount=2','-cp',cp,
                            'com.qualcomm.hardware.limelightvision.FloorStream',str(stream)],
                           stdout=out,check=True,timeout=90)
        runs={m['name']:Summary(m) for m in MODELS}
        with result.open(encoding='ascii') as source:
            for line in source:
                typ,num,name,*data=line.split()
                number=int(num)
                require(0<=number<N and typ in ('M','S'),'malformed Java trace')
                action=runs[name].observe if typ=='M' else runs[name].finish
                action(number,truth[number],data)
    report={k:v.report() for k,v in runs.items()}
    print('Floor exposure  measured   rms before / after (cm)   attempts pulse unknown')
    for k,d in report.items():
        old,new=(f'{d[key]["rms"]:.3f}' if key in d else 'n/a' for key in ('uncompensatedCm','compensatedCm'))
        print(f'{k:14} {d["measured"]:8} {old:>9} {new:>9} {d["attempted"]:9}'
              f' {d["collected"]:6} {d["unknown"]:7}')
        require(d['offline']==counts['lost'],'lost connection')
        require(d['measured']==d['matched']+d.get('false',0),'error accounting')
        require(d['attempted']==d['collected']+d['unknown'],'ledger')
    for name in ('d140','d179','d180','d220','uncalibrated'):
        require(report[name]['measured']==report[name]['attempted']==0,'admitted an unusable frame')
    for name in ('d180','d220'):
        require(report[name]['stale']==counts['images']-counts['lost'],'wrong expiration boundary')
    for k in ('d0','d40','d90','d130','slip','early20','late20','pitchPlus','pitchMinus'):
        # If one frame repeats, the evidence lease for the prior exposure may expire before
        # the next delivery. These extra warm-up frames must remain unmeasured.
        require(runs[k].seen<=runs['d0'].seen and len(runs['d0'].seen-runs[k].seen)<=counts['duplicates']
                and report[k]['matched']>1200 and report[k]['unknown']>8
                and report[k]['collected']>8 and len(report[k]['targets'])==6, (k,'not paired'))
    for k in ('d40','d90','d130'):
        drift=max(math.dist(xy,runs['d0'].records[key]) for key,xy in runs[k].records.items())
        require(drift<1e-7,'the field estimate depends on delivery time')
        require(report[k]['compensatedCm']['rms']<report[k]['uncompensatedCm']['rms'],'no RMS gain')
    require(report['d90']['compensatedCm']['rms']<report['pitchPlus']['compensatedCm']['rms'],
            'pitch sensitivity')
    return dict(synthetic=True,seed=SEED,tracks=N,framesPerTrack=FRAMES,stepMs=40,ttlMs=180,
                **counts,sha256=hashlib.sha256((ev.ROOT/'limelight/biobuzz.py').read_bytes()).hexdigest(),
                runs=report)


def script(report):
    return 'window.TEMIROBOT_FLOOR='+json.dumps(report,separators=(',',':'),allow_nan=False)+';\n'


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--cp',required=True)
    parser.add_argument('--write',action='store_true')
    parser.add_argument('--check',action='store_true')
    args=parser.parse_args()
    report=trial(args.cp)
    if args.write:
        TARGET.write_text(json.dumps(report,indent=2,allow_nan=False)+'\n',encoding='utf-8')
        BOARD.write_text(script(report),encoding='utf-8')
    if args.check:
        original=json.loads(TARGET.read_text(encoding='utf-8'))
        require(BOARD.read_text(encoding='utf-8')==script(original),'divergent board data')
        require(report['sha256']==original['sha256'] and report['seed']==original['seed'],
                'source changed, audit benchmark before replacing it')
        # Small OpenCV rounding differences are possible between machines.
        for key,d in report['runs'].items():
            prev=original['runs'][key]
            for metric in ('measured','matched','attempted','collected','unknown'):
                require(abs(d[metric]-prev[metric])<=max(2,.01*prev[metric]),(key,metric,'regression'))
            for metric in ('compensatedCm','bearingDeg','fieldCm'):
                if metric in prev:
                    require(d[metric]['p95']<=prev[metric]['p95']*1.10+.03,(key,metric,'regression'))
    print('Floor trial PASS synthetic tracks=%d frames=%d SDK replays=%d seed=%d' %
          (N,N*FRAMES,len(MODELS)*FRAMES*N,SEED))


if __name__=='__main__':
    main()
