"""Validate an FTC debug APK locally with Android SDK Build Tools. Does not use ADB."""
import argparse
from dataclasses import dataclass
import json
import os
from pathlib import Path
import re
import subprocess
import sys

from check_project import MENU, ROOT, require
from deps import digest

APK=ROOT/"android/TeamCode/build/outputs/apk/debug/TeamCode-debug.apk"
PREFIX="Lorg/firstinspires/ftc/teamcode/opmode/"
BASE="Lcom/qualcomm/robotcore/eventloop/opmode/"
SDK_TYPE=re.compile(rb"VISIBILITY_RUNTIME "+BASE.encode()+rb"(TeleOp|Autonomous|Disabled);")
DEBUG_CERT="c419cd70392ca2cc76738984044a651950aff15b50cd00085016162a236c84b3"


@dataclass
class Definition:
    path: str
    annotations: tuple
    parent: str=""
    public: bool=False
    constructor: bool=False


def definitions(stream):
    """Read a dexdump -a -n stream one class at a time, including multidex archives."""
    current=None
    annotations=[]
    class_annotations=False
    method=signature=b""
    for line in stream:
        if line.startswith(b"Class #"):
            if current is not None:
                yield current
                current=None
            if b"annotations:" in line:
                annotations=[]
            class_annotations=False
        elif line.startswith(b"Annotations on "):
            class_annotations=line.strip()==b"Annotations on class"
        elif class_annotations and b"VISIBILITY_RUNTIME" in line:
            found=SDK_TYPE.search(line)
            if found:
                props={key.decode():value.decode() for key,value in re.findall(rb'(name|group)="([^"]*)"',line)}
                annotations.append((found[1].decode(),props.get("name",""),props.get("group","")))
        elif line.startswith(b"  Class descriptor "):
            path=line.split(b"'")[1].decode()
            if annotations or path.startswith(PREFIX):
                current=Definition(path,tuple(annotations))
            annotations=[]
            method=signature=b""
        elif current is not None:
            if line.startswith(b"  Superclass "):
                current.parent=line.split(b"'")[1].decode()
            elif line.startswith(b"  Access flags "):
                current.public=b"PUBLIC" in line and b"ABSTRACT" not in line
            elif line.startswith(b"      name "):
                method=line.split(b":",1)[1].strip()
                signature=b""
            elif line.startswith(b"      type "):
                signature=line.split(b":",1)[1].strip()
            elif line.startswith(b"      access "):
                if method==b"'<init>'" and signature==b"'()V'" and b"PUBLIC" in line:
                    current.constructor=True
                method=signature=b""
    if current is not None:
        yield current


def menu(records):
    classes={}
    entries={}
    disabled=[]
    for row in records:
        require(row.path not in classes, "Repeat class "+row.path)
        classes[row.path]=row
        active=[a for a in row.annotations if a[0]!="Disabled"]
        if len(active)!=len(row.annotations):
            disabled.append(row.path)
            if row.path==PREFIX+"PortCheck;":
                require(active==[("TeleOp","Temirobot PortCheck","Diagnostics")],"Disabled PortCheck annotation")
            continue
        if not active:
            continue
        require(len(active)==1,"Ambiguous SDK type "+row.path)
        kind,name,group=active[0]
        require(name in MENU and name not in entries,"Unexpected or repeated OpMode "+name)
        require(row.path==PREFIX+MENU[name][2]+";","Wrong class for "+name)
        require((kind,group)==MENU[name][:2],"Wrong annotation for "+name)
        require(row.public and row.constructor,"Missing public class or no-arg constructor "+name)
        entries[name]=row
    require(set(entries)==set(MENU),"Missing: "+str(sorted(set(MENU)-entries.keys())))
    require(PREFIX+"PortCheck;" in disabled,"PortCheck must be disabled")
    for name,row in entries.items():
        seen=set()
        while row.parent!=BASE+"LinearOpMode;":
            require(row.parent in classes and row.parent not in seen,"Bad FTC superclass "+name)
            seen.add(row.parent)
            row=classes[row.parent]
    return dict(modes=[dict(label=n,kind=k,group=g,implementation=c) for n,(k,g,c) in MENU.items()],
                disabled=len(disabled),port_check_disabled=True)


def read_dex(tools,apk):
    with subprocess.Popen([tools/"dexdump","-a","-n",apk],stdout=subprocess.PIPE,bufsize=262144) as proc:
        try:
            records=list(definitions(proc.stdout))
        except BaseException:
            proc.kill()
            raise
        require(proc.wait()==0,"dexdump failed")
    return menu(records)


def build_tools():
    local=ROOT/"android/local.properties"
    paths=[]
    if local.is_file():
        setting=re.search(r"(?m)^\s*sdk\.dir\s*=\s*(.+)$",local.read_text())
        if setting:
            paths.append(setting[1].strip().replace(r"\ "," ").replace(r"\:",":"))
    paths.extend(os.environ.get(k) for k in ["ANDROID_HOME","ANDROID_SDK_ROOT"])
    paths.extend([Path.home()/"Library/Android/sdk",Path.home()/"Android/Sdk"])
    for folder in filter(None,paths):
        tools=Path(folder)/"build-tools/35.0.0"
        if tools.is_dir():
            return tools
    raise FileNotFoundError("Нужны Build Tools 35.0.0. Укажите папку через --build-tools.")


def inspect(apk,tools=None):
    tools=tools or build_tools()
    require(apk.is_file(),"APK not found "+str(apk))
    cert=subprocess.check_output([tools/"apksigner","verify","--verbose","--print-certs",apk],text=True)
    require("Verified using v2 scheme (APK Signature Scheme v2): true" in cert.splitlines(),"APK v2")
    require("Number of signers: 1" in cert.splitlines(),"one signer")
    require("Signer #1 certificate SHA-256 digest: "+DEBUG_CERT in cert.splitlines(),"FIRST debug fixture")
    badging=subprocess.check_output([tools/"aapt","dump","badging",apk],text=True)
    for part in ["package: name='com.qualcomm.ftcrobotcontroller' versionCode='63' versionName='12.0'",
                 "sdkVersion:'24'","targetSdkVersion:'28'","application-debuggable",
                 "launchable-activity: name='org.firstinspires.ftc.robotcontroller.internal.PermissionValidatorWrapper'"]:
        require(part in badging,"Manifest: "+part)
    arch=next((s for s in badging.splitlines() if s.startswith("native-code:")),"")
    abi=sorted(re.findall(r"'([^']+)'",arch))
    require(abi==["arm64-v8a","armeabi-v7a"],"Wrong ABI "+str(abi))
    return dict(package="com.qualcomm.ftcrobotcontroller",version="12.0",version_code=63,
                sdk_min=24,sdk_target=28,abi=abi,signature_v2=True,debug_cert_sha256=DEBUG_CERT,
                bytes=apk.stat().st_size,sha256=digest(apk),**read_dex(tools,apk))


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk",nargs="?",type=Path,default=APK)
    parser.add_argument("--build-tools",type=Path)
    parser.add_argument("--json",action="store_true")
    args=parser.parse_args()
    report=inspect(args.apk,args.build_tools)
    if args.json:
        print(json.dumps(report,indent=2))
    else:
        for e in report["modes"]:
            print(f"{e['group']:12} {e['kind']:10} {e['label']:26} {e['implementation']}")
        print("APK PASS v2 FIRST debug 12.0 arm64+armv7. DEX registrations",len(report["modes"]),
              "public LinearOpModes. Disabled PortCheck. DS menu requires hardware.")
        print("APK SHA256",report["sha256"])


if __name__=="__main__":
    try:
        main()
    except (OSError,ValueError,subprocess.CalledProcessError) as error:
        sys.exit(str(error))
