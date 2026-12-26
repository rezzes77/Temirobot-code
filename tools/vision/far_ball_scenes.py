"""Distant perforated balls under blue lighting. Sizes describe pixels, not metres."""

import cv2
import numpy as np


def scenes(width=640, height=480):
    """Yield BGR images and (x, y, radius) labels, including two successive views."""
    # Render at a fixed resolution so the holes blur together at low resolution.
    w, h = 960, 720
    horizon = 372
    rng = np.random.default_rng(942)
    floor = np.empty((h, w, 3), np.float32)
    floor[:horizon] = (253, 180, 4)
    floor[horizon:] = np.linspace((253, 180, 4), (211, 93, 3), h-horizon)[:, None, :]
    floor += rng.normal(0, 12, (h, w, 1))
    floor = floor.clip(0, 255).astype(np.uint8)

    def sample(name, *balls, wall=True, clutter=False):
        frame, truth = floor.copy(), []
        if wall:
            frame[:horizon] = (250, 232, 190)
        if clutter:
            # Round black wall fitting, dark seam on the floor, blue shadow.
            cv2.circle(frame, (692, 292), 14, (69, 39, 18), -1)
            cv2.line(frame, (130, 505), (270, 512), (53, 29, 9), 7)
            cv2.ellipse(frame, (765, 530), (64, 17), 10, 0, 360, (155, 96, 4), -1)
        for x, y, r in balls:
            truth.append((round(x*width/w), round(y*height/h), round(r*width/w)))
            background = tuple(map(int, frame[y, x]))
            cv2.circle(frame, (x, y), r, (76, 39, 18), -1)
            cv2.ellipse(frame, (x, y-r//2), (3*r//4, r//3), 0, 0, 360,
                        (132, 99, 72), -1)
            for a, b in ((-.53, -.2), (.12, -.53), (.53, .06), (-.17, .40)):
                p = x+round(a*r), y+round(b*r)
                cv2.circle(frame, p, 3, (39, 20, 6), -1)
                cv2.circle(frame, p, 2, background, -1)
        noise = rng.integers(-8, 9, frame.shape, dtype=np.int16)
        frame = (frame+noise).clip(0, 255).astype(np.uint8)
        return name, cv2.resize(frame, (width, height), interpolation=cv2.INTER_AREA), truth

    yield sample("far_clutter", clutter=True)
    yield sample("far_horizon", (297, 365, 14), (532, 362, 13), clutter=True)
    yield sample("far_floor", (589, 435, 12), (306, 478, 16), wall=False)
    yield sample("far_move_1", (451, 364, 14))
    yield sample("far_move_2", (457, 365, 14))
