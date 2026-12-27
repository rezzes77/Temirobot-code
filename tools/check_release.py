"""Read-only consistency check of Temirobot source ZIP, build outputs and test records."""
import argparse
from collections import Counter
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from zipfile import ZipFile, BadZipFile

from check_project import ROOT, require
from package_source import BANNED, EXT, check
from deps import digest
from inspect_apk import APK, inspect

ANDROID=Path("android/TeamCode/build")
SIM=Path(".verify/Temirobot-Simulator.jar")
CHECKS="layout jvm python legacy sdk vision stress replay simulator projects tasks assemble unit lint".split()
BUILD_CONFIG="android/FtcRobotController/build/generated/source/buildConfig/debug/com/qualcomm/ftcrobotcontroller/BuildConfig.java"


def stamp(root):
    """Fingerprint the code and fixtures without Gradle caches, local properties or signing keys."""
    sha=hashlib.sha256()
    for name in ("README.md","WORKLOG.md",".gitignore"):
        if (root/name).is_file():
            sha.update(name.encode()+b"\0"+bytes.fromhex(digest(root/name)))
    folders=("android","tools","sim","tests","limelight","data","docs","teamcode (2)")
    for top in folders:
        for base,dirs,files_here in os.walk(root/top):
            dirs[:]=sorted(d for d in dirs if d not in BANNED and not d.startswith("."))
            for name in sorted(files_here):
                if name in BANNED or name.endswith(EXT) or name.startswith("."):
                    continue
                path=Path(base)/name
                if path.is_symlink():
                    continue
                sha.update(path.relative_to(root).as_posix().encode("utf-8")+b"\0"+bytes.fromhex(digest(path)))
    return sha.hexdigest()


def files(root,archive):
    root=root.resolve()
    tracked={e.filename for e in archive.infolist() if not e.is_dir()}
    for rel in sorted(tracked):
        path=root/rel
        require(path.is_file() and path==path.resolve(),"Missing file or symlink "+rel)
        with archive.open(rel) as f:
            require(hashlib.file_digest(f,"sha256").hexdigest()==digest(path),"Source changed "+rel)
        if (archive.getinfo(rel).external_attr>>16)&0o111:
            require(path.stat().st_mode&0o111,"Lost executable bit "+rel)
    for part in ("android/TeamCode/src","android/FtcRobotController/src","tests","sim","tools","limelight"):
        for path in (root/part).rglob("*"):
            if path.is_file() and path.suffix in {".java",".kt",".xml",".js",".cjs",".css",".html",".py",".sh",".gradle"}:
                rel=path.relative_to(root).as_posix()
                require(rel in tracked,"Extra source outside ZIP "+rel)
    return len(tracked)


def simulator(root):
    path=root/SIM
    with ZipFile(path) as jar:
        require(jar.testzip() is None,"JAR CRC")
        bundled={n for n in jar.namelist() if n.startswith("board/")}
        expected={"board/"+x.name:x for x in (root/"sim").iterdir()
                  if x.suffix in {".js",".html",".css",".svg",".woff2"}}
        expected["board/t5-field.pdf"]=root/"docs/T5_FIELD_RU.pdf"
        expected["board/charuco-a4.pdf"]=root/"docs/CHARUCO_A4.pdf"
        require(bundled==set(expected)|{"board/files.txt"},"Desk resources")
        for name,src in expected.items():
            require(jar.read(name)==src.read_bytes(),"Different resource "+name)
    return dict(sha256=digest(path),bytes=path.stat().st_size,resources=len(expected))


def tests(root,apk,jar):
    durations={}
    epochs=set()
    runs=set()
    inputs=stamp(root)
    for stage in CHECKS:
        text=(root/".verify/logs"/(stage+".log")).read_text(encoding="utf-8")
        timing=re.fullmatch(stage+r": PASS exit=0 elapsed_s=(\d+\.\d+)",text.splitlines()[-1])
        require(timing and not re.search(r"(?m)^SKIP\b",text),"Missing, skipped or failed stage "+stage)
        durations[stage]=float(timing[1])
        identity=re.search(r"(?m)^all_run=(\d+) inputs=([0-9a-f]{64})$",text)
        require(identity and identity[2]==inputs,"Source changed or incomplete run for "+stage)
        runs.add(identity[1])
        if stage in ("assemble","projects","tasks","unit","lint"):
            m=re.search(r"-PtemirobotReleaseEpoch=(\d+)",text)
            epochs.add(int(m[1]) if m else None)
        if stage=="assemble":
            require("APK PASS v2 FIRST" in text and "APK SHA256 "+apk["sha256"] in text,"Stale APK test")
        if stage=="simulator":
            require("Simulator JAR PASS" in text and jar["sha256"] in text,"Stale simulator test")
    require(len(runs)==1,"Mixed reports. Repeat ./tools/verify.sh all")
    require(len(epochs)==1,"Build stages used different release times")
    epoch=epochs.pop()
    if epoch is not None:
        instant=datetime.fromtimestamp(epoch,timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.000+0000")
        require(f'APP_BUILD_TIME = "{instant}"' in (root/BUILD_CONFIG).read_text(),"Wrong RC build time")

    suites={}
    for path in sorted((root/ANDROID/"test-results/testDebugUnitTest").glob("TEST-*.xml")):
        suite=ET.parse(path).getroot()
        name=suite.attrib["name"]
        n=int(suite.attrib["tests"])
        require(n==len(suite.findall("testcase")) and n>0 and name not in suites,name)
        require(all(suite.attrib[k]=="0" for k in ("failures","errors","skipped")),name+" not clean")
        suites[name]=n
    require(sum(suites.values())>=10 and len(suites)>=2,"Missing TeamCode Android unit tests")
    lint=ET.parse(root/ANDROID/"reports/lint-results-debug.xml").getroot()
    require(lint.tag=="issues","lint report")
    warnings=Counter()
    for item in lint.findall("issue"):
        level=item.attrib["severity"]
        require(level in ("Warning","Information","Informational","Ignore"),"lint "+level+" "+item.attrib["id"])
        warnings[level+" "+item.attrib["id"]]+=1
    started=datetime.fromtimestamp(int(runs.pop())/1e9,timezone.utc)
    return dict(stages_seconds=durations,unit=suites,lint=dict(sorted(warnings.items())),release_epoch=epoch,
                inputs=inputs,started_utc=started.isoformat(timespec="milliseconds"))


def compare(source,against=None,tools=None):
    revision=check(source)
    apk=inspect(APK,tools)
    jar=simulator(ROOT)
    builds=[]
    roots=[ROOT]
    if against is not None:
        other=against.resolve()
        require(not (other==ROOT or other.is_relative_to(ROOT) or ROOT.is_relative_to(other)),
                "Choose two separate source roots")
        roots.append(other)
    with ZipFile(source) as z:
        for root in roots:
            n=files(root,z)
            require(digest(root/APK.relative_to(ROOT))==apk["sha256"],"APK SHA mismatch")
            require(digest(root/SIM)==jar["sha256"],"Simulator SHA mismatch")
            result=tests(root,apk,jar)
            result["git_checkout"]=(root/".git").exists()
            builds.append(result)
    if len(builds)==2:
        left,right=builds
        require(left["started_utc"]!=right["started_utc"],"Duplicate run")
        for key in ("unit","lint","release_epoch","inputs"):
            require(left[key]==right[key],"Different "+key)
    return dict(revision=revision,source_sha256=digest(source),source_files=n,apk=apk,simulator=jar,
                runs=builds,hardware_checked=False)


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("zip",type=Path)
    parser.add_argument("--against",type=Path,help="second root after an independent verify.sh all")
    parser.add_argument("--build-tools",type=Path)
    parser.add_argument("--report",type=Path,help="new JSON report without local paths")
    args=parser.parse_args()
    report=compare(args.zip,args.against,args.build_tools)
    if args.report:
        with args.report.open("x",encoding="utf-8") as f:
            json.dump(report,f,ensure_ascii=False,indent=2)
            f.write("\n")
    print("Release PASS",report["source_files"],"files across",len(report["runs"]),"run(s)")
    print("APK",report["apk"]["sha256"])
    print("JAR",report["simulator"]["sha256"])
    print("Android tests",sum(report["runs"][0]["unit"].values()),"lint",report["runs"][0]["lint"])


if __name__=="__main__":
    try:
        main()
    except (OSError,ValueError,BadZipFile,ET.ParseError,subprocess.CalledProcessError) as e:
        sys.exit(str(e))
