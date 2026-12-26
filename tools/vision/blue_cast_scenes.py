"""Synthetic blue-lit, perforated balls on a pale carpet. No camera data."""

import cv2
import numpy as np


def scenes(width=640, height=480):
    """Yield (name, BGR image, [(cx, cy, radius), ...]) in original pixels."""
    rng = np.random.default_rng(9107)
    yy, xx = np.ogrid[:height, :width]
    texture = rng.normal(0, 7, (height, width))
    texture += cv2.GaussianBlur(texture, (7, 7), 1.6) * 3
    light = .92 + .10 * xx / width + .06 * yy / height
    carpet = light[..., None] * [225, 155, 116] + texture[..., None]

    def point(x, y):
        return round(x * width), round(y * height)

    def sample(name, *balls, gain=1., shell=(125, 69, 56), clutter=None):
        frame = np.clip(carpet, 0, 255).astype(np.uint8)
        if clutter == "shadows":
            for x, y, angle in ((.26, .52, 22), (.73, .70, -12)):
                cv2.ellipse(frame, point(x, y), point(.16, .042), angle, 0, 360,
                            (121, 77, 47), -1, cv2.LINE_AA)
        if clutter == "blocks":
            cv2.rectangle(frame, point(.12, .40), point(.24, .56), (81, 48, 36), -1)
            cv2.rectangle(frame, point(.58, .58), point(.88, .68), (110, 61, 51), -1)
        targets = [(*point(x, y), round(size * width)) for x, y, size in balls]
        for x, y, r in targets:
            cv2.ellipse(frame, (x, y + 4*r//5), (r, r//3), 0, 0, 360,
                        (171, 102, 74), -1, cv2.LINE_AA)
            cv2.circle(frame, (x, y), r, shell, -1, cv2.LINE_AA)
            cv2.ellipse(frame, (x + r//6, y - r//2), (r//2, r//4), 18, 0, 360,
                        (172, 124, 104), -1, cv2.LINE_AA)
            for dx, dy in ((-.56, -.24), (.07, -.58), (.52, .05), (-.16, .28), (.22, .64)):
                center = (x + round(dx*r), y + round(dy*r))
                cv2.circle(frame, center, max(1, r//6), (75, 45, 34), -1, cv2.LINE_AA)
                cv2.circle(frame, center, max(1, r//9), (193, 137, 105), -1, cv2.LINE_AA)
            cv2.circle(frame, (x + r//3, y - r//2), max(1, r//9),
                       (244, 231, 211), -1, cv2.LINE_AA)
        noise = rng.integers(-4, 5, frame.shape, dtype=np.int16)
        return name, np.clip(frame * gain + noise, 0, 255).astype(np.uint8), targets

    yield sample("pale_empty")
    yield sample("pale_shadows", clutter="shadows")
    yield sample("pale_blocks", clutter="blocks")
    yield sample("pale_center", (.48, .55, .05))
    yield sample("pale_left", (.19, .69, .046), shell=(110, 63, 50))
    yield sample("pale_right_gloss", (.74, .54, .055), shell=(142, 81, 65))
    yield sample("pale_dim", (.38, .63, .051), gain=.78)
    yield sample("pale_bright", (.56, .54, .048), gain=1.10)
    yield sample("pale_reflection", (.52, .57, .051), shell=(165, 126, 107))
    yield sample("pale_blue_glint", (.32, .57, .050), shell=(162, 98, 78))
    yield sample("pale_pair", (.33, .41, .042), (.70, .69, .062))
