"""Paired tuning and held-out runs on the same images. This never accesses Limelight or other hardware."""
import argparse
from collections import Counter,defaultdict
import hashlib
import json
from pathlib import Path
import platform
import tempfile
import time

import cv2
import numpy as np

import black_trial as trial
import black_challenge as scenes
from check_black_9 import load,verify
from field_eval import black_output
from season_eval import Stats,match
from black_demo import timeline
from far_ball_scenes import scenes as distant

RESULT=trial.ROOT/"data/vision/black_trial.json"
MODES=("base","wide","motion","contrast","lab")
REPEATS={"tune":2,"check":4}


def load_scripts(work):
    scripts={}
    for name in MODES:
        path=work/(name+".py")
        path.write_text(trial.make(name),encoding="utf-8")
        scripts[name]=load("bb_"+name,path)
        scripts[name].DRAW=False
    return scripts


def reset(module):
    module._previous.clear()
    if hasattr(module,"_older"):
        module._older.clear()
    module._seq=0


def examples(candidate):
    verify(candidate,None)
    candidate.DRAW=False
    counts=[]
    for n,series in enumerate(zip(*timeline()),1):
        reset(candidate)
        outputs=[]
        for j,(image,offset) in enumerate(series):
            frame=cv2.copyMakeBorder(image,0,0,110,110,cv2.BORDER_REPLICATE)[:,110-offset:750-offset].copy()
            p=candidate.runPipeline(frame,[])[2]
            outputs.append(p[2])
            # Bounds on state are independent of duration.
            if len(candidate._older)>8 or len(candidate._previous)>8 or p[1]!=j+1 or len(p)!=32:
                raise ValueError("history or wire format")
        counts.append("".join(map(str,outputs)))
    if counts!=["0"+"1"*7+"0"+"1"*26,"2"*35,"0"*35]:
        raise ValueError("new regression "+str(counts))

    # No extrapolated point after loss, size change, invalid input or reappearance.
    image=next(distant())[1]
    targets=list(distant())[-1][1]
    for w in (320,640,960):
        h=3*w//4
        blank=cv2.resize(image,(w,h))
        target=cv2.resize(targets,(w,h))
        reset(candidate)
        for frame,n in ((target,0),(target,1),(blank,0),(target,0),(target,1),
                        (np.zeros((8,8,3),np.uint8),0),(target,0),(target,1)):
            if candidate.runPipeline(frame,[])[2][2]!=n:
                raise ValueError("history leaked at "+str(w))
        if candidate.runPipeline(cv2.resize(target,(w+4,h+3)),[])[2][2]:
            raise ValueError("history leaked across resize")
    print("BB9.6-LAB regression PASS warmup, fast pan, two balls, flat screw, dropout, resize")
    return counts


def metrics(values):
    row=values.report()
    if not values.tp+values.fn:
        row["recall"]=None
    if not values.tp+values.fp:
        row["precision"]=None
    if not values.tp+values.fp+values.fn:
        row["f1"]=None
    return row


def study(scripts,part):
    summary=defaultdict(Stats)
    per_group=defaultdict(lambda:defaultdict(Stats))
    per_sequence=Counter()
    changes=Counter()
    sides=Counter()
    timing=time.perf_counter()
    clips=0
    for case in scenes.trials(part,REPEATS[part]):
        clips+=1
        for module in scripts.values():
            reset(module)
        per_clip=Counter()
        hasMiss=defaultdict(int)
        for i,(frame,truth) in enumerate(case.frames()):
            # Rotate execution order to reduce order bias. Script has overlays disabled,
            # and never receives a previous method's processed frame.
            cycle=(case.index+i)%len(MODES)
            detected={}
            frame.flags.writeable=False
            for name in MODES[cycle:]+MODES[:cycle]:
                script=scripts[name]
                begin=time.perf_counter_ns()
                p=script.runPipeline(frame,[])[2]
                delta=time.perf_counter_ns()-begin
                if p[1]!=i+1:
                    raise ValueError(name+" sequence")
                found=black_output(p,640,480)
                summary[name].add(found,truth,delta,i==0)
                _,assigned,_=match(found,truth)
                detected[name]=assigned
                per_clip[name+"TP"]+=len(assigned)
                per_clip[name+"FP"]+=len(found)-len(assigned)
                if len(assigned)<len(truth):
                    hasMiss[name]+=1
                else:
                    hasMiss[name]=0
                sides[name+"LongestMiss"]=max(sides[name+"LongestMiss"],hasMiss[name])
                if i==0:
                    sides[name+"FirstMiss"]+=len(truth)-len(assigned)
                if i>=8 and case.scenario in ("solo","pair"):
                    sides[name+"AfterLoss"]+=len(found)
                if name in ("base","lab"):
                    for group in ("step"+str(case.step),"primaryDiameter"+str(case.diameter),
                                  "blur"+str(case.blur),case.scenario):
                        per_group[group][name].add(found,truth,first=i==0)
            changes["gained"]+=len(detected["lab"]-detected["base"])
            changes["lost"]+=len(detected["base"]-detected["lab"])
        for suffix in ("TP","FP"):
            diff=per_clip["lab"+suffix]-per_clip["base"+suffix]
            per_sequence[suffix+("Up" if diff>0 else "Down" if diff<0 else "Same")]+=1
    out=dict(source=part,clips=clips,elapsedSeconds=round(time.perf_counter()-timing,4),
             overall={name:metrics(summary[name]) for name in MODES},
             groups={k:{name:metrics(v) for name,v in sorted(values.items())} for k,values in sorted(per_group.items())},
             paired=dict(changes),byClip=dict(per_sequence),streaks=dict(sides))
    if any(sides[k+"AfterLoss"]!=0 for k in MODES):
        raise ValueError("false positives after loss")
    print(part,clips,"paired clips",dict(changes),dict(per_sequence),flush=True)
    for name,row in out["overall"].items():
        print(name,*(str(k)+"="+str(row[k]) for k in ("tp","fp","fn","precision","recall","p95Ms","countFlip")),flush=True)
    return out


def accuracy(data):
    if isinstance(data,dict):
        return {k:accuracy(v) for k,v in data.items() if k not in (
            "host","elapsedSeconds","medianMs","meanMs","p95Ms","p99Ms","computeFPS")}
    return data


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("stage",choices=["smoke","tune","full","repeat"])
    p.add_argument("--write",type=Path,help="new benchmark report path")
    args=p.parse_args()
    if args.write and args.stage!="full":
        p.error("only full writes a new study")
    start=time.perf_counter()
    cpu=time.process_time()
    cv2.setNumThreads(1)
    with tempfile.TemporaryDirectory(prefix="BB96 ") as tmp:
        scripts=load_scripts(Path(tmp).resolve())
        examples(scripts["lab"])
        if args.stage=="smoke":
            return
        result={"script_sha256":{k:hashlib.sha256(trial.make(k).encode()).hexdigest() for k in MODES},
                "library":cv2.__version__,"overlays":False,"frame":[640,480]}
        for split in (("tune",) if args.stage=="tune" else ("tune","check")):
            result[split]=study(scripts,split)
        seconds=time.perf_counter()-start
        use=time.process_time()-cpu
        host={"system":platform.system(),"arch":platform.machine(),"opencvThreads":cv2.getNumThreads(),
              "wallSeconds":round(seconds,3),"cpuSeconds":round(use,3),"cpuOneCorePct":round(100*use/seconds,2)}
        if platform.system() in ("Linux","Darwin"):
            import resource
            peak=resource.getrusage(resource.RUSAGE_SELF).ru_maxrss
            host["peakRssBytes"]=peak if platform.system()=="Darwin" else peak*1024
        result["host"]=host
        print("Bench process",host)
        if args.write:
            with args.write.open("x",encoding="utf-8") as out:
                json.dump(result,out,indent=2,sort_keys=True,allow_nan=False)
                out.write("\n")
        if args.stage=="repeat":
            original=json.loads(RESULT.read_text())
            if accuracy(result)!=accuracy(original):
                raise ValueError("the repeat differs from the saved non-timing result")
            print("BB9.6-LAB repeat PASS all non-timing results")


if __name__=="__main__":
    main()
