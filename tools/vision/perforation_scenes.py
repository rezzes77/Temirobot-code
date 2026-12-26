"""Deterministic synthetic ball tests with visually similar objects on blue carpet."""

import cv2
import numpy as np


def scenes(width=640, height=480):
    """Yield name, BGR image and only the perforated balls as (x, y, r) in pixels."""
    rng = np.random.default_rng(4429)
    texture = rng.normal(0, 6, (height, width)).astype(np.float32)
    texture += 2 * cv2.GaussianBlur(texture, (7, 7), 1.6)
    light = np.linspace(1.08, .91, height, dtype=np.float32)[:, None]
    floor = ((light + texture / 158)[..., None] *
             np.float32([158, 55, 4])).clip(0, 255).astype(np.uint8)

    def sample(name, *objects):
        frame, targets = floor.copy(), []
        for kind, u, v, size in objects:
            x, y, r = round(u*width), round(v*height), round(size*width)

            def pt(dx, dy):
                return x+round(dx*r), y+round(dy*r)

            if kind == "sock":
                pts = np.int32([pt(-.36, -1.3), pt(.27, -1.28), pt(.31, .36),
                                pt(1.04, .54), pt(1.19, .97), pt(-.21, .91),
                                pt(-.48, .62)])
                cv2.fillPoly(frame, [pts], (21, 10, 3), cv2.LINE_AA)
                cv2.circle(frame, pt(.94, .77), round(.28*r), (28, 14, 4), -1)
                cv2.line(frame, pt(-.31, -1.04), pt(.23, -1.02), (58, 29, 5), max(1, r//10))
                continue
            if kind == "block":
                cv2.line(frame, pt(-.85, 0), pt(.85, 0), (29, 14, 4), round(1.3*r), cv2.LINE_AA)
                continue
            if kind in ("disk", "ring"):
                cv2.circle(frame, (x, y), r, (24, 12, 4), -1, cv2.LINE_AA)
                if kind == "ring":
                    cv2.circle(frame, (x, y), round(.34*r), (148, 50, 4), -1, cv2.LINE_AA)
                continue

            roi = frame[y-r:y+r+1, x-r:x+r+1]
            j, i = np.ogrid[-r:r+1, -r:r+1]
            inside = i*i + j*j <= r*r
            if kind == "rolled":
                # Uneven folds and small flecks of lighter fabric.
                flecks = rng.normal(0, 9, inside.shape)
                folds = 34 + 14*np.sin((i+1.2*j)*9/r) + flecks
                cloth = folds[..., None]*[1, .53, .16]
                roi[inside] = cloth[inside].clip(0, 255).astype(np.uint8)
                cv2.ellipse(frame, (x, y), (r*2//3, r//3), 30, 15, 310,
                            (15, 8, 3), max(1, r//7), cv2.LINE_AA)
                continue
            shade = np.clip(.5-.48*j/r-.13*i/r, 0, 1)
            shell = [18, 9, 2] + shade[..., None]*[52, 31, 2]
            roi[inside] = shell[inside].astype(np.uint8)
            if kind == "solid":
                cv2.ellipse(frame, pt(-.23, -.39), (round(.24*r), round(.13*r)),
                            -25, 0, 360, (163, 115, 75), -1, cv2.LINE_AA)
                continue
            targets.append((x, y, r))
            holes = [(-.53, -.24, .17), (.09, -.57, .15), (.42, .19, .20),
                     (-.28, .34, .18), (.01, .71, .14)]
            for index, (a, b, rad) in enumerate(holes[:int(kind)]):
                radius = max(2, round(rad*r))
                cv2.circle(frame, pt(a, b), radius, (5, 3, 1), -1, cv2.LINE_AA)
                if index != 1:
                    cv2.circle(frame, pt(a+.02, b+.03), max(1, round(.72*radius)),
                               (137, 46, 3), -1, cv2.LINE_AA)
        noise = rng.integers(-4, 5, frame.shape, dtype=np.int16)
        return name, (frame+noise).clip(0, 255).astype(np.uint8), targets

    yield sample("sock_only", ("sock", .46, .55, .081))
    yield sample("dark_disks", ("disk", .25, .52, .053), ("disk", .72, .65, .085))
    yield sample("single_hole_ring", ("ring", .42, .56, .073))
    yield sample("glossy_solid", ("solid", .55, .61, .077))
    yield sample("folded_cloth", ("rolled", .25, .57, .071), ("block", .71, .58, .08))
    yield sample("sock_and_ball", ("sock", .25, .53, .077), ("4", .66, .55, .065))
    yield sample("ball_between_disks", ("disk", .20, .55, .052), ("3", .49, .56, .052),
                 ("ring", .78, .59, .052))
    yield sample("matched_spheres", ("5", .30, .55, .081), ("solid", .69, .55, .081))
    yield sample("mixed_pair", ("4", .18, .43, .043), ("rolled", .44, .62, .065),
                 ("5", .77, .66, .078), ("block", .69, .32, .048))
