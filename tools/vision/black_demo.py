"""Create reproducible numerical BB9.5 fixtures. No camera, real user frames or FPS measurements."""
from pathlib import Path
import argparse
import json
import sys
from collections import Counter

import cv2
from far_ball_scenes import scenes as distant
from perforation_scenes import scenes as clutter

ROOT=Path(__file__).resolve().parents[2]
sys.path.insert(0,str(ROOT/"limelight"))
import black_balls_9 as bb


def timeline():
    far={k:f for k,f,_ in distant()}
    lab={k:f for k,f,_ in clutter()}
    backgrounds=["sock_only","folded_cloth","dark_disks","single_hole_ring","glossy_solid"]
    small=far["far_clutter"].copy()
    # A flat screw head with a highlighted slot. A deliberately difficult negative.
    cv2.circle(small,(348,352),9,(71,34,12),-1,cv2.LINE_AA)
    cv2.line(small,(340,353),(356,351),(101,52,22),2,cv2.LINE_AA)
    scenes=[lab[k] for k in backgrounds]+[small,far["far_clutter"]]
    for j in range(35):
        # The same target above a carpet edge: slow drift, a fast pan, rest, slow return.
        shift=2*min(j,7)+10*min(8,max(0,j-7))-2*max(0,j-23)
        yield (far["far_move_1"],shift),(lab["mixed_pair"],2*(abs(j%16-8)-4)),(scenes[j//5],0)


def generate():
    cv2.setNumThreads(1)
    bb.DRAW=False
    for i,samples in enumerate(zip(*timeline()),1):
        bb._seq=0
        bb._previous.clear()
        rows=[dict(format="Temirobot BB9.5 1",slot=0,source="synthetic")]
        for j,(image,shift) in enumerate(samples):
            # Integer translation. Replicate edges to avoid artificial wrap-around.
            frame=cv2.copyMakeBorder(image,0,0,110,110,cv2.BORDER_REPLICATE)[:,110-shift:750-shift].copy()
            packet=bb.runPipeline(frame,[])[2]
            if len(packet)!=32 or packet[0]!=7401 or packet[1]!=j+1:
                raise ValueError("packet")
            rows.append(dict(idx=j+1,pID=0,ts=1+20*j,cl=0,tl=0,v=0,PythonOut=packet))
        rows.append(dict(end="CLOSED",samples=len(samples)))
        text="".join(json.dumps(row,separators=(",",":"),allow_nan=False)+"\n" for row in rows)
        yield i,text,Counter(r["PythonOut"][2] for r in rows[1:-1])


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--write",action="store_true",help="write new fixture files, never overwrite")
    args=parser.parse_args()
    for i,text,distribution in generate():
        path=ROOT/"data/demo"/f"bb95-{i}.jsonl"
        if args.write:
            with path.open("x",encoding="ascii") as f:
                f.write(text)
        else:
            # Numeric comparison tolerates platform dependent floating point rounding.
            lines=path.read_text(encoding="ascii").splitlines()
            if len(lines)!=37:
                raise ValueError("camera fixture length")
            for actual,saved in zip(text.splitlines(),lines):
                a,b=json.loads(actual),json.loads(saved)
                p,q=a.pop("PythonOut",[]),b.pop("PythonOut",[])
                if a!=b or len(p)!=len(q) or not all(abs(x-y)<1e-6 for x,y in zip(p,q)):
                    raise ValueError("different demo data "+path.name)
        print("BB9.5 synthetic PASS",i,dict(distribution))


if __name__=="__main__":
    main()
