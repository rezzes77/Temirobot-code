"""Cheap layout checks that also work in an extracted ZIP without Git or the SDK."""
from pathlib import Path
import hashlib
import re
import sys
from urllib.parse import unquote, urlsplit

ROOT=Path(__file__).resolve().parents[1]
JAVA=ROOT/"android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode"

# Expected Driver Station labels, shared by the source and the compiled DEX checks.
# sdkType, group, simple class name. PortCheck must remain outside this map.
MENU={
    "Temirobot Driver":("TeleOp","Match","Driver"),
    "Temirobot Auto":("Autonomous","Match","MatchAuto"),
    "Temirobot Drive":("TeleOp","Practice","PracticeDrive"),
    "Temirobot Manual":("TeleOp","Practice","PracticeManual"),
    "Temirobot Duo":("TeleOp","Practice","PracticeDuo"),
    **{"Temirobot "+name:("TeleOp","Diagnostics",name) for name in (
        "Inspect","IntakeCheck","FeederCheck","ShooterCheck","VisionCheck","BallCheck",
        "ColorCheck","TagCheck","AutoCheck","WheelCheck","DuoCheck","DryRun")},
}


def require(test, message):
    if not test:
        raise ValueError(message)


def check():
    local_links=0
    board=ROOT/"sim/index.html"
    html=board.read_text(encoding="utf-8")
    views=set(re.findall(r'<section id="([^"]+)" class="view\b',html))
    require("match" in views and "log" in views,"simulator sections")
    for link in re.findall(r'href="#([^"]+)"',html):
        require(link in views|{"workspace"},"unknown simulator href #"+link)
    fragments=set()
    for source in [ROOT/"README.md",*sorted((ROOT/"docs").rglob("*.md"))]:
        for link in re.findall(r"\]\(([^)]+)\)",source.read_text()):
            url=urlsplit(link.strip("<>"))
            if url.scheme in ("http","https") or not url.path:
                continue
            target=(source.parent/unquote(url.path)).resolve()
            require(target.is_relative_to(ROOT) and target.exists(),source.name+" broken local link "+link)
            if target==board and url.fragment:
                section=unquote(url.fragment)
                require(section in views,source.name+" unknown simulator tab "+link)
                fragments.add(section)
            local_links+=1
    require(fragments==views,"No local link to simulator section "+str(views-fragments))
    print("PASS documentation links",local_links,"simulator tabs",len(fragments),"of",len(views))
    names={}
    skipped=[]
    for path in (ROOT/"android").glob("*/src/main/java/**/*.java"):
        code=re.sub(r"(?s)/\*.*?\*/|(?m://[^\n]*)", "", path.read_text())
        if path.is_relative_to(JAVA):
            require("package org.firstinspires.ftc.teamcode." in code, path.name)
            if not path.name=="Hub.java":
                require(not re.search(r"\.(setPower|setVelocity|setMode|setPosition|setDirection)\s*\(",code),
                        "Extra actuator writer "+path.name)
            if path.parent.name not in ("opmode","hardware","camera"):
                require(not re.search(r"^import (android|com\.qualcomm|org\.opencv|org\.firstinspires\.ftc\.(?!teamcode))",
                                      code, flags=re.M), "SDK leaked into JVM "+path.name)
            require("import tests." not in code and "Thread.sleep(" not in code, path.name)
            if path.name in ("DuoCheck.java","DuoRehearsal.java","ReadOnlyMode.java"):
                require(not re.search(r"\b(hardwareMap|HardwareMap|Hub|Session|OutputGuard|LimelightManager|DcMotor|Servo)\b",
                                      code), "hardware in rehearsal "+path.name)
            require(not re.search(r"\b(java\.net|Socket|HttpClient|Retrofit)\b",code),path.name)
            require("Limelight3A" not in code or str(path.relative_to(JAVA)) in (
                "opmode/BallCheck.java","opmode/DiagnosticMode.java","hardware/Hub.java",
                "camera/LimelightManager.java"),path.name)
            if path.name!="Hub.java":
                require(not re.search(r"\bhardwareMap\s*\.\s*(tryGet|get)\(",code),path.name)
            require(not re.search(r"\.(uploadPipeline|uploadFieldmap|uploadPython|deleteSnapshots?)\(",code),path.name)
            if path.name!="BallCheck.java":
                require(".pipelineSwitch(" not in code,path.name)
        for annotation,params in re.findall(r"@(Autonomous|TeleOp)\s*\((.*?)\)",code,re.S):
            if "@Disabled" in code:
                skipped.append(path.name)
                continue
            name=re.search(r'name\s*=\s*"([^"]+)"',params).group(1)
            group=re.search(r'group\s*=\s*"([^"]+)"',params).group(1)
            require(name not in names,"Duplicate "+name)
            names[name]=(annotation,group,path.stem)
    require(names==MENU,str(names))
    require("PortCheck.java" in skipped,"PortCheck must stay disabled in the portable build")
    require(not any("teamcode (2)" in p.read_text() or "../tests" in p.read_text()
                    for p in (ROOT/"android").glob("**/*.gradle") if p.is_file() and "build" not in p.parts),"legacy included")
    require(hashlib.sha256((ROOT/"android/gradle/wrapper/gradle-wrapper.jar").read_bytes()).hexdigest()
            =="2db75c40782f5e8ba1fc278a5574bab070adccb2d21ca5a6e5ed840888448046","wrapper changed")
    require((ROOT/"android/gradlew").stat().st_mode & 0o111,"gradlew execute bit")
    print("PASS active annotations",names,"disabled",len(skipped),"single Hub writer; simulator outside app")
    print("Driver Station menu HARDWARE REQUIRED")


if __name__=="__main__":
    try:
        check()
    except (OSError, ValueError) as error:
        sys.exit(str(error))
