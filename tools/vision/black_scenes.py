"""Deterministic, synthetic BGR fixtures. No detector imports or measured samples."""

import cv2
import numpy as np


def scenes(width=640, height=480):
    """Yield (name, BGR image, [(cx, cy, radius), ...]) in original pixels."""
    rng = np.random.default_rng(7301)
    yy, xx = np.ogrid[:height, :width]
    light = 0.82 + 0.23 * yy / height + 0.09 * xx / width
    carpet = (light[:, :, None] * [178, 80, 29]).astype(np.uint8)

    def point(x, y):
        return round(x * width), round(y * height)

    def sample(name, *balls, gain=1., noise=3, blur=0., holes=False, clutter=None):
        image = (carpet * gain).astype(np.uint8)
        if clutter == "shade":
            cv2.circle(image, point(.68, .52), round(.083 * width), (65, 30, 11), -1)
            cv2.ellipse(image, point(.30, .61), point(.18, .035), 24, 0, 360, (39, 19, 8), -1)
        if clutter == "blocks":
            side = round(.13 * width)
            x, y = point(.13, .39)
            cv2.rectangle(image, (x, y), (x + side, y + side), (24, 24, 23), -1)
            cv2.rectangle(image, point(.39, .65), point(.89, .76), (14, 13, 13), -1)
        if clutter == "line":
            cv2.line(image, point(.03, .94), point(.78, .30), (215, 215, 216), max(2, width // 80))
        targets = [(*point(x, y), round(r * width)) for x, y, r in balls]
        # Separate passes keep the shadow of one ball off its neighbour.
        for x, y, r in targets:
            cv2.ellipse(image, (x + r // 3, y + 3 * r // 4), (r, r // 3), 0, 0, 360,
                        (75, 34, 13), -1)
        for x, y, r in targets:
            cv2.circle(image, (x, y), r, (38, 21, 20), -1, cv2.LINE_AA)
            cv2.ellipse(image, (x - r // 6, y - r // 3), (2 * r // 3, r // 3),
                        -12, 0, 360, (67, 48, 43), -1, cv2.LINE_AA)
            cv2.circle(image, (x - r // 4, y - r // 2), max(1, r // 7),
                       (223, 216, 209), -1, cv2.LINE_AA)
            if holes:
                for dx, dy in ((-.46, 0), (.38, -.26), (.14, .42)):
                    cv2.circle(image, (x + round(dx * r), y + round(dy * r)), r // 7,
                               (146, 65, 24), -1)
        if blur:
            image = cv2.blur(image, (round(width * blur / 2) * 2 + 1, 1))
        pixels = image.astype(np.int16) + rng.integers(-noise, noise + 1, image.shape, dtype=np.int16)
        return name, np.clip(pixels, 0, 255).astype(np.uint8), targets

    yield sample("empty")
    yield sample("shadows", clutter="shade")
    yield sample("black_objects", clutter="blocks")
    yield sample("blue_dark_noise", gain=.57, noise=10)
    yield sample("distant", (.35, .38, .027))
    yield sample("highlight", (.71, .63, .091))
    yield sample("holes", (.45, .59, .127), holes=True)
    yield sample("shaded_floor", (.19, .60, .066), gain=.69)
    yield sample("motion", (.59, .55, .057), blur=.021)
    yield sample("two_sizes", (.22, .47, .039), (.76, .69, .095))
    yield sample("touching", (.43, .62, .07), (.57, .62, .07))
    yield sample("line_and_noise", (.28, .44, .053), (.67, .70, .069), clutter="line", noise=16)
