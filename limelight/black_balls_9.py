"""Temirobot BB9.5 - LL3A Python SnapScript. Upright BGR view of blue carpet."""
import cv2
import numpy as np

# Paste this entire file into the Limelight. No file, clock or network access.
WORK_WIDTH = 320
BLUE_GAP = 67             # upper bound on carpet B - R threshold
MIN_CONTRAST = 19
MIN_DIAMETER = .036       # ordinary carpet, fraction of image width
FAR_DIAMETER = .018       # saturated blue carpet, with two-frame confirmation
SMALL_RADIUS = 9          # pixels at working resolution
MAX_DIAMETER = .39
DRAW = True               # set False for timing without the BB9.5 overlay
SHOW_MASK = False         # optional mask inset in the upper right
MAX_CONTOURS = 48
MAX_CHECKS = 10
MAX_PAIRS = 2
_seq = 0
_previous = []
_key = None
_masks = {}
_k3 = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (3, 3))
_k5 = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (5, 5))
_empty = np.array([[]])
# Team LL3A /cal-default at 1280x960. Only for full-sensor upright 4:3.
_K = np.array([[1221.445, 0., 637.226], [0., 1223.398, 502.549], [0., 0., 1.]])
_D = np.array([.17716814022120847, -.4573406421907695, .002752733239126054,
               .00036002841308005, .17825941966394934])
_pixel = np.empty((1, 1, 2), np.float64)


def _angles(cx, cy, w, h):
    # Plane angles relative to the lens. FTC team axes: left and up positive.
    _pixel[0, 0] = ((cx+.5)*1280/w-.5, (cy+.5)*960/h-.5)
    xy = cv2.undistortPoints(_pixel, _K, _D)[0, 0]
    yaw, pitch = -np.degrees(np.arctan(xy))
    return float(yaw), float(pitch)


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
    _previous.clear()


def _disks(r, far=False):
    # Reuse masks for integer radii. No floating point distance map per ball.
    masks = _masks.get((r,far))
    if masks is None:
        half = int((1.85 if far else 1.50) * r)
        center = (half, half)
        ring = np.zeros((2*half+1, 2*half+1), np.uint8)
        core = np.zeros_like(ring)
        cv2.circle(ring, center, half, 255, -1)
        cv2.circle(ring, center, int(1.10*r), 0, -1)
        cv2.circle(core, center, int(.82*r), 255, -1)
        masks = (half, core, ring)
        _masks[r,far] = masks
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


def _hole_pair(patch, core, b, fb, r):
    # Two separated bright spots on the original dark shell. Suppressing
    # the first spot also rejects a single reflection or a central opening.
    a = cv2.bitwise_and(patch, core)
    _, peak, _, pos = cv2.minMaxLoc(a)
    if peak-b < max(49, .21*fb):
        return False
    cv2.circle(a, pos, round(.68*r), 0, -1)
    return cv2.minMaxLoc(a)[1] - b > max(24, .17*fb)


def _perforated(frame, floor_b):
    w, h = _size
    # A low camera sees the wall behind the top of a distant ball.
    # Estimate the start of the carpet in five-row bands. The local test
    # below the ball still has to pass, even if there is no clear horizon.
    cv2.extractChannel(frame, 1, _tmp)
    cv2.subtract(_b, _tmp, _tmp)
    cv2.inRange(frame, (int(.47*floor_b),0,0), (255,255,max(32,int(.19*floor_b))), _gap)
    cv2.inRange(_tmp, int(.17*floor_b), 255, _dark)
    cv2.bitwise_and(_gap, _dark, _gap)
    rows = cv2.resize(_gap, (1,h//5), interpolation=cv2.INTER_AREA).ravel()
    horizon = int(np.argmax((rows[1:]>85) & (rows[:-1]>85)))*5
    start = max(0, horizon-22)
    # At high exposure the carpet clips in blue. When dim, use B-G as
    # well, to separate blue shadows from the cyan sheen on a black ball.
    _dark[:start] = 0
    region = _dark[start:]
    if floor_b > 200:
        cv2.inRange(_b[start:], 0, int(.72*floor_b), region)
        cv2.morphologyEx(region, cv2.MORPH_CLOSE, _k3, dst=region)
        cv2.morphologyEx(region, cv2.MORPH_OPEN, _k3, dst=region)
    else:
        cv2.inRange(_tmp[start:], 0, int(.26*floor_b), region)
        cv2.inRange(_b[start:], 0, int(.90*floor_b), _tmp[start:])
        cv2.bitwise_and(region, _tmp[start:], region)
        cv2.morphologyEx(region, cv2.MORPH_OPEN, _k3, dst=region)
        cv2.morphologyEx(region, cv2.MORPH_CLOSE, _k5, dst=region)
    edges = cv2.findContours(region, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)[-2]
    if not edges:
        return []
    cv2.drawContours(region, edges, -1, 255, -1)
    # Local maxima split touching balls. Never synthesize a peak at the horizon.
    depth = cv2.distanceTransform(region, cv2.DIST_L2, 3)
    # Rank only the peaks. Scanning the full distance map for each
    # candidate separately is expensive on the camera.
    peaks = _tmp[start:]
    cv2.compare(depth, cv2.dilate(depth, _k5), cv2.CMP_GE, peaks)
    cv2.bitwise_and(peaks, cv2.compare(depth, FAR_DIAMETER*w/2, cv2.CMP_GE), peaks)
    peaks[:max(12, horizon-9)-start] = 0
    points = cv2.findNonZero(peaks)
    if points is None or len(points) > 1024:
        return []
    xs, ys = points[:, 0, 0], points[:, 0, 1]
    radii = depth[ys, xs]
    hits = []
    checks = 0
    for i in np.argsort(-radii, kind='mergesort'):
        x, y = int(xs[i]), int(ys[i])
        if not peaks[y, x]:
            continue
        if checks >= 18 or len(hits) >= 8:
            break
        checks += 1
        r = float(radii[i])
        d = 2*r/w
        cv2.circle(peaks, (x, y), int(1.38*r), 0, -1)
        y += start
        if d > MAX_DIAMETER or y+_top < .20*(h+_top) or min(x,w-x,y,h-y) < .6*r:
            continue
        tiny = r < 6
        if tiny:
            # Losing one pixel of radius to a reflection is significant
            # at this scale. Recenter only compact, isolated silhouettes.
            half = int(r+3)
            if min(x, w-1-x, y, h-1-y) < half:
                continue
            window = _dark[y-half:y+half+1, x-half:x+half+1]
            mm = cv2.moments(window, True)
            area = mm['m00']
            if not 1 <= area <= 5.6*r*r:
                continue
            if area-cv2.countNonZero(window[1:-1, 1:-1]) > half:
                continue
            dx, dy = mm['m10']/area-half, mm['m01']/area-half
            if dx*dx+dy*dy > (.52*r)**2:
                continue
            x, y = x+round(dx), y+round(dy)
            r = max(r, (area/np.pi)**.5)
        small = r < SMALL_RADIUS
        # At high exposure bright upper edges erode the measured
        # radius. Sample slightly farther out to clear the shell.
        wide = small or (floor_b > 200 and r < 14)
        pad, core, ring = _disks(int(r+.5), wide)
        l, t = max(0, x-pad), max(0, y-pad)
        right, bottom = min(w, x+pad+1), min(h, y+pad+1)
        rect = np.s_[t:bottom, l:right]
        crop = np.s_[t-y+pad:bottom-y+pad, l-x+pad:right-x+pad]
        core, ring = core[crop], ring[crop]
        # The annulus must be largely clear on all sides. Only its
        # bottom arc must contain carpet, so a white wall is harmless.
        occ = cv2.mean(_dark[rect], ring)[0]
        if occ > (62 if tiny else 104):
            continue
        j = y-t+int(r*(.70 if small else .28))
        if cv2.mean(_gap[rect][j:], ring[j:])[0] < 87:
            continue
        patch = frame[rect]
        fb, fg, fr, _ = cv2.mean(patch[j:], ring[j:])
        if fb < max(35, 1.16*fg) or fr > (.30 if small else .18)*fb+3:
            continue
        avg, sd = cv2.meanStdDev(patch, mask=core)
        b, g, red = avg[:, 0]
        if b >= .69*fb or g >= .75*fb or red >= .45*fb:
            continue
        if occ > 65 and red > .27*b:
            continue
        # Subpixel holes blur at range. Allow less texture only on an
        # isolated silhouette with strong contrast against the carpet.
        texture = .045 if tiny and occ < 36 and b < .60*fb else .065
        if small and (sd[0,0] < texture*fb or y+r >= h-1 or g < .30*b):
            continue
        # The individual holes can be subpixel on far balls.
        if not tiny and not _hole_pair(_b[rect], core, b, fb, r):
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


def _confirm(hits):
    # Small candidates and clipped background rings need a second frame.
    # Never emit an old coordinate when a detection is lost.
    w, h = _size
    confirmed = []
    for hit in hits:
        _, x, y, r = hit
        full = min(x, w-1-x, y, h-1-y) >= int(1.5*r)
        if (r >= SMALL_RADIUS and full) or any(
                .65*r <= pr <= 1.55*r and (x-px)**2+(y-py)**2 <= max(3, .8*r)**2
                for _, px, py, pr in _previous):
            confirmed.append(hit)
    _previous[:] = hits
    return confirmed


def runPipeline(image, llrobot):
    global _seq
    _seq = 1 + _seq % 1000000
    # Invalid input has no valid frame dimensions. Send no observations.
    packet = [7401, _seq] + [0]*30
    if image.ndim != 3 or image.shape[2] != 3 or image.shape[1] < 80 or image.shape[0] < 60:
        _previous.clear()
        return _empty, image, packet
    h, w = image.shape[:2]
    if _key != (w, h, WORK_WIDTH):
        _prepare(w, h)
    ww, hh = _size
    start = int(round(h*_top/(hh+_top)))
    frame = image[start:]
    if ww != w:
        frame = cv2.resize(frame, _size, dst=_small, interpolation=cv2.INTER_AREA)
    hits, note = _find(frame)
    if note == " BLUE":
        hits = _confirm(hits)
    else:
        _previous.clear()
    # Fixed-size PythonOut. Metadata and primary angles, then up to eight
    # normalized (x right, y down from top, diameter / image width) triples.
    packet[2:6] = [min(8, len(hits)), w, h, int(w*3 == h*4)]
    contour = _empty
    for i, (_, x, y, r) in enumerate(sorted(hits, reverse=True)[:8]):
        cx = (x+.5)*w/ww-.5
        cy = start+(y+.5)*(h-start)/hh-.5
        j = 8+3*i
        packet[j:j+3] = [float(2*cx/w-1), float(cy/h), float(2*r/ww)]
        if i == 0 and packet[5]:
            packet[6:8] = _angles(cx, cy, w, h)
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
        label = 'BB9.5 N=%d%s' % (packet[2], note)
        if packet[2] and packet[5]:
            label += ' L%+.1f U%+.1f' % (packet[6], packet[7])
        cv2.putText(image, label, (5, h-8), cv2.FONT_HERSHEY_SIMPLEX, .55, (0, 0, 0), 3)
        cv2.putText(image, label, (5, h-8), cv2.FONT_HERSHEY_SIMPLEX, .55, (0, 255, 255), 1)
    return contour, image, packet
