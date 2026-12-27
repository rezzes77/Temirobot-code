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
FRESH=trial.ROOT/"data/vision/black_fresh.json"
INDOOR=trial.ROOT/"data/vision/black_indoor.json"
INDOOR_MODES=("base","trial","light","indoor")
MIXED=trial.ROOT/"data/vision/black_mixed.json"
MIXED_MODES=("base","indoor","asymmetry","mixed")
MODES=("base","wide","motion","contrast","lab")
REPEATS={"tune":2,"check":4}


def load_scripts(work,modes=MODES):
    scripts={}
    for name in modes:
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
    print(candidate.__doc__.split(" - ")[0],"regression PASS warmup, fast pan, two balls, flat screw, dropout, resize")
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


def intervals(pairs):
    """Paired cluster bootstrap: draw whole clips with replacement, not correlated frames."""
    seed=587210
    rng=np.random.default_rng(seed)
    totals=np.array(pairs,dtype=np.int64)
    n=len(totals)
    batches=[]
    for _ in range(80):
        draws=rng.integers(n,size=(25,n))
        batches.append(totals[draws].sum(axis=1))
    a,b,c,d,truth=np.concatenate(batches,axis=0).T
    def bounds(x):
        return [round(float(v),6) for v in np.percentile(x,[2.5,97.5])]
    return dict(seed=seed,resamples=len(a),unit="whole clip",
                precisionDelta=bounds(c/(c+d)-a/(a+b)),recallDelta=bounds((c-a)/truth),
                falsePerClipDelta=bounds((d-b)/n))


def study(scripts,part,candidate="lab",cases=None):
    summary=defaultdict(Stats)
    per_group=defaultdict(lambda:defaultdict(Stats))
    per_sequence=Counter()
    changes=Counter()
    sides=Counter()
    timing=time.perf_counter()
    modes=tuple(scripts)
    pairs=[]
    clips=0
    for case in cases if cases is not None else scenes.trials(part,REPEATS[part]):
        clips+=1
        for module in scripts.values():
            reset(module)
        per_clip=Counter()
        hasMiss=defaultdict(int)
        for i,(frame,truth) in enumerate(case.frames()):
            # Rotate execution order to reduce order bias. Script has overlays disabled,
            # and never receives a previous method's processed frame.
            cycle=(case.index+i)%len(modes)
            detected={}
            frame.flags.writeable=False
            per_clip["truth"]+=len(truth)
            for name in modes[cycle:]+modes[:cycle]:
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
                if name in ("base",candidate):
                    for group in ("step"+str(case.step),"primaryDiameter"+str(case.diameter),
                                  "blur"+str(case.blur),case.scenario):
                        per_group[group][name].add(found,truth,first=i==0)
                    if part=="indoor":
                        per_group["light"+str(case.light)][name].add(found,truth,first=i==0)
                        if case.scenario in ("negative","mixed"):
                            per_group["with-"+case.clutter][name].add(found,truth,first=i==0)
                    if part=="mixed":
                        for key in ("source-"+case.source, "exposure-"+str(case.gain)):
                            per_group[key][name].add(found,truth,first=i==0)
                        if case.scenario in ("negative","mixed"):
                            per_group["with-"+case.clutter][name].add(found,truth,first=i==0)
            changes["gained"]+=len(detected[candidate]-detected["base"])
            changes["lost"]+=len(detected["base"]-detected[candidate])
        pairs.append([per_clip[key] for key in ("baseTP","baseFP",candidate+"TP",candidate+"FP","truth")])
        for suffix in ("TP","FP"):
            diff=per_clip[candidate+suffix]-per_clip["base"+suffix]
            per_sequence[suffix+("Up" if diff>0 else "Down" if diff<0 else "Same")]+=1
    out=dict(source=part,clips=clips,elapsedSeconds=round(time.perf_counter()-timing,4),
             overall={name:metrics(summary[name]) for name in modes},
             groups={k:{name:metrics(v) for name,v in sorted(values.items())} for k,values in sorted(per_group.items())},
             paired=dict(changes),byClip=dict(per_sequence),streaks=dict(sides))
    if cases is not None:
        out["pairedBootstrap"]=intervals(pairs)
    if any(sides[k+"AfterLoss"]!=0 for k in modes):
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


def stored():
    """Check that no detector, denominator or published result drifted from its saved run."""
    total=0
    for path,split,names,clips,pick in (
            (RESULT,"tune",MODES,200,"lab"),(RESULT,"check",MODES,672,"lab"),
            (FRESH,"fresh",("base","lab","shape","trial"),700,"trial"),
            (INDOOR,"indoor",INDOOR_MODES,840,"indoor"),
            (MIXED,"mixed",MIXED_MODES,1296,"mixed")):
        saved=json.loads(path.read_text(encoding="utf-8"))
        manifest={k:hashlib.sha256(trial.make(k).encode()).hexdigest() for k in names}
        if saved["script_sha256"]!=manifest or saved["overlays"] or saved["frame"]!=[640,480]:
            raise ValueError("script or image setup changed: "+split)
        group=saved[split]
        rows=group["overall"]
        if group["clips"]!=clips or set(rows)!=set(names):
            raise ValueError("invalid report shape: "+split)
        base=rows["base"]
        delta=group["paired"]
        if rows[pick]["tp"]-base["tp"]!=delta.get("gained",0)-delta.get("lost",0):
            raise ValueError("paired totals: "+split)
        for name,row in rows.items():
            tp,fp,fn=(row[key] for key in ("tp","fp","fn"))
            if (row["frames"]!=10*clips or group["streaks"][name+"AfterLoss"] or
                    min(tp,fp,fn)<0 or tp+fn!=base["tp"]+base["fn"] or
                    abs(row["precision"]-tp/(tp+fp))>.000006 or abs(row["recall"]-tp/(tp+fn))>.000006):
                raise ValueError("invalid aggregate: "+split+"/"+name)
        total+=clips*10
    print("Black bench manifests PASS",total,"synthetic frames in 5 splits")


def lab_output(work):
    from check_black_9 import fixtures
    camera_path=work/"BB9.6D-LAB.py"
    trial.export(camera_path)
    source=camera_path.read_text(encoding="utf-8")
    if source.replace("7496","7401")!=trial.make("mixed"):
        raise ValueError("Lab export differs beyond the packet identifier")
    try:
        trial.export(camera_path)
    except FileExistsError:
        pass
    else:
        raise ValueError("lab script overwritten")
    camera=load("bench_device",camera_path)
    desktop=load_scripts(work,("mixed",))["mixed"]
    # Verify exact packet and overlay equivalence, and the distinct wire ID,
    # in successive views, resolution changes and all BB9.5 fixtures.
    camera.DRAW=desktop.DRAW=True
    total=0
    for frame in (fixtures(),distant()):
        for _,pixels,_ in frame:
            a,view,values=camera.runPipeline(pixels.copy(),[])
            b,image,data=desktop.runPipeline(pixels.copy(),[])
            if (values[0]!=7496 or data[0]!=7401 or values[1:]!=data[1:] or
                    not np.array_equal(a,b) or not np.array_equal(view,image)):
                raise ValueError("lab parity, frame "+str(total))
            total+=1
    print("Lab export PASS",total,"packets + pixels + contours, reserved 7496")


def main():
    p=argparse.ArgumentParser(description=__doc__)
    extras={"fresh":(FRESH,("base","lab","shape","trial"),"trial"),
            "indoor":(INDOOR,INDOOR_MODES,"indoor"),"mixed":(MIXED,MIXED_MODES,"mixed")}
    p.add_argument("stage",choices=["smoke","tune","full","repeat",*extras,*(k+"-repeat" for k in extras)])
    p.add_argument("--write",type=Path,help="new benchmark report path")
    args=p.parse_args()
    if args.write and args.stage not in ("full",*extras):
        p.error("only full, fresh, indoor or mixed writes a new study")
    start=time.perf_counter()
    cpu=time.process_time()
    # With GCD on macOS setNumThreads(1) can report every core. Use 0 to disable the parallel backend.
    cv2.setNumThreads(0)
    stage=args.stage.removesuffix("-repeat")
    path,modes,candidate=extras.get(stage,(RESULT,MODES,"lab"))
    with tempfile.TemporaryDirectory(prefix="BB96 ") as tmp:
        scripts=load_scripts(Path(tmp).resolve(),modes)
        examples(scripts[candidate])
        if args.stage=="smoke":
            for script in load_scripts(Path(tmp).resolve(),("trial","indoor","mixed")).values():
                examples(script)
            lab_output(Path(tmp).resolve())
            stored()
            return
        result={"script_sha256":{k:hashlib.sha256(trial.make(k).encode()).hexdigest() for k in modes},
                "library":cv2.__version__,"overlays":False,"frame":[640,480]}
        if stage in extras:
            import black_fresh,black_indoor,black_mixed
            renderer={"fresh":black_fresh,"indoor":black_indoor,"mixed":black_mixed}[stage]
            result[stage]=study(scripts,stage,candidate,renderer.independent())
        else:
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
        if args.stage.endswith("repeat"):
            original=json.loads(path.read_text(encoding="utf-8"))
            if accuracy(result)!=accuracy(original):
                raise ValueError("the repeat differs from the saved non-timing result")
            print("BB9.6-LAB repeat PASS all non-timing results")


if __name__=="__main__":
    main()
