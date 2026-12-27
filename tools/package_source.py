"""Archive only a clean Git revision. Verify permissions, object identity and exclusions."""
from pathlib import Path, PurePosixPath
import argparse
import hashlib
import os
import stat
import subprocess
import tempfile
import zipfile

ROOT=Path(__file__).resolve().parents[1]
BANNED={".git",".github",".gradle",".android","build","local.properties",".venv",".verify",
        "__pycache__","node_modules",".idea",".DS_Store"}
EXT=(".jks",".keystore",".pem",".p12",".apk",".aab",".class",".pyc",".log",".bundle")
REQUIRED=("android/gradlew","android/gradle/wrapper/gradle-wrapper.jar","android/LICENSE",
          "android/FtcRobotController/build.gradle","android/TeamCode/build.gradle","README.md",
          "WORKLOG.md","docs/FIRST_PRACTICE.md","docs/PRACTICE_CARD_RU.pdf",
          "tools/verify.sh","tools/inspect_apk.py","tools/test_inspect_apk.py",
          "tools/check_release.py","tools/test_release.py",
          "tools/kit/build_kit.py","tools/kit/seal.py","tools/kit/test_kit.py","tools/kit/make_guide.cjs",
          "tools/kit/guide.html","tools/kit/guide.js","tools/kit/checks.html","tools/kit/guide.css",
          "tools/kit/test_guide.cjs",
          "tests/core/Rig.java","data/KZAKQ1_2026_47_matches.csv",
          "docs/BIOBUZZ_PRACTICE.md","docs/T4_DRIVER_RU.pdf","tests/core/IntegratedMatch.java","tests/core/ManualTest.java",
          "tools/match_view.py","limelight/black_balls_9.py","limelight/Check-FPS.command",
          "limelight/Copy-Script.command","docs/LIMELIGHT_9.md",
          "tools/vision/black_demo.py","tools/vision/test_black.cjs","tests/sdk/RecordedBlackTest.java",
          "data/demo/bb95-1.jsonl","data/demo/bb95-2.jsonl","data/demo/bb95-3.jsonl",
          "sim/black.js","sim/black-panel.js","sim/black.css","docs/BLACK_PRACTICE.md",
          "tools/vision/black_trial.py","tools/vision/black_lesson.py","tools/vision/black_bench.py",
          "tools/vision/black_fresh.py","tools/vision/black_challenge.py","tools/vision/black_indoor.py",
          "tools/vision/black_mixed.py","sim/black-lesson.js","docs/BLACK_LAB.md",
          "data/vision/black_trial.json","data/vision/black_fresh.json",
          "data/vision/black_indoor.json","data/vision/black_mixed.json",
          "limelight/next-config.json","limelight/biobuzz.py","tools/vision/trace_report.cjs",
          "tools/vision/season_eval.py","tools/vision/carpet_eval.py","tools/vision/field_eval.py",
          "tools/vision/series_check.py","docs/FRAME_SERIES.md","sim/marks.js","sim/labels.js",
          "tools/vision/tag_bench.py","data/vision/season/labels.csv",
          "tools/vision/mount_report.cjs","tools/vision/mount_oracle.py","tools/vision/test_mount.cjs",
          "sim/mount.js","sim/fixture.js","sim/mount.css","docs/CAMERA_MOUNT.md",
          "data/demo/mount-tune.jsonl","data/demo/mount-test.jsonl","data/demo/mount.csv",
          "tests/vision/MountOracle.java","tests/sdk/MountExample.java",
          "tools/bench_wheels.cjs","tools/test_wheels.cjs","tests/navigation/WheelSurveyTest.java",
          "sim/counter.css","sim/counter.js","sim/wheels.js","docs/WHEELS.md",
          "data/demo/wheels-tune.csv","data/demo/wheels-test.csv","data/demo/wheels-tune-reference.csv",
          "data/demo/wheels-test-reference.csv",
          "tests/sdk/ProfileManifest.java","sim/profile.js","sim/config.js","sim/wiring.js","sim/wiring.css",
          "tools/sim/test_config.cjs","docs/WIRING.md",
          "tools/vision/lens_lab.py","tools/vision/lens_trial.py","tools/vision/charuco_sheet.py",
          "data/vision/lens-example.json","tests/vision/LensOracle.java","docs/CHARUCO_A4.pdf",
          "docs/LENS.md","sim/lens.js","sim/lens-panel.js","sim/lens.css",
          "docs/FLOOR.md","tests/sdk/FloorStream.java","tests/navigation/FloorObservationTest.java",
          "tools/vision/floor_trial.py","data/vision/floor_benchmark.json","sim/floor.js",
          "sim/Start.command","sim/Start.cmd","sim/index.html","sim/boot.js","sim/optics.js",
          "sim/practice.js","sim/survey.js","sim/demo.js","sim/navigation.js","sim/season.js",
          "sim/score.js","sim/score.css","sim/scoring.js","data/performance/endurance.txt","data/performance/loopcost.txt",
          "tests/sim/Desktop.java","tests/sim/Batch.java","tests/sim/CrewLab.java","tools/sim/build.py",
          "tests/sim/LiveLab.java","tests/sim/LiveLabTest.java","docs/LIVE.md","tools/sim/test_launch.py",
          "sim/drill.js","sim/live.js","sim/live-demo.js","sim/live.css","tools/sim/test_live.cjs",
          "tools/season/analyze.py","data/season/scores.csv.gz","data/nonadvancement/scores.csv.gz",
          "tools/season/scout.py","tools/season/test_scout.cjs","docs/SCOUT.md",
          "sim/scout.js","sim/scout-panel.js","sim/scout-data.js","sim/scout.css",
          "data/demo/color-trace.jsonl","data/demo/tag-trace.jsonl","data/simulation/games.csv.gz",
          "tools/endurance.py","tests/sdk/host/Endurance.java","tools/loopcost.py",
          "data/performance/guard_trials.txt",
          "docs/ARCHITECTURE.md","docs/DRIVERS.md","docs/T5_FIELD_RU.pdf","docs/MENTOR.md",
          "docs/LIMELIGHT_NEXT.md","docs/CAMERA_LOG.md","docs/VISION_BENCH.md",
          "docs/TELEMETRY.md","docs/SIMULATION.md","docs/VIRTUAL_MATCHES.md",
          "docs/SEASON.md","docs/RULES_COMPLIANCE.md","docs/UPDATES_QA.md","docs/NAVIGATION.md",
          "docs/ENGINEERING_RESEARCH.md","docs/AUDIT.md","docs/AUDIT_5fc9cc0.csv",
          "docs/PROGRAMMER.md","docs/TEST_REPORT.md","docs/LIMITATIONS.md")
EXECUTABLE=("tools/verify.sh","android/gradlew","limelight/Copy-Script.command","limelight/Check-FPS.command",
            "sim/Start.command")
TEXT=(".md",".py",".java",".csv",".xml",".gradle",".sh",".properties",".txt",".js",".cjs",".css",".html",
      ".command",".cmd",".json",".svg",".jsonl")


def ensure(condition, message):
    if not condition:
        raise ValueError(message)


def git(*args):
    return subprocess.check_output(["git",*args],cwd=ROOT)


def check(bundle):
    with zipfile.ZipFile(bundle) as z:
        revision=z.comment.decode("ascii")
        ensure(len(revision)==40 and all(c in "0123456789abcdef" for c in revision),"missing Git SHA")
        ensure(z.testzip() is None,"ZIP CRC")
        seen=set()
        for e in z.infolist():
            p=PurePosixPath(e.filename)
            ensure(not p.is_absolute() and ".." not in p.parts and "\\" not in e.filename,str(p))
            ensure(not stat.S_ISLNK(e.external_attr>>16),"symlink "+str(p))
            ensure(not BANNED.intersection(p.parts) and not p.name.endswith(EXT),"excluded "+str(p))
            lower=str(p).casefold()
            ensure(lower not in seen,"case collision "+str(p))
            seen.add(lower)
            if p.name.endswith(TEXT):
                data=z.read(e)
                ensure(b"/" + b"Users/" not in data and b"/private/" + b"var/folders/" not in data, "local path "+str(p))
                ensure(b"-----BEGIN " + b"PRIVATE KEY" not in data, "private key "+str(p))
        for path in REQUIRED:
            ensure(path in z.namelist(),"missing "+path)
        ensure(len([f for f in seen if f.startswith("data/vision/season/") and f.endswith(".png")])==48,
               "incomplete labelled examples")
        for path in EXECUTABLE:
            ensure((z.getinfo(path).external_attr>>16)&0o111,"not executable "+path)
        print("ZIP PASS CRC paths permissions exclusions Git",revision,"files",sum(not e.is_dir() for e in z.infolist()))
        return revision


def pack():
    ensure(Path(git("rev-parse","--show-toplevel").decode().strip()).resolve()==ROOT,
           "Run pack from a versioned Temirobot checkout, not the extracted source.")
    ensure(not git("status","--porcelain","--untracked-files=all"),"Inspect git status and commit changes first.")
    revision=git("rev-parse","--verify","HEAD").decode().strip()
    folder=ROOT.parent/"delivery"/"Temirobot-NEXT"
    folder.mkdir(parents=True,exist_ok=True)
    target=folder/f"Temirobot-NEXT-source-{revision[:12]}.zip"
    with tempfile.TemporaryDirectory(dir=folder) as temp:
        work=Path(temp)/"snapshot.zip"
        git("archive","--format=zip",f"--output={work}",revision)
        ensure(check(work)==revision,"different revision")
        with zipfile.ZipFile(work) as z:
            tree=set(git("ls-tree","-r","--name-only","-z",revision).decode().split("\0"))-{""}
            ensure({e.filename for e in z.infolist() if not e.is_dir()}==tree,"tree mismatch")
        if target.exists():
            ensure(work.read_bytes()==target.read_bytes(),"refuse to replace a different archive")
        else:
            os.link(work,target)
    print("SOURCE ZIP",target,hashlib.sha256(target.read_bytes()).hexdigest())


if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("--check",type=Path)
    args=parser.parse_args()
    if args.check:
        check(args.check)
    else:
        pack()
