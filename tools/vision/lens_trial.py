"""Synthetic LL3A intrinsics experiment and independent JVM/printed target checks. No camera."""
import argparse
import hashlib
from pathlib import Path
import subprocess
import tempfile
import time

import cv2 as cv
import numpy as np
import lens_lab as lab

SEED=300511
BOARD=lab.target(242.,154.,14.)
SIZE=(640,480)
TRUTH=lab.Lens(SIZE,np.array([[583.7,0.,329.45],[0.,595.8,237.85],[0.,0.,1.]]),
               np.array([.121,-.265,.0019,-.0027,.139]))
EXAMPLE=lab.ROOT/"data/vision/lens-example.json"


def render(folder):
    """Intersect a distorted camera-ray table with a planar print at varied known poses."""
    rng=np.random.default_rng(SEED)
    w,h=SIZE
    page=BOARD.generateImage((2420,1540),marginSize=0,borderBits=1)
    grid=np.stack(np.meshgrid(np.arange(w),np.arange(h)),axis=-1)
    rays=lab.inverse(TRUTH,grid).reshape(h,w,2).astype(np.float32)
    for split,n in (("tune",28),("test",10)):
        directory=folder/split
        directory.mkdir()
        for i in range(n):
            # Oblique views and partial cropping. No shared poses or noise between sets.
            a,b,c=rng.uniform([-.46,-.53,-.40],[.46,.53,.40])
            rot=cv.Rodrigues(np.array([a,b,c]))[0].astype(np.float32)
            z=float(rng.uniform(319.,415.))
            dx,dy=rng.uniform(-.04,.04,2)
            sx,sy=((-1,-1),(1,-1),(-1,1),(1,1),(0,0),(0,-1),(0,1),(1,0),(-1,0))[i%9]
            t=np.array([(.24*sx+dx)*z,(.188*sy+dy)*z,z],dtype=np.float32)
            def dot(v):
                return rays[:,:,0]*v[0]+rays[:,:,1]*v[1]+v[2]
            normal=rot[:,2]
            depth=np.dot(normal,t)/dot(normal)
            u=(dot(rot[:,0])*depth-np.dot(rot[:,0],t)+121)*10-.5
            v=(dot(rot[:,1])*depth-np.dot(rot[:,1],t)+77)*10-.5
            photo=cv.remap(page,u,v,cv.INTER_LINEAR,borderValue=245)
            image=cv.GaussianBlur(photo,(5,5),rng.uniform(.58,.95)).astype(np.float32)
            noise=rng.standard_normal(photo.shape,dtype=np.float32)*rng.uniform(1.,3.6)
            photo=np.clip(image*rng.uniform(.74,.91)+12+noise,0,255).astype(np.uint8)
            if not cv.imwrite(str(directory/f"{i:03}.png"),photo,[cv.IMWRITE_PNG_COMPRESSION,1]):
                raise OSError("synthetic board")


def candidate(data):
    w,h,fx,fy,cx,cy,*dist=data["candidate"]
    return lab.Lens((w,h),np.array([[fx,0,cx],[0,fy,cy],[0,0,1.]]),np.array(dist))


def java_check(data,classes):
    total=0
    # Use a pipe and feed a group at a time. Don't retain a second copy of the data set.
    with subprocess.Popen(["java","-ea","-Xmx40m","-XX:ActiveProcessorCount=2","-cp",str(classes),"tests.LensOracle"],
                          stdin=subprocess.PIPE,text=True,encoding="ascii") as proc:
        for lens in (None,TRUTH,candidate(data)):
            for size in sorted(lab.SUPPORTED):
                w,h=size
                pixels=lab.grid(size)
                source=lab.base(size) if lens is None else lens
                profile="reference" if lens is None else " ".join(map(str,lens.numbers()))
                proc.stdin.write(f"L {w} {h} {profile}\n")
                native=(pixels+.5)*source.size[0]/w-.5
                rays=lab.inverse(source,native)
                for line in np.column_stack((pixels,rays,lab.angles(rays))):
                    proc.stdin.write(" ".join(format(x,".16g") for x in line)+"\n")
                    total+=1
        proc.stdin.close()
        if proc.wait(timeout=30)!=0 or total!=38220:
            raise RuntimeError("OpenCV vs FTC bearings")


def check_sheet(png):
    # pdftoppm -r 254 on A4 gives 10 px/mm. PDF edge rounding may add a pixel.
    img=cv.imread(str(png),cv.IMREAD_GRAYSCALE)
    assert img is not None and img.shape[1] in (2970,2971) and img.shape[0] in (2100,2101)
    corners,ids,_,markers=cv.aruco.CharucoDetector(BOARD).detectBoard(img)
    assert sorted(markers.ravel())==list(range(38)) and sorted(ids.ravel())==list(range(60))
    expected=BOARD.getChessboardCorners()[ids[:,0],:2]*10+np.array([275,280])-.5
    error=np.max(np.abs(expected-corners[:,0,:]))
    assert error<1.25
    vertices=np.rint(BOARD.getObjPoints()[0][:,:2]*10+np.array([275,280])).astype(int)
    # Verify actual first-marker side and the black outline on paper, not just decoded IDs.
    x,y=vertices[0]
    assert np.all(img[y+4:y+9,x+2:x+138]<20)
    assert np.all(img[y+4:y+9,[x-3,x+143]]>230)
    print("A4 ChArUco PASS 38 IDs, 60 corners, max axis error",round(float(error),4),"px at 254 dpi")


def rejected(fn,why):
    try:
        fn()
    except ValueError as err:
        assert why in str(err),err
        return
    raise AssertionError(why)


def negative_cases(folder):
    for sizes in ((200,154,14),(242,154,10),(float("nan"),154,14),(0,0,0)):
        rejected(lambda:lab.target(*sizes),"Проверьте")
    rejected(lambda:lab.base((640,360)),"соотношение")
    wrong=lab.Lens(SIZE,TRUTH.matrix,np.array([1.5,-.2,0.,0.,.1]))
    assert not lab.assess_inverse(wrong)["valid"]
    outside=lab.Lens(SIZE,TRUTH.matrix,np.array([4.1,0,0,0,0]))
    assert not lab.assess_inverse(outside)["bounded"]
    artificial=folder/"test/999.png"
    first=folder/"tune/000.png"
    artificial.write_bytes(first.read_bytes())
    rejected(lambda:lab.observations(folder,BOARD),"повтор изображения")
    photo=cv.imread(str(first),0)
    assert cv.imwrite(str(artificial),cv.add(photo,2))
    rejected(lambda:lab.observations(folder,BOARD),"одинаковое положение")
    assert cv.imwrite(str(artificial),np.zeros((240,320),np.uint8))
    rejected(lambda:lab.observations(folder,BOARD),"одна поддерживаемая")
    assert cv.imwrite(str(artificial),np.full(photo.shape,210,np.uint8))
    size,views,failed=lab.observations(folder,BOARD)
    assert failed==["test-11"]
    poor=lab.compare(size,views,failed)
    assert "rejected" in poor["reasons"]
    # Perturb held-out corners while leaving the entire training subset untouched.
    check=views["test"][0]
    check.image[::3,0]+=4.25
    modified=lab.compare(size,views,[])
    assert "holdout" in modified["reasons"]
    assert modified["candidate"]==poor["candidate"] and modified["foldP95Deg"]==poor["foldP95Deg"]
    repeated=dict(views,tune=[views["tune"][0]]*16)
    rejected(lambda:lab.compare(size,repeated,[]),"Передвигайте")
    rejected(lambda:lab.compare(size,dict(views,test=views["test"][:3]),[]),"Мало")
    assert lab.serialize(poor) and lab.serialize(modified)
    print("Lens inputs PASS duplicates, near-copies, split integrity, poor coverage, bad scale, aspect ratio, inverse")


def test(classes,save):
    import resource
    import sys
    import json
    t0=time.perf_counter()
    with tempfile.TemporaryDirectory(prefix="temi-lens-") as tmp:
        root=Path(tmp)
        render(root)
        start=time.perf_counter()
        data=lab.analyze(root,242.,154.,14.,True)
        elapsed=time.perf_counter()-start
        assert data["source"]=="DEMO" and data["verdict"]=="EXAMPLE_ONLY" and not data["reasons"]
        assert data["tuneViews"]==28 and data["testViews"]==10 and data["rejected"]==[]
        assert data["fitRmsPx"]<.36 and data["candidateTest"]["pixels"]["p95"]<.70
        assert data["candidateTest"]["pixels"]["n"]==sum(data["testCoverage"]["cells"])
        assert data["candidateTest"]["pixels"]["n"]>400 and data["inverse"]["failed"]==0
        measured=candidate(data)
        difference=lab.delta(measured,TRUTH)["normDeg"]
        assert np.max(abs(measured.matrix-TRUTH.matrix))<3.5 and difference["p95"]<.32
        assert max(data["foldP95Deg"])<.12 and data["referenceTest"]["pixels"]["p95"]>.75
        print("ChArUco SYNTHETIC PASS tune=28 test=10 seed",SEED,"fit_s",round(elapsed,3),
              "n",data["candidateTest"]["pixels"]["n"],"heldout_p95_px",round(data["candidateTest"]["pixels"]["p95"],5),
              "known_lens_angle_p95_deg",round(difference["p95"],5))
        assert str(root) not in lab.serialize(data)
        if classes:
            java_check(data,classes)
        negative_cases(root)
        if save:
            with EXAMPLE.open("x",encoding="utf-8") as f:
                f.write(lab.serialize(data))
        sample=json.loads(EXAMPLE.read_text(encoding="utf-8"))
        assert sample["format"]==lab.FORMAT and sample["source"]=="DEMO" and sample["verdict"]=="EXAMPLE_ONLY"
        assert np.max(np.abs(np.array(sample["candidate"])-measured.numbers()))<1.5
        assert abs(sample["candidateTest"]["pixels"]["p95"]-data["candidateTest"]["pixels"]["p95"])<.1
        cli_out=root/"result.json"
        command=[sys.executable,"-B",str(Path(lab.__file__)),str(root),"--width-mm","242","--height-mm","154",
                 "--marker-mm","14","--out",str(cli_out)]
        subprocess.run(command,capture_output=True,timeout=15,check=True)
        result=cli_out.read_bytes()
        demo=json.loads(result)
        assert demo["source"]=="LOCAL" and demo["verdict"]=="REPEAT" and "rejected" in demo["reasons"]
        assert subprocess.run(command,capture_output=True,timeout=15).returncode==2 and cli_out.read_bytes()==result
    rss=resource.getrusage(resource.RUSAGE_SELF).ru_maxrss/(1048576 if sys.platform=="darwin" else 1024)
    print("LensLab PASS elapsed_s",round(time.perf_counter()-t0,3),"host_peak_MiB",round(rss,2),
          "example",hashlib.sha256(EXAMPLE.read_bytes()).hexdigest())


if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--classes",type=Path)
    parser.add_argument("--write-example",action="store_true")
    parser.add_argument("--sheet",type=Path,help="254 dpi A4 PDF render, PNG")
    opt=parser.parse_args()
    if opt.sheet:
        check_sheet(opt.sheet)
    test(opt.classes,opt.write_example)
