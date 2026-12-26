"""Synthetic slot 9 tests and same-frame desktop timing. No camera FPS estimate."""
import argparse
import importlib.util
import json
import math
from pathlib import Path
import statistics
import time

import cv2
import numpy as np
from black_scenes import scenes
from blue_cast_scenes import scenes as pale_scenes, saturated
from far_ball_scenes import scenes as far_scenes
from perforation_scenes import scenes as perforation_scenes

ROOT = Path(__file__).resolve().parents[2]


def load(name, path):
    spec = importlib.util.spec_from_file_location(name, ROOT / path)
    script = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(script)
    return script


def fixtures():
    for w, h in ((320, 240), (640, 480), (960, 720), (1280, 960), (1280, 720)):
        yield from scenes(w, h)
        yield from pale_scenes(w, h)
    for w in (320, 640):
        for gain in (1., .7, .45, .35):
            for color, is_ball in (((21,21,21),True), ((0,0,0),True), ((52,24,7),False),
                                   ((220,220,220),False), ((55,18,90),False)):
                h = w*3//4
                im = np.full((h, w, 3), np.array((165,77,21))*gain, np.uint8)
                c = tuple(int(t*gain) for t in color)
                r = int(.079*w)
                cv2.circle(im, (w//2, h//2), r, c, -1)
                yield 'exposure '+str(c), im, [(w//2,h//2,r)] if is_ball else []
    for bg in [(165,77,21),(154,150,150)]:
        im = np.full((240,320,3),bg,np.uint8)
        for x,y,r in [(160,18,12),(2,119,15),(198,171,2)]:
            cv2.circle(im,(x,y),r,(19,19,19),-1)
        yield 'edges', im, []
        cv2.circle(im,(190,140),23,(24,23,25),-1)
        yield 'carpet only', im, [(190,140,23)] if bg[0]==165 else []
    im = np.full((240,320,3),(165,77,21),np.uint8)
    for y in range(56,230,17):
        for x in range(18,310,15):
            cv2.circle(im,(x,y),5,(19,19,19),-1)
    yield 'overload', im, []
    for w in (320,640):
        for r in (int(w*.034),int(w*.14)):
            im = np.full((w*3//4,w,3),(213,61,33),np.uint8)
            x=y=w//2
            cv2.circle(im,(x,y),r,(73,23,20),-1)
            cv2.ellipse(im,(x,y-r//2),(int(.76*r),int(.39*r)),0,0,360,(149,71,100),-1)
            for dx,dy in [(-.4,-.38),(.28,-.24),(.05,.33)]:
                cv2.circle(im,(int(x+dx*r),int(y+dy*r)),max(1,r//7),(172,44,26),-1)
            noise=np.random.RandomState(73).randint(-9,10,im.shape)
            yield 'blue cast', np.clip(im+noise,0,255).astype(np.uint8), [(x,y,r)]


def verify_blue_sequences(module):
    """Check what reaches PythonOut, including confirmation and loss."""
    def check(name, frame, expected):
        h, w = frame.shape[:2]
        contour, _, packet = module.runPipeline(frame.copy(), [])
        key = name, w, expected, packet
        assert len(packet) == 32 and packet[0] == 7401 and all(map(math.isfinite, packet)), key
        assert packet[2] == len(expected), key
        assert bool(contour.size) == bool(expected), key
        assert packet[8+3*len(expected):] == [0]*(24-3*len(expected)), key
        remaining = expected.copy()
        for i in range(len(expected)):
            u, v, d = packet[8+3*i:11+3*i]
            x, y, r = (u+1)*w/2, v*h, d*w/2
            t = min(remaining, key=lambda a: math.hypot(x-a[0], y-a[1]))
            assert math.hypot(x-t[0], y-t[1]) <= .010*w and abs(r-t[2]) <= .009*w, key
            remaining.remove(t)

    for w in (320, 640, 960):
        h = 3*w//4
        for name, frame, truth in perforation_scenes(w, h):
            # A stationary distractor must not turn into a ball after confirmation.
            check(name, frame, truth)
            check(name, frame, truth)
        frames = {n: (im, truth) for n, im, truth in far_scenes(w, h)}
        blank = frames['far_clutter'][0]
        for name in ('far_floor', 'far_horizon'):
            frame, truth = frames[name]
            check('clear', blank, [])
            check('single frame', frame, [])
            check('lost', blank, [])
            check('reacquire', frame, [])
            check(name, frame, truth)
            check('no stale targets', blank, [])
        check('move start', frames['far_move_1'][0], [])
        check('move end', *frames['far_move_2'])
        check('invalid input', np.zeros((0, 0, 3), np.uint8), [])
        check('reset', frames['far_move_2'][0], [])
        # A complete ball with only part of its outer background ring
        # visible at the frame edge should wait for confirmation too.
        single, truth = next((im, t) for n, im, t in saturated(w, h) if n=='deep_single')
        x, y, radius = truth[0]
        near_edge = round(1.20*radius)
        edge = np.roll(single, near_edge-x, axis=1)
        check('edge first', edge, [])
        check('edge second', edge, [(near_edge, y, radius)])
        check('edge lost', blank, [])
    print('Black9 PASS 27 lookalike scenes + 15 far scenes, motion, confirmation and loss')


def verify(module, packets):
    verify_blue_sequences(module)
    for width in (320,640,960):
        for name,im,truth in saturated(width,3*width//4):
            module.SHOW_MASK = True
            contour,_,p = module.runPipeline(im.copy(),[])
            frame = im[30:] if width==320 else module._small
            hits, note = module._find(frame)
            assert note==" BLUE" and len(hits)==len(truth), (name,width,hits)
            assert p[2] == sum(n>0 for n in p[10::3]) == len(truth), (name,p)
            remaining=truth.copy()
            for _,x,y,r in hits:
                x,y,r=x*width/320,(y+30)*width/320,r*width/320
                t=min(remaining,key=lambda a: math.hypot(x-a[0],y-a[1]))
                assert math.hypot(x-t[0],y-t[1])<.015*width and abs(r-t[2])<.016*width, (name,t)
                remaining.remove(t)
    print("Black9 PASS saturated blue 15 frames, up to 5 visible and sent")
    module._seq=0
    module.SHOW_MASK=False
    seq = total = targets = blanks = 0
    for name, im, truth in fixtures():
        h,w = im.shape[:2]
        contour, overlay, p = module.runPipeline(im, [])
        seq += 1
        key = name,w,h,p,truth
        assert p[:6]==[7401,seq,len(truth),w,h,int(w*3==h*4)] and len(p)==32 and all(map(math.isfinite,p)),key
        if not truth or not p[5]:
            assert p[6:8]==[0,0],key
        else:
            assert abs(p[6])<30 and abs(p[7])<25,key
            if abs(p[8])>.05:
                assert p[8]*p[6]<0,key
        assert overlay is im and bool(contour.size)==bool(truth),key
        assert p[8+3*len(truth):]==[0]*(24-3*len(truth)),key
        if truth:
            assert contour.shape[1:]==(1,2) and contour.dtype==np.int32,key
            assert cv2.pointPolygonTest(contour,((1+p[8])*w/2,p[9]*h),False)>=0,key
        remaining = truth.copy()
        for i in range(len(truth)):
            j=8+3*i
            x,y,r=(1+p[j])*w/2, p[j+1]*h, p[j+2]*w/2
            assert 0<x<w and 0<y<h and r>0,key
            best=min(remaining,key=lambda q: math.hypot(x-q[0],y-q[1]))
            remaining.remove(best)
            assert math.hypot(x-best[0],y-best[1]) <= .015*w,key
            assert abs(r-best[2])<=.016*w,key
        if packets is not None:
            print(json.dumps(dict(expected=len(truth),pID=9,ts=seq*20,v=int(bool(truth)),
                                  cl=1.5,tl=2.3,PythonOut=p),allow_nan=False),file=packets)
        total += 1
        targets += len(truth)
        blanks += int(not truth)
    # Exercise the entire 32-value packet, including its final diameter.
    im=np.full((240,320,3),(180,78,25),np.uint8)
    for y in (84,175):
        for x in (40,120,200,280):
            cv2.circle(im,(x,y),17,(20,19,20),-1)
    p=module.runPipeline(im,[])[2]
    assert p[2]==8 and p[-1]>0 and len(set(zip(p[8::3],p[9::3])))==8,p
    if packets is not None:
        print(json.dumps(dict(expected=8,pID=9,ts=p[1]*20,v=1,
                              cl=1.5,tl=2.3,PythonOut=p),allow_nan=False),file=packets)
    module._seq=1000000
    module.DRAW=False
    im=np.full((240,320,3),(180,78,22),np.uint8)
    for x in [60,160,260]:
        cv2.circle(im,(x,130),20,(20,19,20),-1)
    orig=im.copy()
    contour,_,p=module.runPipeline(im,[])
    assert p[1:3]==[1,3] and p[10]>0 and p[13]>0 and abs(p[8])<.02 and np.array_equal(orig,im)
    assert contour.size and module.runPipeline(np.zeros((0,0,3),np.uint8),[])[2][2:]==[0]*30
    module.DRAW=True
    print('Black9 PASS synthetic frames=%d targets=%d negative frames=%d + wrap/overlay/empty' %
          (total, targets, blanks),flush=True)


def measure(new, rounds):
    old=load('old','teamcode (2)/limelight/black_balls.py')
    cv2.setNumThreads(1)
    print('Mac/desktop only. OpenCV',cv2.__version__,'threads',cv2.getNumThreads(),
          'timed runPipeline only, default overlays, no camera.')
    for w in [320,640]:
        inputs=list(scenes(w,3*w//4))
        times=[[],[]]
        for iteration in range(-4,rounds):
            for name, image, gold in inputs:
                for k in ((0,1) if iteration%2==0 else (1,0)):
                    m=(old,new)[k]
                    frame=image.copy()
                    start=time.perf_counter_ns()
                    packet=m.runPipeline(frame,[])[2]
                    elapsed=time.perf_counter_ns()-start
                    assert sum(v>0 for v in packet[(4 if k==0 else 10)::3])==len(gold),(k,name,packet)
                    if iteration>=0:
                        times[k].append(elapsed/1e6)
        for label,t in zip(('legacy','slot9'),times):
            print('%dx%d %s n=%d median=%.3fms p95=%.3fms p99=%.3fms' %
                  (w,3*w//4,label,len(t),*np.percentile(t,[50,95,99])))
        print('Median speedup: %.2fx'%(statistics.median(times[0])/statistics.median(times[1])))


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--packets',type=Path)
    parser.add_argument('--rounds',type=int,default=0)
    options=parser.parse_args()
    script=load('balls','limelight/black_balls_9.py')
    if options.packets:
        with options.packets.open('w') as out:
            verify(script,out)
    else:
        verify(script,None)
    if options.rounds>0:
        measure(script,options.rounds)
