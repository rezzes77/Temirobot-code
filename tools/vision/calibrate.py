"""Estimate a lens profile from separate checkerboard sessions. Never edits robot settings."""
import argparse
import hashlib
from pathlib import Path
import tempfile

import cv2
import numpy as np


def points(directory, pattern, cell_mm):
    nx, ny = pattern
    if not (3 <= nx <= 24 and 3 <= ny <= 24 and 0 < cell_mm <= 200):
        raise ValueError("Check inner-corner counts and measured cell size in mm")
    reference = np.zeros((nx * ny, 3), np.float32)
    reference[:, :2] = np.mgrid[:nx, :ny].T.reshape(-1, 2) * cell_mm
    groups = {}
    seen = set()
    size = None
    for split, minimum in (("tune", 12), ("test", 4)):
        found = []
        for path in sorted((directory / split).glob("*.png")):
            image = cv2.imread(str(path), cv2.IMREAD_GRAYSCALE)
            if image is None:
                raise ValueError("Unreadable PNG")
            dimensions = (image.shape[1], image.shape[0])
            if dimensions not in {(320, 240), (640, 480)} or (size and dimensions != size):
                raise ValueError("One supported resolution per profile")
            size = dimensions
            digest = hashlib.sha256(image.tobytes()).digest()
            if digest in seen:
                raise ValueError("Duplicate image in the two calibration sets")
            seen.add(digest)
            ok, corners = cv2.findChessboardCorners(image, pattern)
            if not ok:
                continue
            cv2.cornerSubPix(image, corners, (4, 4), (-1, -1),
                             (cv2.TERM_CRITERIA_EPS | cv2.TERM_CRITERIA_COUNT, 30, .01))
            found.append(corners)
        if len(found) < minimum:
            raise ValueError(f"{split}: found {len(found)} usable views, need at least {minimum}")
        groups[split] = found
    return reference, size, groups


def estimate(directory, pattern, cell_mm):
    reference, size, groups = points(directory, pattern, cell_mm)
    tune = groups["tune"]
    centers = np.array([c[:, 0, :].mean(axis=0) for c in tune])
    if np.any(np.ptp(centers, axis=0) < np.array(size) * .15):
        raise ValueError("Move the pattern across more of the frame")
    rms, lens, distortion, _, _ = cv2.calibrateCamera([reference] * len(tune), tune, size, None, None)
    if not (np.isfinite(lens).all() and np.isfinite(distortion).all() and np.isfinite(rms)):
        raise ValueError("Non-finite fit")
    errors = []
    for corners in groups["test"]:
        # Runtime consumes four intrinsics, so measure the residual WITHOUT distortion correction.
        ok, r, t = cv2.solvePnP(reference, corners, lens, None)
        if not ok:
            raise ValueError("Held-out pose solve failed")
        projection, _ = cv2.projectPoints(reference, r, t, lens, None)
        errors.extend(np.linalg.norm((corners - projection).reshape(-1, 2), axis=1))
    p95 = np.percentile(errors, 95)
    if not np.isfinite(p95):
        raise ValueError("Invalid residual")
    print(f"views tune={len(tune)} test={len(groups['test'])} resolution={size[0]}x{size[1]}"
          f" fit_RMS_px={rms:.3f} heldout_raw_p95_px={p95:.3f}")
    print(f"candidate px fx={lens[0,0]:.3f} fy={lens[1,1]:.3f} cx={lens[0,2]:.3f} cy={lens[1,2]:.3f}")
    print("distortion (not applied at runtime)", [round(float(x), 5) for x in distortion.ravel()])
    return lens, p95


def self_test():
    print("SYNTHETIC checkerboard only")
    rng = np.random.default_rng(2026)
    scale = 3
    k = np.array([[520., 0., 321.], [0., 518., 239.], [0., 0., 1.]])
    grid = np.array([[20 * x - 100, 20 * y - 70, 0.] for y in range(8) for x in range(11)])
    with tempfile.TemporaryDirectory(prefix="Temirobot calibration ") as tmp:
        folder = Path(tmp)
        for split, n in (("tune", 16), ("test", 6)):
            (folder / split).mkdir()
            for i in range(n):
                view = np.full((480 * scale, 640 * scale), 195, np.uint8)
                rotation = rng.uniform([-.45, -.4, -.3], [.45, .4, .3])
                position = rng.uniform([-100, -65, 420], [100, 65, 600])
                pixels, _ = cv2.projectPoints(grid, rotation, position, k, None)
                corners = np.rint(pixels * scale).reshape(8, 11, 2).astype(np.int32)
                for y in range(7):
                    for x in range(10):
                        quad = np.array([corners[y,x], corners[y,x+1], corners[y+1,x+1], corners[y+1,x]])
                        cv2.fillConvexPoly(view, quad, 242 if (x + y) % 2 else 12)
                small = cv2.resize(view, (640, 480), interpolation=cv2.INTER_AREA)
                if not cv2.imwrite(str(folder / split / f"{i:02d}.png"), small):
                    raise OSError("synthetic write")
        measured, p95 = estimate(folder, (9, 6), 20)
        if np.max(np.abs(measured - k)) > 5 or p95 > 1:
            raise AssertionError("synthetic reprojection")
        duplicate = folder / "test" / "duplicate.png"
        duplicate.write_bytes((folder / "tune" / "00.png").read_bytes())
        try:
            points(folder, (9, 6), 20)
        except ValueError as error:
            if "Duplicate image" not in str(error):
                raise
        else:
            raise AssertionError("overlap across sessions")
    print("Calibration PASS (synthetic recovery and duplicate rejection)")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--self-test", action="store_true")
    parser.add_argument("--corners", type=int, nargs=2, metavar=("NX", "NY"))
    parser.add_argument("--square-mm", type=float)
    parser.add_argument("folder", nargs="?", type=Path)
    opts = parser.parse_args()
    cv2.setNumThreads(1)
    if opts.self_test:
        self_test()
    elif not (opts.corners and opts.square_mm and opts.folder):
        parser.error("Specify folder, --corners NX NY and --square-mm S")
    else:
        estimate(opts.folder, tuple(opts.corners), opts.square_mm)
