"""Temirobot NEXT · BB26.3 · standalone Limelight 3A SnapScript, unmirrored BGR.
P=1 POLLEN, R=2 red NECTAR, B=3 blue NECTAR. No motor, network or filesystem APIs.
"""
import cv2
import numpy as np

WORK_WIDTH = 320
DRAW = True                 # False after setup removes overlay work
DISPLAY = 0                 # 0 all, 1 yellow, 2 red, 3 blue. Packet always covers all colors.
MIN_RADIUS = 3.0            # pixels at 320 wide
MAX_DETECTIONS = 12
TRACK = True
MORPH = False
SPLIT = True
_SIGNATURE = 7602
_NONE = np.empty((0, 1, 2), np.int32)
_COLORS = ((230, 230, 230), (0, 236, 255), (60, 72, 255), (255, 184, 49))
_NAME = ('-', 'P', 'R', 'B')
_KERNEL = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (3, 3))
_CLEAN = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (5, 5))
_HOLES = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (9, 9))
_seq = 0
_previous = []
_dims = None


def _masks(hsv, info=None):
    yellow = cv2.inRange(hsv, (14, 91, 36), (40, 255, 255))
    red = cv2.bitwise_or(cv2.inRange(hsv, (0, 121, 36), (11, 255, 255)),
                         cv2.inRange(hsv, (167, 121, 36), (179, 255, 255)))
    blue = cv2.inRange(hsv, (102, 134, 36), (138, 255, 255))
    # Only pay for a background estimate if blue occupies a large part of the view.
    # A small grid keeps this independent of the number of contours in carpet texture.
    if cv2.countNonZero(blue) > .16*blue.size:
        sample = hsv[::12,::12][blue[::12,::12] != 0]
        if len(sample) >= 9:
            _, sat, value = map(int, np.median(sample, axis=0))
            if sat >= 222 and info is not None:
                info[0] |= 4
            if sat >= 243:
                # Very saturated carpet. Reject its visible texture before grouping.
                blue = cv2.inRange(hsv, (102,143,46), (138,sat-14,255))
                blue = cv2.morphologyEx(blue,cv2.MORPH_OPEN,_CLEAN)
            else:
                if sat < 201:
                    step = 12 if sat < 185 or value < 105 else 8
                    blue = cv2.inRange(hsv, (102,max(146,sat+step),36), (138,255,255))
                    kernel = _CLEAN
                else:
                    # Remove a carpet band using the spread on the same grid. Retain
                    # brightness differences even for shells with similar saturation.
                    deviations = np.abs(sample[:,1].astype(np.int16)-sat)
                    ds = max(9, min(22, 3*int(np.median(deviations))))
                    dv = max(24,round(.22*value))
                    carpet = cv2.inRange(hsv,(102,sat-ds,value-dv),(138,sat+ds,value+dv))
                    blue = cv2.subtract(blue,carpet)
                    kernel = _HOLES
                blue = cv2.morphologyEx(blue,cv2.MORPH_OPEN,_KERNEL)
                blue = cv2.morphologyEx(blue,cv2.MORPH_CLOSE,kernel)
    return yellow, red, blue


def _features(hsv, contour, x, y, r, w, h, area):
    # Holes belong to the silhouette. RETR_EXTERNAL keeps them out of the perimeter.
    aspect = min(w, h) / max(w, h)
    fill = area / (3.141593*r*r)
    edge = cv2.approxPolyDP(contour,max(.78,.022*r),True)
    circ = min(1., 12.56637*area/max(1., cv2.arcLength(edge, True)**2))
    # Fixed sample count, independent of target radius. Helps reject flat stickers/tape.
    u, v, a = int(x+.5), int(y+.5), max(1, int(r*.52+.5))
    v1, v2 = int(hsv[v-a, u, 2]), int(hsv[v+a, u, 2])
    w1, w2 = int(hsv[v, u-a, 2]), int(hsv[v, u+a, 2])
    c = int(hsv[v, u, 2])
    high, low = max(v1,v2,w1,w2,c), min(v1,v2,w1,w2,c)
    shade = (high-low) / max(15,high)
    evidence = .35  # unresolved at distance; don't require visible holes on a tiny silhouette
    if aspect >= .55 and fill >= .47 and circ >= .43:
        span = int(r*.56)
        center = hsv[v-span:v+span+1,u-span:u+span+1,2]
        mean, deviation = cv2.meanStdDev(center)
        if deviation[0,0] < 0.14*mean[0,0]:
            evidence = 0.  # a narrow stripe across a flat disk can fool five samples
        elif r >= 12:
            patch = cv2.resize(center,(19,19),interpolation=cv2.INTER_AREA)
            holes = cv2.morphologyEx(patch,cv2.MORPH_BLACKHAT,_HOLES)
            evidence = int(holes[2:17,2:17].max()) / max(15,int(patch.max()))
    return aspect, fill, circ, shade, min(1., r/15.), min(1., area/(w*h)), evidence


def _quality(f):
    aspect, fill, circ, shade, size, density, evidence = f
    if aspect < .57 or fill < .51 or circ < .47 or density < .40:
        return 0.
    if evidence < .16:
        return 0.
    if size > .53 and (shade < .085 or (shade < .24 and circ < .64)):
        return 0.
    return min(.99, .08+.21*aspect+.25*fill+.21*circ+.14*min(1.,shade*3)+.10*size)


def _separate(cnt, left, top, w, h):
    # Work only on a small filled ROI. Two high peaks plus a real neck reject solid pipes.
    patch = np.zeros((h+2,w+2),np.uint8)
    origin = (1-left,1-top)
    cv2.drawContours(patch,[cnt],0,255,-1,offset=origin)
    dist = cv2.distanceTransform(patch,cv2.DIST_L2,5)
    _,a,_,p = cv2.minMaxLoc(dist)
    if a < 4 or 2*a < .62*min(w,h):
        return ()
    rest = dist.copy()
    cv2.circle(rest,p,round(1.28*a),0,-1)
    _,b,_,q = cv2.minMaxLoc(rest)
    dx,dy = q[0]-p[0], q[1]-p[1]
    if b < .61*a or not (.71*(a+b))**2 <= dx*dx+dy*dy <= (1.15*(a+b))**2:
        return ()
    mx,my = (p[0]*b+q[0]*a)/(a+b), (p[1]*b+q[1]*a)/(a+b)
    if dist[round(my),round(mx)] > .86*b:
        return ()
    yy,xx = np.ogrid[:h+2,:w+2]
    region = (xx-mx)*dx+(yy-my)*dy < 0
    parts = []
    for keep in (region,~region):
        mask = np.where(keep,patch,0).astype(np.uint8)
        pieces = cv2.findContours(mask,cv2.RETR_EXTERNAL,cv2.CHAIN_APPROX_SIMPLE)[-2]
        if not pieces:
            return ()
        part = max(pieces,key=cv2.contourArea)
        part[:,:,0] += left-1
        part[:,:,1] += top-1
        parts.append(part)
    return parts


def _detect(frame, morph=False, scoring=_quality, collect=None, split=SPLIT):
    height, width = frame.shape[:2]
    hsv = cv2.cvtColor(frame, cv2.COLOR_BGR2HSV)
    found = []
    info = [0]
    masks = _masks(hsv,info)
    flags = info[0]
    for color, mask in enumerate(masks, 1):
        if morph:
            mask = cv2.morphologyEx(mask, cv2.MORPH_CLOSE, _KERNEL)
        contours = cv2.findContours(mask, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)[-2]
        # On extreme clutter report overload rather than spending the cycle in Python.
        if len(contours) > 72:
            flags |= 1
            continue
        pending = list(contours)
        split_budget = 4
        for index,cnt in enumerate(pending):
            left, top, w, h = cv2.boundingRect(cnt)
            if w < 5 or h < 5 or max(w,h) > .57*width or min(w,h)*2.4 < max(w,h):
                continue
            area = cv2.contourArea(cnt)
            if area < 15:
                continue
            if (split and split_budget and index < len(contours) and min(w,h) >= 9
                    and .38*w*h < area < (.70 if min(w,h) >= .84*max(w,h) else .85)*w*h):
                split_budget -= 1
                parts = _separate(cnt,left,top,w,h)
                if parts:
                    pending.extend(parts)
                    continue
            (x,y),radius = cv2.minEnclosingCircle(cnt)
            if (split and split_budget and index < len(contours) and area > 100
                    and .28 < area/(3.141593*radius*radius) < .52):
                # Remove a thin same-color line attached to a much larger ball.
                split_budget -= 1
                roi = np.zeros((h+2,w+2),np.uint8)
                cv2.drawContours(roi,[cnt],0,255,-1,offset=(1-left,1-top))
                roi = cv2.morphologyEx(roi,cv2.MORPH_OPEN,_CLEAN)
                pieces = cv2.findContours(roi,cv2.RETR_EXTERNAL,cv2.CHAIN_APPROX_SIMPLE)[-2]
                if pieces:
                    child = max(pieces,key=cv2.contourArea)
                    if cv2.contourArea(child) > .60*area:
                        child[:,:,0] += left-1
                        child[:,:,1] += top-1
                        pending.append(child)
                        continue
            margin = max(2.,radius*.57+1)
            if radius < MIN_RADIUS or radius > .28*width or not (margin <= x < width-margin and margin <= y < height-margin):
                continue
            # A thin colored ring may have the same outer contour as a full disk.
            u, v, span = round(x), round(y), int(radius*.54)
            core = mask[v-span:v+span+1,u-span:u+span+1]
            if cv2.countNonZero(core) < 0.25*core.size:
                continue
            features = _features(hsv,cnt,x,y,radius,w,h,area)
            if collect is not None:
                collect.append((color,x,y,radius,features))
            q = scoring(features)
            if q < .5 or (flags & 4 and color == 3 and (radius < 4.2 or q < 0.73)):
                continue
            if color == 3 and radius >= 6 and features[1] < .84:
                # Blend contour moments with the enclosing circle to reduce shadow bias.
                m = cv2.moments(cnt)
                x = .45*x + .55*m['m10']/m['m00']
                y = .45*y + .55*m['m01']/m['m00']
                radius = .40*radius + .60*(area/3.141593)**.5
            found.append((color,x,y,radius,q,cnt))
    if len(found) > MAX_DETECTIONS:
        flags |= 1
    found.sort(key=lambda a: a[3]*a[4], reverse=True)
    return found[:MAX_DETECTIONS], flags


def _tracked(raw, previous):
    # Never predict an invisible ball. One previous frame, one-to-one matching only.
    out, history = [], []
    used = set()
    for code,x,y,r,q,cnt in raw:
        best, error = -1, 1e9
        for i,(k,px,py,pr) in enumerate(previous):
            if i in used or code != k or not .62*pr <= r <= 1.62*pr:
                continue
            d = (x-px)**2 + (y-py)**2
            if d < error and d <= max(14., r*1.5)**2:
                best, error = i, d
        history.append((code,x,y,r))
        if best >= 0:
            used.add(best)
            q = min(.99,q+.055)
        elif q < .69:
            continue
        out.append((code,x,y,r,q,cnt))
    return out, history


def _packet(seq, found, flags, w, h, work_w, work_h):
    # 8-value preview plus full 32-value packet. Units are fractions of the input image.
    data = [0.0] * 32
    data[0], data[1], data[2] = _SIGNATURE, seq, len(found)
    data[8], data[9] = w,h
    data[13], data[14], data[15] = min(4,len(found)), flags, DISPLAY
    data[31] = -seq
    for i,(k,x,y,r,q,cnt) in enumerate(found):
        data[9+k] += 1
        if i < 4:
            j = 3 if i == 0 else 16+5*(i-1)
            data[j:j+5] = [k, (x+.5)/work_w, (y+.5)/work_h, 2*r/work_w, q]
    return data


def runPipeline(image, llrobot):
    global _seq, _previous, _dims
    _seq = _seq % 1000000 + 1
    if not isinstance(image, np.ndarray) or image.ndim < 2:
        _previous, _dims = [], None
        return _NONE, np.zeros((60,80,3),np.uint8), _packet(_seq, [], 2, 80, 60, 80, 60)
    h,w = image.shape[:2]
    if w < 80 or h < 60 or w > 4096 or h > 4096 or len(image.shape)!=3 or image.shape[2]!=3 or image.dtype!=np.uint8:
        _previous = []
        return _NONE, image, _packet(_seq, [], 2, w, h, w, h)
    if _dims != (w,h):
        _previous = []
        _dims = (w,h)
    if DRAW and (not image.flags.c_contiguous or not image.flags.writeable):
        image = image.copy()
    frame = image
    if w > WORK_WIDTH:
        frame = cv2.resize(image, (WORK_WIDTH, max(1,round(h*WORK_WIDTH/w))), interpolation=cv2.INTER_AREA)
    fh,fw = frame.shape[:2]
    found, flags = _detect(frame,MORPH)
    if TRACK and not (flags & 3):
        found,_previous = _tracked(found,_previous)
    else:
        _previous = []
    data = _packet(_seq,found,flags,w,h,fw,fh)
    largest = _NONE
    if found and not flags:
        largest = found[0][5]
        if fw != w or fh != h:
            largest = np.rint((largest+.5)*np.array([w/fw,h/fh])-.5).astype(np.int32)
    if DRAW:
        for code,x,y,r,q,_ in found[:4]:
            if DISPLAY != 0 and DISPLAY != code:
                continue
            px,py = round((x+.5)*w/fw-.5), round((y+.5)*h/fh-.5)
            radius = round(r*w/fw)
            cv2.circle(image,(px,py),radius,_COLORS[code],2)
            cv2.putText(image,_NAME[code]+' '+str(int(q*100)),(max(0,px-radius),max(12,py-radius-3)),
                        cv2.FONT_HERSHEY_SIMPLEX,.39,_COLORS[code],1)
        text = 'BB26.3  P%d R%d B%d  #%d' % (data[10],data[11],data[12],_seq)
        if flags & 3:
            text += ' LIMIT'
        elif flags & 4:
            text += ' BLUE?'
        cv2.putText(image,text,(4,h-7),cv2.FONT_HERSHEY_SIMPLEX,.42,(6,8,8),3)
        cv2.putText(image,text,(4,h-7),cv2.FONT_HERSHEY_SIMPLEX,.42,(255,255,255),1)
    return largest, image, data
