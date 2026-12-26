"""Synthetic desktop replay. No network and no hardware. See docs/VISION.md."""
import argparse
import csv
import hashlib
import io
import math
import os
import platform
import re
from pathlib import Path
import struct
import subprocess
import sys
import tempfile
import zipfile

import cv2
import numpy as np

ROOT = Path(__file__).resolve().parents[2]
LEGACY = ROOT / "teamcode (2)"
SRC = ROOT / "android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode"
DESKTOPS = {
    "61ba0288eeebb8585e35aba3be2e31ab5e4959e1d90e3a58649236dee76d6245": "4.10.0",
    "17823d249cb8ba18bc3cdb878db84936694d1cfaeac0f95517e320c8a8c458d9": "4.9.0",
}
ANDROID_SHA = "882b34cf4de9fc5a56615d0ee87d462d7575c4662be13da7d8b113778c15811d"
STEPS = 5


def compile_java(jar, out, android):
    sha = hashlib.sha256()
    with jar.open("rb") as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b""):
            sha.update(chunk)
    version = DESKTOPS.get(sha.hexdigest())
    if version is None:
        raise ValueError("Expected an OpenCV JAR with the SHA-256 documented in docs/VISION.md")
    classpath = [str(jar)]
    options = []
    if version == "4.10.0":
        if platform.system() != "Darwin" or platform.machine() not in ("arm64", "x86_64"):
            raise ValueError("OpenCV 4.10.0 replay configured for macOS only. Use documented 4.9.0 elsewhere")
        arch = "darwin-aarch64" if platform.machine() == "arm64" else "darwin"
        native = out / "libopencv_java4100.dylib"
        with zipfile.ZipFile(jar) as z:
            native.write_bytes(z.read(arch + "/" + native.name))
        options.append(f"-Dvision.native={native.resolve()}")
    if android:
        if version != "4.10.0" or hashlib.sha256(android.read_bytes()).hexdigest() != ANDROID_SHA:
            raise ValueError("Expected FTC OpenCV Java classes and desktop JNI 4.10.0")
        classpath.insert(0, str(android))
    print(f"Expected Java OpenCV {version}, FTC classes={bool(android)}", flush=True)
    files = sorted((SRC / "vision").glob("*.java"))
    files.append(SRC / "camera/PollenDetector.java")
    files.extend(LEGACY / "vision" / (name + ".java") for name in
                 ["BallColor", "BallDetectionConfig", "BallDetection", "BallDetector", "OutlineBallFinder"])
    files.extend([LEGACY / "BlackBallTracker.java", LEGACY / "BlackBallConfig.java"])
    files.extend(sorted(Path(__file__).resolve().parent.glob("*.java")))
    subprocess.run(["javac", "--release", "8", "-encoding", "UTF-8", "-Xlint:-options",
                    "-sourcepath", SRC.parents[3], "-d", out, "-cp", os.pathsep.join(classpath), *files], check=True)
    return ["java", *options, f"-Djava.io.tmpdir={out}", "-cp", os.pathsep.join([str(out), *classpath])]


def test_black(java, folder):
    sys.path.insert(0, str(LEGACY / "limelight"))
    import black_balls
    packets = folder / "packets.csv"
    floor = (165, 77, 21)  # BGR
    groups = [(floor, (27, 27, 26), "black", 1)]
    groups.extend(((145, 145, 145), color, label, 0) for color, label in [
        ((0, 240, 240), "yellow"), ((0, 0, 230), "red"), ((215, 75, 25), "blue")])
    with packets.open("w", newline="") as output:
        writer = csv.writer(output)
        for bg, color, label, expected in groups:
            hits = 0
            for x in [100, 160, 220]:
                for y in [90, 130, 175]:
                    for radius in [10, 16, 24]:
                        scene = np.full((240, 320, 3), bg, np.uint8)
                        cv2.circle(scene, (x, y), radius, color, -1)
                        _, _, values = black_balls.runPipeline(scene, [])
                        writer.writerow([expected, *values])
                        hits += int(values[4] > 0) + int(values[7] > 0)
            print(f"SYNTHETIC 7301 {label} positives={hits}/27", flush=True)
            if hits != 27 * expected:
                raise AssertionError(label)
        pair = np.full((240, 320, 3), floor, np.uint8)
        for x in (100, 210):
            cv2.circle(pair, (x, 140), 20, (27, 27, 26), -1)
        _, _, values = black_balls.runPipeline(pair, [])
        writer.writerow([2, *values])
    subprocess.run([*java, "org.firstinspires.ftc.teamcode.BlackBlue7301", packets], check=True)


def image(row, step):
    """Generate in OpenCV's BGR. Convert to the RGB(A) consumed by VisionProcessor once."""
    label = row["scene"]
    w = int(row["width"])
    h = w * 3 // 4
    f = .78125 * w
    forward = float(row["forward_cm"])
    left = float(row["left_cm"]) + .2 * (step - STEPS + 1)
    x = round(w * .5 - left * f / forward)
    y = round(h * .5 + (20 - 3.55) * f / forward)
    r = round(f * 3.55 / forward)
    bg = (175, 80, 28) if label == "blue_floor" else (138, 138, 138)
    frame = np.full((h, w, 3), bg, np.uint8)
    yellow = (12, 222, 239)
    color = {
        "green": (10, 200, 40), "red": (15, 12, 236), "blue": (218, 78, 18),
        "white": (235, 235, 235), "warm": (25, 179, 242), "blue_cast": (74, 228, 217),
        "dim": (7, 77, 86), "underexposed": (0, 30, 40), "overexposed": (222, 255, 255)
    }.get(label, yellow)
    if label == "yellow_flower_pipe":
        cv2.line(frame, (x - 7*r, y - 4*r), (x + 7*r, y), color, 2*r)
    elif label == "yellow_robot_panel":
        cv2.ellipse(frame, (x, y), (4*r, r), 35, 0, 360, color, -1)
    elif label == "yellow_rectangle":
        cv2.rectangle(frame, (x-r, y-r), (x+r, y+r), color, -1)
    elif label != "empty":
        if label == "yellow_sticker_high":
            y = h // 8
        if label == "yellow_sticker_small":
            r //= 2
        if label == "tiny":
            r = 2
        if label == "crop":
            x = int(.8 * r)
        if label in ("red", "blue"):
            r = round(f * 4.55 / forward)
        cv2.circle(frame, (x, y), r, color, -1)
        if label == "glare":
            cv2.circle(frame, (x-r//3, y-r//3), r//3, (250, 250, 249), -1)
        if label == "shadow":
            frame[y:] = frame[y:] // 3
        if label == "blur":
            frame = cv2.GaussianBlur(frame, (7, 7), 1.5)
        if label == "overlap":
            cv2.circle(frame, (x+r, y), r, color, -1)
        if label == "pair_at_entry":
            cv2.circle(frame, (x+3*r, y), r, color, -1)
        if label in ("red_mix", "blue_mix"):
            other = (16, 21, 221) if label == "red_mix" else (218, 78, 18)
            cv2.circle(frame, (x+3*r, y), round(f * 4.55 / forward), other, -1)
    return frame


def frames(folder, export):
    with (ROOT / "data/vision/scenes.csv").open() as f:
        rows = list(csv.DictReader(f))
    names = {r["scene"] for r in rows}
    if len(names) != len(rows) or not all(re.fullmatch("[a-z_]+", key) for key in names):
        raise ValueError("invalid or duplicate scene name")
    sticker = next(row for row in rows if row["scene"] == "yellow_sticker_exact")
    for step in range(STEPS):
        if not np.array_equal(image(sticker, step), image(dict(sticker, scene="mid_center"), step)):
            raise AssertionError("ambiguous scene must be pixel-identical to a possible ball")
    out = folder / "frames.bin"
    with out.open("wb") as f:
        f.write(struct.pack(">i", len(rows)))
        for row in rows:
            channels = int(row["channels"])
            f.write(struct.pack(">iii", int(row["width"]), channels, STEPS))
            for step in range(STEPS):
                bgr = image(row, step)
                if export:
                    path = export / f"{row['scene']}-{step}.png"
                    if not cv2.imwrite(str(path), bgr):
                        raise ValueError(f"Failed to write {path}")
                conversion = cv2.COLOR_BGR2RGBA if channels == 4 else cv2.COLOR_BGR2RGB
                f.write(cv2.cvtColor(bgr, conversion).tobytes())
    return rows, out


def fraction(a, b):
    return f"{a}/{b}" if b else "нет данных"


def report(labels, results, export):
    if len(results) != STEPS * len(labels):
        raise AssertionError("incomplete output")
    paired = []
    switches = opportunities = 0
    for i, row in enumerate(labels):
        group = results[i * STEPS:(i + 1) * STEPS]
        for j, entry in enumerate(group):
            if (int(entry["scene"]), int(entry["step"])) != (i, j):
                raise AssertionError("replay order")
        paired.append((row, group[-1]))
        if row["pollen_target"] == "1":
            for a, b in zip(group, group[1:]):
                if a["current"] == b["current"] == "1":
                    opportunities += 1
                    switches += a["id"] != b["id"]
    if export:
        with (export / "timings.csv").open("w", newline="") as stats:
            writer = csv.writer(stats)
            writer.writerow(["scene", "frames", "color_p95_ms", "legacy_p95_ms", "current_p95_ms"])
            for idx, row in enumerate(labels):
                group = results[idx * STEPS:(idx + 1) * STEPS]
                times = [np.percentile([float(r[f"{key}_us"]) for r in group], 95) / 1000
                         for key in ("color", "legacy", "current")]
                writer.writerow([row["scene"], len(group), *(f"{t:.4f}" for t in times)])
    targets = sum(int(label["pollen_target"]) for label in labels)
    print(f"SYNTHETIC POLLEN {len(labels)} sequences, {len(results)} frames, final frame per sequence")
    for key in ("color", "legacy", "current"):
        positive = [row["scene"] for row, r in paired
                    if row["pollen_target"] == "0" and r[key] == "1"]
        missed = [row["scene"] for row, r in paired
                  if row["pollen_target"] == "1" and r[key] == "0"]
        latency = np.percentile([float(r[f"{key}_us"]) for r in results], 95) / 1000
        print(f"{key} FP/negative={fraction(len(positive),len(paired)-targets)} "
              f"missed/positive={fraction(len(missed),targets)} p95_ms={latency:.3f}")
        print(f"  false positives {positive}, missed {missed}")
        # The deliberately indistinguishable sticker is a measured limitation, never a safety pass.
        if key == "current":
            if (set(positive) - {"yellow_sticker_exact"} or
                    set(missed) - {"underexposed", "overexposed"}):
                raise AssertionError("unexpected false selection or missed POLLEN")
    for width in ("320", "640"):
        values = [float(r["current_us"]) for r in results if labels[int(r["scene"])]["width"] == width]
        if values:
            print(f"current width={width} n={len(values)} p95_ms={np.percentile(values, 95)/1000:.3f}")
    angular, ranges = [], []
    for row, r in paired:
        if row["pollen_target"] == r["current"] == "1":
            left, forward = float(row["left_cm"]), float(row["forward_cm"])
            angular.append(abs(float(r["angle"]) - math.degrees(math.atan2(left, forward))))
            ranges.append(abs(float(r["range"]) - math.hypot(left, forward)))
    print(f"current track switches={fraction(switches,opportunities)} TP n={len(angular)} "
          f"MAE_deg={np.mean(angular):.3f} MAE_cm={np.mean(ranges):.3f}")
    if not (switches == 0 and opportunities >= 30 and len(angular) >= 15
            and np.mean(angular) <= .10 and np.mean(ranges) <= 1):
        raise AssertionError("synthetic tracking or projection regression")
    print("Real camera, Control Hub and measured field data: NOT MEASURED")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--opencv-jar", type=Path, required=True)
    parser.add_argument("--android-opencv", type=Path, help="Optional 4.10.0 classes.jar from FTC OpenCV")
    parser.add_argument("--export", type=Path, help="New folder for synthetic PNGs and results.csv")
    args = parser.parse_args()
    if args.export:
        args.export.mkdir(parents=True, exist_ok=False)
    cv2.setNumThreads(1)
    subprocess.run([sys.executable, "-B", Path(__file__).with_name("calibrate.py"), "--self-test"], check=True)
    print(f"OpenCV Python {cv2.__version__} NumPy {np.__version__}", flush=True)
    with tempfile.TemporaryDirectory(prefix="Temirobot vision ") as tmp:
        folder = Path(tmp)
        java = compile_java(args.opencv_jar.resolve(), folder, args.android_opencv)
        test_black(java, folder)
        labels, batch = frames(folder, args.export)
        run = subprocess.run([*java, "org.firstinspires.ftc.teamcode.vision.FrameBenchmark", batch],
                             capture_output=True, text=True)
        if run.stderr:
            print(run.stderr, file=sys.stderr)
        run.check_returncode()
        if args.export:
            (args.export / "results.csv").write_text(run.stdout)
        report(labels, list(csv.DictReader(io.StringIO(run.stdout))), args.export)


if __name__ == "__main__":
    main()
