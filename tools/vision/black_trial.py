"""Build an optional BB9.6D-LAB SnapScript from the verified BB9.5 file without altering it."""
from hashlib import sha256
from pathlib import Path

ROOT=Path(__file__).resolve().parents[2]
ORIGINAL=ROOT/"limelight/black_balls_9.py"
ORIGINAL_SHA="494c364f73e8ee8c43506da004903faf10568c00365c8a565c2fbc95cd087336"

FILTER="""        if tiny:
            # Reject a nearly flat surface with a weak stripe in the blue channel.
            low, high, _, _ = cv2.minMaxLoc(_b[rect], mask=core)
            if high-low < .24*fb:
                continue
"""

SHAPE="""        if small:
            # Ratios do not depend on the overall brightness scale. A dark shell
            # should include shadows, not just an isolated bright stripe.
            low, high, _, _ = cv2.minMaxLoc(_b[rect], mask=core)
            spread = sd[0, 0]
            if b-low < .85*spread or high-low < 3.0*spread:
                continue
"""

LIGHT="""        if small:
            # A dark shell can have either distinct shaded perforations or
            # a diffuse upper highlight from overhead light. Standardize the
            # vertical first moment by radius and brightness variation.
            low, high, _, _ = cv2.minMaxLoc(_b[rect], mask=core)
            spread = sd[0, 0]
            if b-low < .85*spread or high-low < 3.0*spread:
                if min(y-t, bottom-1-y) < int(.82*int(r+.5)):
                    continue
                m = cv2.moments(cv2.bitwise_and(_b[rect], core))
                if ((y-t)*m['m00']-m['m01'])*b < .13*r*spread*m['m00']:
                    continue
"""

ASYMMETRY="""        if small:
            # Reject symmetrical markings on flat parts if the red channel
            # also has very little texture. Use brightness-normalized moments
            # so the gradient can point sideways under oblique lighting.
            low, high, _, _ = cv2.minMaxLoc(_b[rect], mask=core)
            spread = sd[0, 0]
            distinct = b-low >= .85*spread and high-low >= 3.*spread
            if not distinct or sd[2,0] < .26*spread:
                if min(y-t, bottom-1-y, x-l, right-1-x) < int(.82*int(r+.5)):
                    continue
                m = cv2.moments(cv2.bitwise_and(_b[rect], core))
                norm = r*spread*m['m00']
                dy = ((y-t)*m['m00']-m['m01'])*b
                if dy < .13*norm:
                    dx = ((x-l)*m['m00']-m['m10'])*b
                    if not distinct or dx*dx+dy*dy < (.11*norm)**2:
                        continue
"""

MOTION="""_older = []


def _coherent(x, y, r):
    # Require a new observation in three consecutive images, with
    # similar radii and approximately constant image-plane velocity.
    if r >= SMALL_RADIUS or not _older:
        return False
    limit = min(11, max(7, 2.20*r))**2
    tolerance = max(2.25, .60*r)**2
    for _, px, py, pr in _previous:
        dx, dy = x-px, y-py
        if not .68*r <= pr <= 1.48*r or dx*dx+dy*dy > limit:
            continue
        for _, ox, oy, orad in _older:
            if .68*r <= orad <= 1.48*r and (dx-px+ox)**2+(dy-py+oy)**2 <= tolerance:
                return True
    return False


"""

def make(mode="lab"):
    base=ORIGINAL.read_bytes().replace(b"\r\n",b"\n")
    if sha256(base).hexdigest()!=ORIGINAL_SHA:
        raise ValueError("Baseline changed. Review and re-run paired tests before constructing a lab script.")
    text=base.decode()
    if mode=="base":
        return text
    filters={"lab":FILTER,"contrast":FILTER,"shape":SHAPE,"trial":SHAPE,
             "light":LIGHT,"indoor":LIGHT,"asymmetry":ASYMMETRY,"mixed":ASYMMETRY}
    labels={"lab":"BB9.6-LAB","trial":"BB9.6B-LAB","indoor":"BB9.6C-LAB","mixed":"BB9.6D-LAB"}
    if mode not in filters and mode not in ("motion","wide"):
        raise ValueError(mode)
    if mode in filters:
        anchor="        if not tiny and not _hole_pair("
        text=text.replace(anchor,filters[mode]+anchor)
    if mode=="motion" or mode in labels:
        text=text.replace("def _confirm(hits):",MOTION+"def _confirm(hits):")
        text=text.replace("                for _, px, py, pr in _previous):",
                          "                for _, px, py, pr in _previous) or _coherent(x, y, r):")
        text=text.replace("    _previous[:] = hits","    _older[:] = _previous\n    _previous[:] = hits")
        # All reset paths are shared with the baseline. No predicted point is ever published.
        text="\n".join(line+"\n"+line.replace("_previous.clear()","_older.clear()")
                        if "_previous.clear()" in line else line for line in text.split("\n"))
    if mode=="wide":
        text=text.replace("max(3, .8*r)**2","max(7, 2.20*r)**2")
    if mode in labels:
        if text.count("_older.clear()")!=3 or "_coherent(x, y, r):\n            confirmed" not in text or filters[mode] not in text:
            raise ValueError("Unexpected baseline")
        text=text.replace("BB9.5",labels[mode])
        text=text.replace("# Paste this entire file into the Limelight. No file, clock or network access.",
                          "# Unverified lab candidate. Spare Python slot only. No file, clock or network access.")
    return text


def camera_source():
    # Same scoring paths as the desktop experiment. The only functional
    # difference is the first output number. BallCheck rejects this stream.
    desktop=make("mixed")
    before='packet = [7401, _seq]'
    if desktop.count(before)!=1:
        raise ValueError("Unexpected output layout")
    return desktop.replace(before,'packet = [7496, _seq]')


def export(path):
    if path.suffix.lower()!=".py":
        raise ValueError("Choose a new .py file")
    source=camera_source()
    compile(source,"BB9.6D-LAB","exec")
    with path.open("x",encoding="utf-8",newline="\n") as out:
        out.write(source)
    print("BB9.6D-LAB 7496 synthetic evaluation only",path,sha256(path.read_bytes()).hexdigest())


if __name__=="__main__":
    import argparse
    import sys
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("output",type=Path,help="new SnapScript .py file, never overwrites or uploads")
    try:
        export(p.parse_args().output)
    except (OSError,ValueError) as error:
        sys.exit(str(error))
