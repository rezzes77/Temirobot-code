"""Limelight Python SnapScript. BGR image, upright front camera, blue carpet."""
import cv2
import numpy as np

ROI = [(0.10, 0.20), (0.90, 0.20), (0.99, 0.955), (0.01, 0.955)]
MIN_MATERIAL = 0.22
MIN_CONTRAST = 17
SHOW_MASK = False
BLUE_LOW, BLUE_HIGH = (91, 75, 34), (137, 255, 255)
DIAM_MIN, DIAM_MAX = 0.026, 0.39
AREA_MIN, AREA_MAX = 0.00036, 0.185
MIN_ROUND, MIN_FILL, MIN_ASPECT = 0.62, 0.62, 0.66
MIN_BLUE, MIN_DARK = 0.54, 0.53
MAX_BLOBS = 48
MAGIC = 7301
_seq = 0
_shape = None
_roi = None
_kernel = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (3, 3))


_close = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (7, 7))


def _support(cx, cy, r, maps, candidates):
    dark, floor, material, value = maps
    h, w = dark.shape
    if cx-r < 1 or cy-r < 1 or cx+r >= w-1 or cy+r >= h-1:
        return
    if _roi[int(cy), int(cx)] == 0:
        return
    d = 2.0*r/w
    if not DIAM_MIN <= d <= DIAM_MAX:
        return
    x0, y0 = max(0, int(cx-1.56*r)), max(0, int(cy-1.56*r))
    x1, y1 = min(w, int(cx+1.56*r)+1), min(h, int(cy+1.56*r)+1)
    yy, xx = np.ogrid[y0:y1, x0:x1]
    dist = (xx-cx)**2 + (yy-cy)**2
    core = dist < (0.88*r)**2
    ring = (dist > (1.09*r)**2) & (dist < (1.52*r)**2)
    black = np.count_nonzero(dark[y0:y1, x0:x1][core])/max(1, np.count_nonzero(core))
    blue = np.count_nonzero(floor[y0:y1, x0:x1][ring])/max(1, np.count_nonzero(ring))
    if black < MIN_DARK or blue < MIN_BLUE:
        return
    solid = material[y0:y1, x0:x1][core]
    if np.count_nonzero(solid) < MIN_MATERIAL*solid.size:
        return
    v = value[y0:y1, x0:x1]
    if np.mean(v[ring]) - np.mean(v[core]) < MIN_CONTRAST:
        return
    score = 2.0*d + 0.40*cy/h + 0.10*blue - 0.18*abs(2*cx/w-1)
    candidates.append((score, cx, cy, r))


def _pair(c, rect, maps, candidates):
    x, y, w, h = rect
    blob = np.zeros((h+2, w+2), np.uint8)
    cv2.drawContours(blob, [c], -1, 255, -1, offset=(1-x, 1-y))
    dt = cv2.distanceTransform(blob, cv2.DIST_L2, 5)
    _, r1, _, p1 = cv2.minMaxLoc(dt)
    if r1 < 3:
        return
    cv2.circle(dt, p1, int(1.30*r1), 0, -1)
    _, r2, _, p2 = cv2.minMaxLoc(dt)
    sep = ((p1[0]-p2[0])**2 + (p1[1]-p2[1])**2)**0.5
    if r2 < 0.68*r1 or not 0.80*(r1+r2) < sep < 1.13*(r1+r2):
        return
    if not 0.78 < cv2.contourArea(c)/(np.pi*(r1*r1+r2*r2)) < 1.13:
        return
    pair = []
    for p, r in ((p1,r1), (p2,r2)):
        _support(x+p[0]-1, y+p[1]-1, r, maps, pair)
    if len(pair) == 2:
        candidates.extend(pair)


def runPipeline(image, llrobot):
    global _seq, _shape, _roi
    _seq = 1 + _seq % 1000000
    h, w = image.shape[:2]
    if _shape != (h, w):
        _shape = (h, w)
        _roi = np.zeros((h,w), np.uint8)
        cv2.fillConvexPoly(_roi, np.int32([[x*w, y*h] for x,y in ROI]), 255)
    smooth = cv2.GaussianBlur(image, (5,5) if w >= 480 else (3,3), 0)
    hsv = cv2.cvtColor(smooth, cv2.COLOR_BGR2HSV)
    floor = cv2.inRange(hsv, BLUE_LOW, BLUE_HIGH)
    b,_,r = cv2.split(smooth)
    excess = cv2.subtract(b,r)
    patch = excess[::12,::12]
    samples = patch[(floor[::12,::12] > 0) & (_roi[::12,::12] > 0)]
    ref = float(np.median(samples)) if samples.size > 20 else 135.0
    limit = max(32, min(87, int(0.55*ref)))
    neutral = cv2.inRange(hsv, (0,0,0), (179,145,105))
    tinted = cv2.inRange(hsv, (97,0,0), (157,255,120))
    glint = cv2.inRange(hsv, (115,45,82), (158,190,210))
    dark = neutral | tinted | glint
    dark[(excess > limit) | (_roi == 0)] = 0
    material = dark & cv2.compare(r, cv2.convertScaleAbs(b, alpha=0.40), cv2.CMP_GE)
    maps = (dark, floor, material, hsv[:,:,2])
    mask = cv2.morphologyEx(dark, cv2.MORPH_CLOSE, _close if w >= 480 else _kernel)
    mask = cv2.morphologyEx(mask, cv2.MORPH_OPEN, _kernel)
    contours, _ = cv2.findContours(mask, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    candidates = []
    pairs = 0
    for c in sorted(contours, key=cv2.contourArea, reverse=True)[:MAX_BLOBS]:
        area = cv2.contourArea(c)
        if area < AREA_MIN*w*h:
            break
        if area > AREA_MAX*w*h:
            continue
        x,y,bw,bh = cv2.boundingRect(c)
        aspect = min(bw,bh)/max(bw,bh)
        outline = cv2.approxPolyDP(c, max(0.8, 0.025*min(bw,bh)), True)
        length = cv2.arcLength(outline,True)
        (cx,cy), radius = cv2.minEnclosingCircle(c)
        roundness = 4*np.pi*area/max(1,length*length)
        fill = area/max(1,np.pi*radius*radius)
        rect = cv2.minAreaRect(c)[1]
        rectangularity = area/max(1,rect[0]*rect[1])
        if rectangularity > 0.91:
            continue
        if aspect >= MIN_ASPECT and roundness >= MIN_ROUND and fill >= MIN_FILL:
            _support(cx,cy,radius,maps,candidates)
        elif pairs < 3 and aspect >= 0.35 and min(bw,bh)>=DIAM_MIN*w:
            pairs += 1
            _pair(c,(x,y,bw,bh),maps,candidates)
    out = [MAGIC,_seq,0,0,0,0,0,0]
    first = np.array([[]])
    if SHOW_MASK:
        image[:] = cv2.cvtColor(mask, cv2.COLOR_GRAY2BGR)
    for i, (_,cx,cy,radius) in enumerate(sorted(candidates,reverse=True)[:2]):
        j = 2+3*i
        out[j:j+3] = [float(2*cx/w-1), float(cy/h), float(2*radius/w)]
        center = (int(round(cx)),int(round(cy)))
        rad = max(1,int(round(radius)))
        if i == 0:
            first = cv2.ellipse2Poly(center,(rad,rad),0,0,360,15).reshape(-1,1,2)
        cv2.circle(image,center,rad,(0,255,0) if i==0 else (0,200,255),2)
    label = "BB2 N=%d #%d" % (min(2,len(candidates)), _seq)
    for color, thick in [((0,0,0),3), ((0,255,255),1)]:
        cv2.putText(image, label, (6,h-9), cv2.FONT_HERSHEY_SIMPLEX, 0.55, color, thick)
    return first, image, out
