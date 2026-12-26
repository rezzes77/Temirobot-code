"""Offline LL3A ray check, for original 4:3 stills of the Temirobot 11×7 ChArUco target.
Does not change the camera or generate robot settings. The UVC utility is separate.
"""
import argparse
from dataclasses import dataclass
import hashlib
import json
import os
from pathlib import Path
import sys

# In the standalone command reject oversized encoded images before allocating full-size pixels.
if __name__ == "__main__":
    os.environ["OPENCV_IO_MAX_IMAGE_PIXELS"]=str(1280*960)
import cv2 as cv
import numpy as np

cv.setNumThreads(1)
ROOT = Path(__file__).resolve().parents[2]
PATTERN = (11, 7)
DICTIONARY = cv.aruco.getPredefinedDictionary(cv.aruco.DICT_5X5_100)
SUPPORTED = {(320,240), (640,480), (960,720), (1280,960)}
MIN_VIEWS = {"tune": 16, "test": 6}
REFERENCE = (1280, 960, 1221.445, 1223.398, 637.226, 502.549,
             .17716814022120847, -.4573406421907695, .002752733239126054,
             .00036002841308005, .17825941966394934)
FORMAT = "Temirobot lens 1"


def require(ok, message):
    if not ok:
        raise ValueError(message)


def target(width_mm, height_mm, marker_mm):
    # The same board, including its white square margins, is printed in CHARUCO_A4.pdf.
    a, b = width_mm / PATTERN[0], height_mm / PATTERN[1]
    require(10 <= a <= 35 and 10 <= b <= 35 and abs(a/b-1) <= .01,
            "Проверьте масштаб. Укажите размеры сетки по обеим осям в миллиметрах.")
    cell = (a+b)/2
    require(abs(marker_mm / cell - 14/22) <= .014,
            "Проверьте длину стороны самого маркера и ширину сетки.")
    return cv.aruco.CharucoBoard(PATTERN, cell, marker_mm, DICTIONARY)


@dataclass(frozen=True)
class View:
    key: str
    ids: np.ndarray
    world: np.ndarray
    image: np.ndarray


@dataclass(frozen=True)
class Lens:
    size: tuple
    matrix: np.ndarray
    distortion: np.ndarray

    def numbers(self):
        k = self.matrix
        return [*self.size, float(k[0,0]), float(k[1,1]), float(k[0,2]), float(k[1,2]),
                *map(float, self.distortion.ravel())]

    def bounded(self):
        w,h,fx,fy,cx,cy,k1,k2,p1,p2,k3 = self.numbers()
        return (.1*w < fx < 8*w and .1*h < fy < 8*h and 0 <= cx < w and 0 <= cy < h and
                abs(p1) <= .25 and abs(p2) <= .25 and max(abs(k1),abs(k2),abs(k3)) <= 4)


def base(size):
    w,h,fx,fy,cx,cy,*dist = REFERENCE
    scale = size[0]/w
    require(size[1]==h*scale, "Изменилось соотношение сторон кадра")
    return Lens(size, np.array([[fx*scale,0,(cx+.5)*scale-.5],
                                [0,fy*scale,(cy+.5)*scale-.5],[0,0,1.]]), np.array(dist))


def recover_board(detector, board, image, key):
    corners, ids, _, labels = detector.detectBoard(image)
    if ids is None or len(ids) < 20 or labels is None:
        return None
    ids = ids.ravel()
    if (len(set(ids)) != len(ids) or ids.min()<0 or ids.max()>=60 or
            len(set(labels.ravel()))!=len(labels) or labels.min()<0 or labels.max()>=38):
        return None
    # Independent pose and score halves each need a two-dimensional spread.
    image_points = corners.reshape(-1,2)
    if not np.isfinite(image_points).all():
        return None
    halves = (ids//10+ids%10)%2
    for side in (0,1):
        chosen = ids[halves==side]
        if (len(chosen)<8 or len(set(chosen//10))<3 or len(set(chosen%10))<3 or
                board.checkCharucoCornersCollinear(chosen.reshape(-1,1))):
            return None
    return View(key, ids, board.getChessboardCorners()[ids], image_points)


def close_pose(a,b,width):
    overlap,ia,ib = np.intersect1d(a.ids,b.ids,assume_unique=True,return_indices=True)
    if len(overlap)<max(12,.65*min(len(a.ids),len(b.ids))):
        return False
    # Catch a repeated photograph resized by JPEG or with only slight noise.
    diff = np.linalg.norm(a.image[ia]-b.image[ib],axis=1)
    return float(np.percentile(diff,90))<.003*width


def observations(folder, board):
    detector = cv.aruco.CharucoDetector(board)
    size, seen = None, set()
    groups, rejected, used = {}, [], []
    for split,minimum in MIN_VIEWS.items():
        directory = folder/split
        require(directory.is_dir() and not directory.is_symlink(), "Нужны папки tune и test")
        paths = sorted(p for p in directory.iterdir() if not p.name.startswith(".")
                       and p.suffix.lower() in {".jpg",".jpeg",".png"})
        require(len(paths)<=64, "Допускается до 64 снимков в каждой папке")
        group = []
        for number,path in enumerate(paths,1):
            key = split+"-"+str(number).zfill(2)
            require(not path.is_symlink() and path.is_file() and 0<path.stat().st_size<=8*1024*1024,
                    key+" · нужен обычный снимок PNG или JPEG до 8 МиБ")
            # Read dimensions from the encoded frame, with no automatic EXIF rotation.
            image = cv.imread(str(path),cv.IMREAD_GRAYSCALE|cv.IMREAD_IGNORE_ORIENTATION)
            require(image is not None, key+" · снимок не читается")
            current = image.shape[::-1]
            require(current in SUPPORTED and (size is None or size == current),
                    key+" · нужна одна поддерживаемая геометрия 4:3 для двух папок")
            size = current
            digest = hashlib.sha256(image).digest()
            require(digest not in seen, key+" · повтор изображения")
            seen.add(digest)
            view = recover_board(detector,board,image,key)
            if view is None:
                rejected.append(key)
                continue
            for old in used:
                require(not close_pose(view,old,size[0]),
                        key+" и "+old.key+" · почти одинаковое положение мишени")
            used.append(view)
            group.append(view)
        require(len(group)>=minimum, f"{split} · подходят {len(group)} из {len(paths)} кадров. Нужно от {minimum}.")
        groups[split] = group
    return size, groups, rejected


def _fit(views, size):
    rms, k, dist, rotations, _ = cv.calibrateCamera(
        [v.world for v in views], [v.image for v in views], size, None, None,
        flags=cv.CALIB_USE_LU, criteria=(cv.TERM_CRITERIA_EPS|cv.TERM_CRITERIA_COUNT,60,1e-10))
    require(np.isfinite(rms) and np.isfinite(k).all() and np.isfinite(dist).all(),
            "Неустойчивый результат. Переснимите доску с разными наклонами.")
    normals = np.array([cv.Rodrigues(r)[0][:,2] for r in rotations])
    return Lens(size,k,dist.ravel()),float(rms),normals


def grid(size,nx=65,ny=49):
    w,h = size
    return np.stack(np.meshgrid(np.linspace(0,w-1,nx),np.linspace(0,h-1,ny)),axis=-1).reshape(-1,2)


def inverse(lens,points):
    """OpenCV reference inverse. Independent from the 10-step Java implementation."""
    return cv.undistortPointsIter(np.asarray(points,np.float64).reshape(-1,1,2),
             lens.matrix,lens.distortion,None,None,(cv.TERM_CRITERIA_COUNT|cv.TERM_CRITERIA_EPS,100,1e-12)).reshape(-1,2)


def angles(xy):
    x,y=xy.T
    return np.degrees(np.stack((-np.arctan(x),-np.arctan2(y,np.hypot(x,1))),axis=-1))


def stats(values):
    data = np.asarray(values,np.float64)
    require(data.size and np.isfinite(data).all(),"Невозможно оценить остаточную ошибку")
    return dict(n=int(data.size), rms=float(np.sqrt(np.mean(data**2))), median=float(np.median(data)),
                p95=float(np.percentile(data,95)), worst=float(np.max(data)))


def assess_inverse(lens):
    # A valid reprojection alone does not guarantee that the actual Java loop can invert the lens.
    if not lens.bounded():
        return dict(points=0,failed=0,bounded=False,valid=False)
    xy = grid(lens.size)
    k1,k2,p1,p2,k3 = lens.distortion
    raw = (xy-lens.matrix[:2,2])/np.diag(lens.matrix)[:2]
    ideal = inverse(lens,xy)
    x,y = raw[:,0].copy(),raw[:,1].copy()
    active = np.ones(len(x),bool)
    result = np.full_like(raw,np.nan)
    with np.errstate(over="ignore",divide="ignore",invalid="ignore"):
        for _ in range(10):
            r2=x*x+y*y
            radial=1+r2*(k1+r2*(k2+r2*k3))
            active &= (radial>.2) & (radial<5)
            nx=(raw[:,0] - (2*p1*x*y+p2*(r2+2*x*x)))/radial
            ny=(raw[:,1] - (2*p2*x*y+p1*(r2+2*y*y)))/radial
            done=active & ((abs(nx-x)+abs(ny-y))<1e-7)
            result[done,0]=nx[done]
            result[done,1]=ny[done]
            active[done]=False
            x,y=nx,ny
    errors = np.linalg.norm(result-ideal,axis=1)
    valid = np.isfinite(errors) & (errors<=2e-6)
    # Check the local inverse for foldovers across the frame.
    field = ideal.reshape(49,65,2)
    dy,dx = np.gradient(field,axis=(0,1))
    jac=dx[:,:,0]*dy[:,:,1]-dx[:,:,1]*dy[:,:,0]
    return dict(points=int(len(valid)), failed=int(np.sum(~valid)), bounded=True,
                valid=bool(valid.all() and (jac>0).all()))


def coverage(views,size):
    pts = np.concatenate([v.image for v in views],axis=0)
    ix,iy = (pts/[size[0],size[1]]*[4,3]).astype(int).T
    bins = np.bincount(4*iy+ix, minlength=12)
    centers = np.array([v.image.mean(axis=0) for v in views])
    return dict(cells=bins.tolist(),fraction=float(cv.contourArea(cv.convexHull(pts))/(size[0]*size[1])),
                centerSpan=(np.ptp(centers,axis=0)/size).tolist())


def holdout(views,lens):
    """Fit pose on one checkerboard parity, assess on the other, then swap."""
    distances, rays, table = [], [], []
    for view in views:
        parity=(view.ids//10+view.ids%10)%2
        px,rad=[],[]
        for part in (0,1):
            keep=parity==part
            ok,r,t = cv.solvePnP(view.world[keep],view.image[keep],lens.matrix,lens.distortion,
                                 flags=cv.SOLVEPNP_ITERATIVE)
            require(ok,view.key+" · не определено положение мишени")
            check=view.world[~keep]
            camera=check @ cv.Rodrigues(r)[0].T+t.ravel()
            require(np.isfinite(camera).all() and (camera[:,2]>0).all(),view.key+" · невозможная глубина")
            projected = cv.projectPoints(check,r,t,lens.matrix,lens.distortion)[0].reshape(-1,2)
            measured=view.image[~keep]
            px.extend(np.linalg.norm(measured-projected,axis=1))
            direction=np.column_stack((inverse(lens,measured),np.ones(len(measured))))
            # Ray disagreement is conditional on the estimated pose, not absolute pointing accuracy.
            rad.extend(np.degrees(np.arctan2(np.linalg.norm(np.cross(direction,camera),axis=1),
                                             np.einsum("ij,ij->i",direction,camera))))
        distances.extend(px)
        rays.extend(rad)
        table.append(dict(view=view.key, pixels=stats(px), rayDeg=stats(rad)))
    return dict(pixels=stats(distances),rayDeg=stats(rays),views=table)


def delta(candidate, reference):
    xy=grid(candidate.size,9,7)
    shift=angles(inverse(candidate,xy))-angles(inverse(reference,xy))
    magnitude=stats(np.linalg.norm(shift,axis=1))
    return dict(samples=shift.tolist(),grid=[9,7],normDeg=magnitude)


def compare(size,groups,rejected):
    train, test=groups["tune"],groups["test"]
    require(len(train)>=MIN_VIEWS["tune"] and len(test)>=MIN_VIEWS["test"],"Мало кадров")
    cq=coverage(train,size)
    ct=coverage(test,size)
    require(min(cq["centerSpan"])>.15 and cq["fraction"]>.25,
            "Передвигайте доску по полю зрения. Нужны углы и середина.")
    candidate,rms,normals=_fit(train,size)
    reference=base(size)
    inv=assess_inverse(candidate)
    span=np.ptp(normals[:,:2],axis=0).tolist()
    reasons=[]
    scale=size[0]/640
    if rms>scale*.55:
        reasons.append("fit")
    if min(span)<.35:
        reasons.append("geometry")
    if (min(cq["cells"])<8 or min(ct["cells"])<3 or cq["fraction"]<.60 or
            ct["fraction"]<.38 or min(cq["centerSpan"])<.30):
        reasons.append("coverage")
    if rejected:
        reasons.append("rejected")
    shift,stability,verification=None,None,None
    if not inv["valid"]:
        reasons.append("inverse")
    else:
        verification=holdout(test,candidate)
        if verification["pixels"]["p95"]>.95*scale or max(v["pixels"]["p95"] for v in verification["views"])>1.5*scale:
            reasons.append("holdout")
        shift=delta(candidate,reference)
        # Four groups of tuning images. Never use the test images for fitting or selecting a model.
        folds=[]
        for i in range(4):
            sub=[view for j,view in enumerate(train) if j%4!=i]
            fitted,_,_=_fit(sub,size)
            if not assess_inverse(fitted)["valid"]:
                folds.append(None)
            else:
                folds.append(delta(fitted,candidate)["normDeg"]["p95"])
        stability=folds
        if any(x is None or x>.35 for x in folds):
            reasons.append("spread")
    return dict(size=list(size),tuneViews=len(train),testViews=len(test),rejected=rejected,
                tuneCoverage=cq,testCoverage=ct,normalSpan=span,fitRmsPx=rms,
                reference=reference.numbers(),candidate=candidate.numbers(),
                inverse=inv,referenceTest=holdout(test,reference),candidateTest=verification,
                foldP95Deg=stability,shift=shift,reasons=reasons)


def analyze(folder,width_mm,height_mm,marker_mm,synthetic=False):
    board=target(width_mm,height_mm,marker_mm)
    size, groups, rejected=observations(folder,board)
    checks=compare(size,groups,rejected)
    verdict="EXAMPLE_ONLY" if synthetic else ("REPEAT" if checks["reasons"] else "REVIEW_WITH_MENTOR")
    return dict(format=FORMAT,source="DEMO" if synthetic else "LOCAL",verdict=verdict,
                board=[11,7,width_mm,height_mm,marker_mm],opencv=cv.__version__,**checks)


def serialize(report):
    return json.dumps(report,ensure_ascii=False,allow_nan=False,separators=(",",":"))+"\n"


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("folder",type=Path,help="Локальные папки tune и test")
    parser.add_argument("--width-mm",required=True,type=float,help="Ширина всей напечатанной сетки")
    parser.add_argument("--height-mm",required=True,type=float,help="Высота всей напечатанной сетки")
    parser.add_argument("--marker-mm",required=True,type=float,help="Сторона чёрной рамки маркера")
    parser.add_argument("--out",type=Path,required=True,help="Новый JSON для анализа, без изображений")
    args=parser.parse_args()
    try:
        require(args.out.suffix.lower()==".json" and not args.out.exists(),"Нужен новый файл .json")
        data=analyze(args.folder,args.width_mm,args.height_mm,args.marker_mm)
        content=serialize(data)
        with args.out.open("x",encoding="utf-8") as f:
            f.write(content)
        print("Снимки для настройки / контроля",data["tuneViews"],"/",data["testViews"])
        print("Проверка",data["verdict"],*data["reasons"])
        for key in ("referenceTest","candidateTest"):
            if data[key]:
                print(key,"p95",round(data[key]["pixels"]["p95"],3),"px")
        print("Откройте отчёт в тренажёре. Настройки робота и камеры не менялись.")
    except (OSError,ValueError,cv.error) as ex:
        print("Проверка объектива остановлена.",str(ex),file=sys.stderr)
        return 2
    return 0


if __name__=="__main__":
    sys.exit(main())
