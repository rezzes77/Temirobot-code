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
          "tools/verify.sh","tests/core/Rig.java","data/KZAKQ1_2026_47_matches.csv",
          "docs/BIOBUZZ_PRACTICE.md","docs/T4_DRIVER_RU.pdf","tests/core/IntegratedMatch.java","tests/core/ManualTest.java",
          "tools/match_view.py","limelight/black_balls_9.py","limelight/Check-FPS.command",
          "limelight/Copy-Script.command","docs/LIMELIGHT_9.md")
TEXT=(".md",".py",".java",".csv",".xml",".gradle",".sh",".properties",".txt")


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
        for path in ("tools/verify.sh","android/gradlew","limelight/Copy-Script.command","limelight/Check-FPS.command"):
            ensure((z.getinfo(path).external_attr>>16)&0o111,"not executable "+path)
        print("ZIP PASS CRC paths permissions exclusions Git",revision,"files",sum(not e.is_dir() for e in z.infolist()))
        return revision


def pack():
    ensure(Path(git("rev-parse","--show-toplevel").decode().strip()).resolve()==ROOT,
           "Run pack from a versioned Temirobot checkout, not the extracted source.")
    ensure(not git("status","--porcelain","--untracked-files=all"),"Inspect git status and commit changes first.")
    revision=git("rev-parse","--verify","HEAD").decode().strip()
    folder=ROOT.parent/"delivery"
    folder.mkdir(exist_ok=True)
    target=folder/f"Temirobot-source-{revision[:12]}.zip"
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
