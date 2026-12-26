"""Temirobot BB9.3 - LL3A Python SnapScript. Upright BGR view of blue carpet."""
import cv2
import numpy as np

# Paste this entire file into the Limelight. No file, clock or network access.
WORK_WIDTH = 320
BLUE_GAP = 67             # upper bound on carpet B - R threshold
MIN_CONTRAST = 19
MIN_DIAMETER = .036       # fraction of image width; reject small background details
MAX_DIAMETER = .39
DRAW = True               # set False for timing without the BB9.3 overlay
SHOW_MASK = False         # optional mask inset in the upper right
MAX_CONTOURS = 48
MAX_CHECKS = 10
MAX_PAIRS = 2
_seq = 0
_key = None
_masks = {}
_k3 = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (3, 3))
_k5 = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (5, 5))
_empty = np.array([[]])


def _prepare(w, h):
    global _key, _top, _size, _small, _b, _r, _gap, _dark, _tmp
    width = min(WORK_WIDTH, w)
    height = int(round(h * width / w))
    _top = height // 8
    _size = (width, height - _top)
    shape = (_size[1], width)
    _small = np.empty(shape + (3,), np.uint8)
    _b, _r, _gap, _dark, _tmp = [np.empty(shape, np.uint8) for _ in range(5)]
    _key = (w, h, WORK_WIDTH)
    _masks.clear()


def _disks(r):
    # Reuse masks for integer radii. No floating point distance map per ball.
    masks = _masks.get(r)
    if masks is None:
        half = int(1.50 * r)
        center = (half, half)
        ring = np.zeros((2*half+1, 2*half+1), np.uint8)
        core = np.zeros_like(ring)
        cv2.circle(ring, center, half, 255, -1)
        cv2.circle(ring, center, int(1.10*r), 0, -1)
        cv2.circle(core, center, int(.82*r), 255, -1)
        masks = (half, core, ring)
        _masks[r] = masks
    return masks


def _target(frame, x, y, r):
    w, h = _size
    d = 2*r/w
    if not MIN_DIAMETER <= d <= MAX_DIAMETER or y+_top < .20*(h+_top):
        return None
    if x-r < 1 or x+r >= w-1 or y-r < 1 or y+r >= h-1:
        return None
    u, v = int(x+.5), int(y+.5)
    pad, core, ring = _disks(int(r+.5))
    left, top = max(0, u-pad), max(0, v-pad)
    right, bottom = min(w, u+pad+1), min(h, v+pad+1)
    rect = np.s_[top:bottom, left:right]
    if (bottom-top, right-left) != core.shape:
        crop = np.s_[top-v+pad:bottom-v+pad, left-u+pad:right-u+pad]
        core, ring = core[crop], ring[crop]
    if cv2.mean(_dark[rect], core)[0] < 135:
        return None
    # _gap is 255 on pixels with a strong blue component.
    blue = cv2.mean(_gap[rect], ring)[0]
    if blue < 132:
        return None
    patch = frame[rect]
    b, g, red, _ = cv2.mean(patch, core)
    fb, fg, fr, _ = cv2.mean(patch, ring)
    if fb < 1.15*fg or fb < 1.30*fr or fb-max(b, g, red) < MIN_CONTRAST:
        return None
    # A blue shadow retains carpet chroma. A black ball may have a blue cast.
    if red < .225*b or red > 1.28*b+5 or g > 1.28*b+6 or red > 1.55*g+8:
        return None
    score = 2*d + .40*(y+_top)/(h+_top) + .10*blue/255 - .18*abs(2*x/w-1)
    return (score, x, y, r)


def _pair(frame, c, x, y, bw, bh, area, hits):
    # Only for elongated, ball-sized components. Never transform the whole image.
    blob = np.zeros((bh+2, bw+2), np.uint8)
    cv2.drawContours(blob, [c], -1, 255, -1, offset=(1-x, 1-y))
    dt = cv2.distanceTransform(blob, cv2.DIST_L2, 3)
    _, r1, _, p1 = cv2.minMaxLoc(dt)
    if r1 < 3:
        return
    cv2.circle(dt, p1, int(1.30*r1), 0, -1)
    _, r2, _, p2 = cv2.minMaxLoc(dt)
    sep = ((p1[0]-p2[0])**2 + (p1[1]-p2[1])**2)**.5
    if r2 < .66*r1 or not .78*(r1+r2) < sep < 1.22*(r1+r2):
        return
    if not .72 < area/(np.pi*(r1*r1+r2*r2)) < 1.26:
        return
    pair = []
    for p, r in ((p1, r1), (p2, r2)):
        t = _target(frame, x+p[0]-1, y+p[1]-1, r)
        if t is None:
            return
        pair.append(t)
    hits.extend(pair)


def _perforated(frame, floor_b):
    # In very blue light the red channel of both carpet and ball clips to 0.
    # Use the blue channel itself as luminance. A bright hole inside a dark
    # object is useful evidence, but must not split the object into pieces.
    w, h = _size
    # The upper hemisphere catches a cyan highlight. B-G keeps that surface
    # connected, while separating the blue shadow below it from the shell.
    cv2.extractChannel(frame, 1, _tmp)
    cv2.subtract(_b, _tmp, _tmp)
    cv2.inRange(_tmp, 0, int(.26*floor_b), _dark)
    cv2.inRange(_b, 0, int(.90*floor_b), _tmp)
    cv2.bitwise_and(_dark, _tmp, _dark)
    cv2.morphologyEx(_dark, cv2.MORPH_OPEN, _k3, dst=_dark)
    cv2.morphologyEx(_dark, cv2.MORPH_CLOSE, _k5, dst=_dark)
    edges = cv2.findContours(_dark, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)[-2]
    if not edges:
        return []
    cv2.drawContours(_dark, edges, -1, 255, -1)
    depth = cv2.distanceTransform(_dark, cv2.DIST_L2, 3)
    hits = []
    for _ in range(14):
        _, r, _, (x, y) = cv2.minMaxLoc(depth)
        d = 2*r/w
        if d < MIN_DIAMETER or len(hits) >= 8:
            break
        cv2.circle(depth, (x, y), int(1.38*r), 0, -1)
        if d > MAX_DIAMETER or y+_top < .20*(h+_top) or min(x,w-x,y,h-y) < .6*r:
            continue
        pad, core, ring = _disks(int(r+.5))
        l, t = max(0, x-pad), max(0, y-pad)
        right, bottom = min(w, x+pad+1), min(h, y+pad+1)
        rect = np.s_[t:bottom, l:right]
        crop = np.s_[t-y+pad:bottom-y+pad, l-x+pad:right-x+pad]
        ring = ring[crop]
        if cv2.mean(_dark[rect], ring)[0] > 150:
            continue
        patch = frame[rect]
        fb, fg, fr, _ = cv2.mean(patch, ring)
        if fb < max(35, 1.20*fg) or fr > .175*fb+3:
            continue
        avg, sd = cv2.meanStdDev(patch, mask=core[crop])
        b, g, red = avg[:, 0]
        if b >= .70*fb or g >= .75*fb or red >= .60*fb:
            continue
        if sd[0,0] <= .09*fb and red < .22*b:
            continue
        score = 2*d + .40*(y+_top)/(h+_top) - .18*abs(2*x/w-1)
        hits.append((score, x, y, r))
    return hits


def _find(frame):
    w, h = _size
    cv2.extractChannel(frame, 0, _b)
    cv2.extractChannel(frame, 2, _r)
    cv2.subtract(_b, _r, _gap)
    threshold = max(35, min(BLUE_GAP, .70*cv2.mean(_gap)[0]))
    cv2.threshold(_gap, threshold, 255, cv2.THRESH_BINARY, _gap)
    # A glossy black ball can reflect as much blue as the carpet. Measure
    # the background rather than deleting every blue pixel from the ball.
    floor_b, floor_g, floor_r, _ = cv2.mean(frame, _gap)
    if floor_b < 42 or cv2.countNonZero(_gap) < w*h//40:
        _dark.fill(0)
        return [], " LOW BLUE"
    # Local floor in the lower half is less affected by walls and lights.
    blue, _, red, _ = cv2.mean(frame[h//2:], _gap[h//2:])
    if blue > 42 and red < .12*blue:
        return _perforated(frame, floor_b), " BLUE"
    limits = (int(.90*floor_b), max(94, int(floor_g)), max(112, int(floor_r)+16))
    cv2.inRange(frame, (0, 0, 0), limits, _dark)
    cv2.convertScaleAbs(_b, _tmp, alpha=.22)
    cv2.compare(_r, _tmp, cv2.CMP_GE, _tmp)
    cv2.bitwise_and(_dark, _tmp, _dark)
    cv2.morphologyEx(_dark, cv2.MORPH_OPEN, _k3, dst=_dark)
    if not cv2.countNonZero(_dark):
        return [], ""
    cv2.morphologyEx(_dark, cv2.MORPH_CLOSE, _k5, dst=_dark)
    contours = cv2.findContours(_dark, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)[-2]
    if len(contours) > MAX_CONTOURS:
        # One bounded retry to reject small speckles on a textured carpet.
        cv2.morphologyEx(_dark, cv2.MORPH_OPEN, _k5, dst=_dark)
        contours = cv2.findContours(_dark, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)[-2]
        if len(contours) > MAX_CONTOURS:
            return [], " NOISY"
    hits = []
    checks = pairs = 0
    min_area = .00036*w*(h+_top)
    for c in sorted(contours, key=cv2.contourArea, reverse=True):
        area = cv2.contourArea(c)
        if area < min_area or checks >= MAX_CHECKS:
            break
        x, y, bw, bh = cv2.boundingRect(c)
        small, large = min(bw, bh), max(bw, bh)
        if small < MIN_DIAMETER*w*.76 or small > MAX_DIAMETER*w*1.12:
            continue
        aspect = small/large
        if aspect < .34 or area > .91*bw*bh or area < .43*bw*bh:
            continue
        checks += 1
        if aspect >= .68:
            (cx, cy), radius = cv2.minEnclosingCircle(c)
            # Perforations and highlights break up the silhouette even when the
            # bounding box is nearly square. Keep the tighter cut on oblong shapes.
            min_fill = .50 if aspect >= .82 else .62
            if area < min_fill*np.pi*radius*radius:
                continue
            sides = cv2.minAreaRect(c)[1]
            if area > .91*sides[0]*sides[1]:
                continue
            t = _target(frame, cx, cy, radius)
            if t is not None:
                hits.append(t)
        elif pairs < MAX_PAIRS and large <= 2*MAX_DIAMETER*w:
            pairs += 1
            _pair(frame, c, x, y, bw, bh, area, hits)
    return hits, ""


def runPipeline(image, llrobot):
    global _seq
    _seq = 1 + _seq % 1000000
    h, w = image.shape[:2]
    packet = [7301, _seq, 0, 0, 0, 0, 0, 0]
    if w < 80 or h < 60 or image.ndim != 3 or image.shape[2] != 3:
        return _empty, image, packet
    if _key != (w, h, WORK_WIDTH):
        _prepare(w, h)
    ww, hh = _size
    start = int(round(h*_top/(hh+_top)))
    frame = image[start:]
    if ww != w:
        frame = cv2.resize(frame, _size, dst=_small, interpolation=cv2.INTER_AREA)
    hits, note = _find(frame)
    contour = _empty
    for i, (_, x, y, r) in enumerate(sorted(hits, reverse=True)[:8]):
        cx = (x+.5)*w/ww-.5
        cy = start+(y+.5)*(h-start)/hh-.5
        if i < 2:
            j = 2+3*i
            packet[j:j+3] = [float(2*cx/w-1), float(cy/h), float(2*r/ww)]
        center = (int(cx+.5), int(cy+.5))
        radius = max(1, int(r*w/ww+.5))
        if i == 0:
            contour = cv2.ellipse2Poly(center, (radius, radius), 0, 0, 360, 15).reshape(-1, 1, 2)
        if DRAW:
            color = (0, 255, 0) if i == 0 else (0, 200, 255) if i == 1 else (255, 255, 255)
            cv2.circle(image, center, radius, color, max(1, w//320))
    if DRAW:
        if SHOW_MASK:
            mw, mh = w//4, h//4
            image[:mh, w-mw:] = cv2.cvtColor(cv2.resize(_dark, (mw, mh)), cv2.COLOR_GRAY2BGR)
        label = 'BB9.3 N=%d%s' % (min(8, len(hits)), note)
        cv2.putText(image, label, (5, h-8), cv2.FONT_HERSHEY_SIMPLEX, .55, (0, 0, 0), 3)
        cv2.putText(image, label, (5, h-8), cv2.FONT_HERSHEY_SIMPLEX, .55, (0, 255, 255), 1)
    return contour, image, packet
