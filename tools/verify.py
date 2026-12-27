"""One command per layer. Logs include exact commands, versions, elapsed time and exit codes."""
from contextlib import redirect_stdout, redirect_stderr
from pathlib import Path
import argparse
import os
import platform
import shlex
import shutil
import subprocess as sp
import sys
import tempfile
import time
import traceback
import zipfile

from deps import ROOT, CACHE, DESKTOP, LIBS, KEY, KEY_INFO, classpath, digest, ensure, prepare, prepare_android

WORK=ROOT/".verify"
JAVA=ROOT/"android/TeamCode/src/main/java/org/firstinspires/ftc/teamcode"
PY=ROOT/".venv/bin/python"
JAVAC=["javac","--release","8","-encoding","UTF-8","-Xlint:all,-options,-classfile","-Werror"]
TESTS=["tests.CoreTest","tests.NamedDriveTest","tests.ManualTest","tests.MatchTest","tests.MechanismsTest",
       "org.firstinspires.ftc.teamcode.vision.VisionTest","org.firstinspires.ftc.teamcode.vision.LimelightBallsTest"]


def run(*args, cwd=ROOT, timeout=None):
    cmd=[str(x) for x in args]
    print("$",shlex.join(cmd),flush=True)
    result=sp.run(cmd,cwd=cwd,stdout=sys.stdout,stderr=sys.stdout,timeout=timeout)
    print("exit",result.returncode,flush=True)
    result.check_returncode()


def menu():
    run(sys.executable,"-B","tools/check_project.py")


def compile_core(out):
    src=[f for pkg in ("config","core","drive","intake","scoring","vision","rules","navigation","strategy")
         for f in sorted((JAVA/pkg).glob("*.java"))]
    tests=sorted(f for f in (ROOT/"tests").glob("*/*.java") if f.parent.name!="sdk")
    run(*JAVAC,"-d",out,*src,*tests)


def jvm(out):
    compile_core(out)
    tests=TESTS.copy()
    tests.extend(["tests.InventoryProofTest","tests.DuoTest","tests.DuoRehearsalTest","tests.BoundaryTest","tests.RecorderTest","tests.DiagnosticsTest",
                  "tests.NavigationTest","tests.NavigationBench","tests.FloorObservationTest",
                  "tests.WheelAgreementTest","tests.WheelSurveyTest","tests.StrategyTest","tests.sim.FieldTest","tests.sim.MatchSuite",
                  "tests.sim.CrewLabTest","tests.sim.LiveLabTest","tests.VisionFlowTest","tests.SeasonVisionTest","tests.StreamMetricsTest",
                  "tests.RulesTest","tests.SeasonOracle"])
    for name in tests:
        run("java","-ea","-cp",out,name)
    run("java","-ea","-Xms16m","-Xmx64m","-XX:ActiveProcessorCount=2","-XX:+UseSerialGC",
        "-cp",out,"tests.Durability","--fast","24")
    run("java","-ea","-cp",out,"tests.SeasonOracle","data/nonadvancement/scores.csv.gz")
    simulate(out)


def simulate(out):
    if not (out/"tests/IntegratedMatch.class").exists():
        compile_core(out)
    trace=out/"integration.csv"
    run("java","-ea","-cp",out,"tests.IntegratedMatch",trace)
    view=out/"integration.html"
    run(sys.executable,"-B","tools/match_view.py",trace,view)
    trace.replace(WORK/"integration.csv")
    view.replace(WORK/"integration.html")
    print("Integrated trace",WORK/"integration.csv")
    print("Integrated viewer",WORK/"integration.html")


def simulator():
    run(sys.executable,"-B","tools/sim/report.py","--check")
    run(sys.executable,"-B","tools/sim/validity.py","--check")
    run(sys.executable,"-B","tools/sim/build.py","check")
    run(sys.executable,"-B","tools/sim/test_launch.py")
    if shutil.which("node"):
        major=int(sp.check_output(["node","-p","process.versions.node.split('.')[0]"],text=True))
        if major>=18:
            for js in sorted((ROOT/"sim").glob("*.js")):
                run("node","--check",js)
            run("node","--max-old-space-size=96","tools/sim/test_inputs.cjs")
            run("node","--max-old-space-size=64","tools/season/test_scout.cjs",sys.executable)
            run("node","--max-old-space-size=64","tools/vision/test_mount.cjs")
            run("node","--max-old-space-size=64","tools/test_wheels.cjs")
            return
    print("SKIP optional JavaScript contracts: Node 18+ not installed. No Node needed to use the simulator.")


def stress(out,options):
    if not (out/"tests/Soak.class").exists():
        compile_core(out)
    run("java","-Xmx384m","-ea","-cp",out,"tests.Soak",*options)


def duration(out,options):
    compile_core(out)
    count=int(options[0]) if options else 1
    if not 1<=count<=1000:
        raise ValueError("Specify between 1 and 1000 matches")
    print("Real time, synthetic inputs only. Allow",158*count,"seconds plus setup.",flush=True)
    run("java","-ea","-Xms16m","-Xmx64m","-XX:ActiveProcessorCount=2","-XX:+UseSerialGC","-cp",out,
        "tests.Durability","--paced",count,*options[1:])


def replay(out):
    if not (out/"tests/Soak.class").exists():
        compile_core(out)
    traces=[out/"capture.csv",out/"repeat.csv"]
    for f in traces:
        stress(out,["1","20261296",str(f)])
    if traces[0].read_bytes()!=traces[1].read_bytes():
        raise ValueError("non-deterministic output replay")
    print("Replay PASS seed=20261296",digest(traces[0]))


def sdk(out,experiment=None):
    cp=classpath(out)
    main=sorted(JAVA.rglob("*.java"))
    tests=sorted((ROOT/"android/TeamCode/src/test/java").rglob("*.java"))
    contracts=sorted((ROOT/"tests/sdk").glob("*.java"))
    run(*JAVAC,"-cp",cp,"-d",out,*main,*tests,ROOT/"tests/mechanisms/Fixture.java",*contracts)
    if contracts and not experiment:
        run("java","-ea","-cp",str(out)+os.pathsep+cp,"tests.sdk.HubContract")
        reference=out/"names-oracle.txt"
        run("java","-ea","-Xmx48m","-cp",str(out)+os.pathsep+cp,"tests.sdk.ProfileManifest",reference)
        if shutil.which("node"):
            run("node","--max-old-space-size=64","tools/sim/test_config.cjs",reference)
        run("java","-ea","-Xms24m","-Xmx48m","-XX:+UseSerialGC","-XX:ActiveProcessorCount=2",
            "-cp",str(out)+os.pathsep+cp,"tests.sdk.InputCost")
        run("java","-ea","-cp",str(out)+os.pathsep+cp,
            "com.qualcomm.hardware.limelightvision.SeasonPacketTest")
        oracle=out/"black-checked.csv"
        run("java","-ea","-Xmx48m","-cp",str(out)+os.pathsep+cp,
            "com.qualcomm.hardware.limelightvision.RecordedBlackTest",oracle)
        if shutil.which("node"):
            run("node","--max-old-space-size=48","tools/vision/test_black.cjs",oracle)
        run("java","-ea","-cp",str(out)+os.pathsep+cp,
            "org.firstinspires.ftc.teamcode.camera.VisionJournalTest")
    print("TeamCode files",len(main),"SDK test classes",len(tests))
    if not experiment:
        run("java","-ea","-cp",str(out)+os.pathsep+cp,"org.junit.runner.JUnitCore",
            "org.firstinspires.ftc.teamcode.SdkContractTest","org.firstinspires.ftc.teamcode.camera.TagAdapterTest")
    # Compile the OpModes and API contracts above against unmodified FTC and Android classes.
    # Only this host process replaces the USB device, radio status and native CPU counter.
    host=out/"host"
    host.mkdir()
    actual=str(out)+os.pathsep+cp
    run(*JAVAC,"-cp",actual,"-d",host,*sorted((ROOT/"tests/sdk/host").glob("*.java")))
    if experiment=="endurance-diagnostics":
        run("java","-ea","-Xms16m","-Xmx64m","-XX:ActiveProcessorCount=2","-cp",str(host)+os.pathsep+actual,
            "tests.sdk.LifecycleContract",host/experiment,"--diagnostic-limits",timeout=1530)
        return
    if experiment in ("endurance","endurance-teleop"):
        profiles=experiment=="endurance-teleop"
        run("java","-ea","-Xms16m","-Xmx64m","-XX:ActiveProcessorCount=2","-cp",str(host)+os.pathsep+actual,
            "tests.sdk.Endurance",host/experiment,*(["--profiles"] if profiles else []),
            timeout=420 if profiles else 210)
        from endurance import verify
        verify(host/experiment,profiles)
        return
    if experiment=="loopcost":
        import loopcost
        loopcost.compare(out,host,actual)
        return
    run("java","-ea","-Xmx96m","-XX:ActiveProcessorCount=2","-cp",str(host)+os.pathsep+actual,
        "tests.sdk.LifecycleContract",host/"journals",timeout=90)
    from experiments import read_robot
    traces=sorted((host/"journals").glob("*/temirobot/*.csv"))
    if len(traces)!=11:
        raise ValueError("Incomplete OpMode recordings")
    for path in traces:
        rows=read_robot([path])
        if len(rows)!=1:
            raise ValueError("Wrong OpMode recording count")
        row=next(iter(rows.values()))
        if row["state"]!="CLOSED" or (int(row["zero_failures"])>0)!=("ZERO_FAILED" in path.parent.parent.name):
            raise ValueError("Missing STOP state "+path.name)
    print("Lifecycle CSV PASS",len(traces))
    wheels=sorted((host/"journals").glob("*/temirobot/wheels/*.csv"))
    if len(wheels)!=1:
        raise ValueError("Wrong number of encoder logs")
    if shutil.which("node") and int(sp.check_output(["node","-p","process.versions.node.split('.')[0]"],text=True))>=18:
        run("node","-e","const {wheels}=require('./tools/bench_wheels.cjs');"
            "const data=wheels.parse(require('node:fs').readFileSync(process.argv[1],'utf8'));"
            "require('node:assert/strict').deepEqual(data.samples[0].delta,[1000,1001,1002,1003]);"
            "console.log('Wheel lifecycle CSV PASS');",wheels[0])
    run("java","-ea","-Xmx72m","-XX:ActiveProcessorCount=2","-cp",str(host)+os.pathsep+actual,
        "tests.sdk.StrokeContract",host/"strokes",timeout=60)
    strokes=sorted((host/"strokes").glob("*/temirobot/*.csv"))
    if len(strokes)!=200:
        raise ValueError("Incomplete injection matrix")
    for path in strokes:
        rows=read_robot([path])
        label=path.parent.parent.name
        if len(rows)!=1:
            raise ValueError("Wrong number of strokes for "+label)
        row=next(iter(rows.values()))
        if row["state"]!="CLOSED" or (int(row["zero_failures"])>0)!=label.endswith("-ZERO"):
            raise ValueError("Missing final output status in "+label)
    print("Stroke CSV PASS",len(strokes))


def python_tests():
    run(sys.executable,"-B","tools/test_inspect_apk.py")
    run(sys.executable,"-B","tools/test_release.py")
    run(sys.executable,"-B","tools/kit/test_kit.py","-q")
    run(sys.executable,"-B","tools/navigation_plot.py","--check")
    run(sys.executable,"-B","tools/season/test_season.py","-q")
    run(sys.executable,"-B","tools/season/render.py","--check")
    run(sys.executable,"-B","tools/season/scout.py","--check")
    run(sys.executable,"-B","-m","unittest","discover","-s","tools","-p","test_analysis.py","-v")
    run(sys.executable,"-B","tools/matches.py")
    run(sys.executable,"-B","tools/replay.py","data/demo/robot.csv","--run","D001")
    run(sys.executable,"-B","tools/replay.py","data/demo/duo.csv","--run","SIM_DUO_01")
    run(sys.executable,"-B","tools/replay.py","data/demo/health.csv","--run","SIM_HEALTH")
    run(sys.executable,"-B","tools/experiments.py","--demo")
    run(sys.executable,"-B","tools/vision/labels.py","--self-test","data/vision/labels.csv")


def legacy():
    check_venv()
    run(PY,"-B","tools/legacy.py")


def check_venv():
    if not PY.is_file():
        raise FileNotFoundError("Нет локального .venv. Выполните ./tools/verify.sh prepare")
    run(PY,"-B","-c","import cv2,numpy; print(cv2.__version__,numpy.__version__); "
        "assert (cv2.__version__,numpy.__version__)==('4.12.0','2.2.6')")


def vision(out):
    check_venv()
    run(PY,"-B","tools/vision/test_ll_monitor.py","-v")
    run(PY,"-B","tools/vision/black_demo.py")
    run(PY,"-B","tools/vision/black_bench.py","smoke")
    run(PY,"-B","tools/vision/black_lesson.py")
    run(PY,"-B","tools/vision/field_eval.py","--self-test")
    run(PY,"-B","tools/vision/series_check.py")
    run(*JAVAC,"-d",out,JAVA/"vision/CameraGeometry.java",ROOT/"tests/vision/LensOracle.java")
    run(PY,"-B","tools/vision/lens_trial.py","--classes",out)
    colors=out/"season-colors.jsonl"
    run(PY,"-B","tools/vision/season_eval.py","--check","--packets",colors)
    carpet=out/"carpet.jsonl"
    run(PY,"-B","tools/vision/carpet_eval.py","--check","--baseline",
        "tests/vision/reference/bb262.py","--packets",carpet)
    tags=out/"tags.jsonl"
    run(PY,"-B","tools/vision/tag_bench.py","--check","--packets",tags)
    packets=out/"limelight9.jsonl"
    run(PY,"-B","tools/vision/check_black_9.py","--packets",packets)
    cp=classpath(out)
    run(*JAVAC,"-cp",cp,"-d",out,JAVA/"vision/LimelightBalls.java",ROOT/"tests/sdk/LLPacketTest.java")
    run(*JAVAC,"-cp",cp,"-sourcepath",JAVA.parents[3],"-d",out,
        ROOT/"tests/sdk/SeasonPacketTest.java",ROOT/"tests/sdk/FloorStream.java")
    run(PY,"-B","tools/vision/floor_trial.py","--check","--cp",str(out)+os.pathsep+cp)
    if shutil.which("node") and int(sp.check_output(["node","-p","process.versions.node.split('.')[0]"],text=True))>=18:
        run(*JAVAC,"-d",out,JAVA/"vision/CameraGeometry.java",ROOT/"tests/vision/MountOracle.java")
        run(PY,"-B","tools/vision/mount_oracle.py",out)
    else:
        print("SKIP optional Horn/SVD/Java consistency check (Node 18+ required).")
    run("java","-ea","-cp",str(out)+os.pathsep+cp,
        "com.qualcomm.hardware.limelightvision.SeasonPacketTest",colors,tags,carpet)
    run("java","-ea","-cp",str(out)+os.pathsep+cp,
        "com.qualcomm.hardware.limelightvision.LLPacketTest",packets)
    desktop=ensure(CACHE/DESKTOP,LIBS[DESKTOP],False)
    src=ensure(CACHE/"opencv.aar",LIBS["opencv.aar"],False)
    with zipfile.ZipFile(src) as archive:
        (out/"opencv.jar").write_bytes(archive.read("classes.jar"))
    run(PY,"-B","tools/vision/benchmark.py","--opencv-jar",desktop,"--android-opencv",out/"opencv.jar")


def gradle(*tasks):
    args=["./gradlew","--no-daemon","--max-workers=2","--console=plain"]
    if "TEMIROBOT_RELEASE_EPOCH" in os.environ:
        epoch=os.environ["TEMIROBOT_RELEASE_EPOCH"]
        if not (len(epoch)==10 and epoch.isascii() and epoch.isdigit() and epoch[0]!="0" and int(epoch)<=time.time()):
            raise ValueError("TEMIROBOT_RELEASE_EPOCH должен содержать время начала выпуска в секундах Unix")
        args.append("-PtemirobotReleaseEpoch="+epoch)
    if os.environ.get("TEMIROBOT_OFFLINE")=="1":
        args.append("--offline")
    run(*args,*tasks,cwd=ROOT/"android")


def apk_info():
    build=ROOT/"android/TeamCode/build/outputs/apk/debug"
    files=list(build.glob("*.apk"))
    if len(files)!=1:
        raise ValueError(f"Ожидается ровно один debug APK в {build}")
    apk=files[0]
    with zipfile.ZipFile(apk) as a:
        if a.testzip() or "AndroidManifest.xml" not in a.namelist():
            raise ValueError("Damaged APK")
        dex=b"".join(a.read(n) for n in a.namelist() if n.endswith(".dex"))
        for name in ["Driver","MatchAuto","Inspect","DryRun","PortCheck","PracticeDrive","PracticeManual","PracticeDuo",
                     "IntakeCheck","FeederCheck","ShooterCheck","VisionCheck","BallCheck","ColorCheck","TagCheck","AutoCheck","DuoCheck","WheelCheck"]:
            if f"Lorg/firstinspires/ftc/teamcode/opmode/{name};".encode() not in dex:
                raise ValueError("Missing "+name)
        for name in ["Ltests/Fixture;","Ltests/Rig;","Ltests/IntegratedMatch;","Ltests/sim/","Lcom/sun/net/httpserver/",
                     "TEMIROBOT_MOCK_RADIO_OUTSIDE_APK","TEMIROBOT_MOCK_CAMERA_OUTSIDE_APK",
                     "Ltests/sdk/","Lcom/qualcomm/hardware/limelightvision/RecordedBlackTest;",
                     "Lcom/qualcomm/robotcore/eventloop/opmode/LifecycleFlags;",
                     "Lorg/firstinspires/ftc/teamcode/opmode/LogicalDuo;",
                     "Lorg/firstinspires/myamircode/teamcode/MyAmirAuto;"]:
            if name.encode() in dex:
                raise ValueError("Unexpected "+name)
        if any(n.startswith(("sim/","board/","assets/sim/")) or n.endswith("games.csv.gz") for n in a.namelist()):
            raise ValueError("Desktop-only simulator data in APK")
    import json
    metadata=json.loads((build/"output-metadata.json").read_text())
    if metadata["applicationId"]!="com.qualcomm.ftcrobotcontroller":
        raise ValueError("Unexpected applicationId")
    print(metadata["applicationId"],apk,apk.stat().st_size,"bytes",digest(apk))
    run(sys.executable,"-B","tools/inspect_apk.py",apk)


def android():
    ensure(KEY,KEY_INFO,False)
    gradle("clean",":TeamCode:assembleDebug")
    apk_info()


def main():
    os.chdir(ROOT)
    parser=argparse.ArgumentParser(description=__doc__)
    stages=["layout","jvm","python","legacy","sdk","vision","stress","replay","simulator"]
    android_stages=["projects","tasks","assemble","unit","lint"]
    parser.add_argument("target",nargs="?",default="check",
        choices=stages+android_stages+["check","all","prepare","prepare-android","android","pack",
                                      "simulate","duration","loopcost","endurance","endurance-teleop",
                                      "endurance-diagnostics"])
    parser.add_argument("options",nargs="*",help="stress [count [seed [new-trace.csv]]] or duration [count [UTC-stop]]")
    args=parser.parse_args()
    if args.options and (args.target not in ("stress","duration") or
                         len(args.options)>(2 if args.target=="duration" else 3)):
        parser.error("invalid options for "+args.target)
    if args.target=="check": selected=stages
    elif args.target=="all": selected=stages+android_stages
    elif args.target=="android": selected=android_stages
    else: selected=[args.target]
    logs=WORK/"logs"
    logs.mkdir(parents=True,exist_ok=True)
    identity=None
    if args.target=="all":
        from check_release import stamp
        identity=f"all_run={time.time_ns()} inputs={stamp(ROOT)}"
    print("Logs",logs,flush=True)
    result=0
    with tempfile.TemporaryDirectory(prefix="compile ",dir=WORK) as work:
        dest=Path(work)
        core=dest/"core";core.mkdir()
        adapter=dest/"sdk";adapter.mkdir()
        actions={
            "prepare-android":prepare_android,
            "simulate":lambda:simulate(core), "simulator":simulator,
            "replay":lambda:replay(core), "prepare":prepare, "layout":menu, "jvm":lambda:jvm(core),
            "sdk":lambda:sdk(adapter), "loopcost":lambda:sdk(adapter,"loopcost"), "stress":lambda:stress(core,args.options),
            "endurance":lambda:sdk(adapter,"endurance"),
            "endurance-teleop":lambda:sdk(adapter,"endurance-teleop"),
            "endurance-diagnostics":lambda:sdk(adapter,"endurance-diagnostics"),
            "duration":lambda:duration(core,args.options),
            "python":python_tests, "legacy":legacy, "vision":lambda:vision(dest),
            "projects":lambda:gradle("projects"), "tasks":lambda:gradle("tasks","--all","--warning-mode","all"),
            "assemble":android, "unit":lambda:gradle(":TeamCode:testDebugUnitTest"),
            "lint":lambda:gradle(":TeamCode:lintDebug"),
            "pack":lambda:run(sys.executable,"-B","tools/package_source.py"),
        }
        for name in selected:
            path=logs/(name+".log")
            if name=="duration":
                print("Real time. 158 s per match. Progress in",path,flush=True)
            if name.startswith("endurance"):
                minutes={"endurance":3,"endurance-teleop":6,"endurance-diagnostics":24}[name]
                print(f"Real time, simulated hardware. About {minutes} min. Progress in",path,flush=True)
            begin=time.monotonic()
            rc=0
            with path.open("w",encoding="utf-8",buffering=1) as stream, redirect_stdout(stream),redirect_stderr(stream):
                print("stage",name,platform.system(),platform.machine(),sys.version.split()[0])
                if identity:
                    print(identity)
                try:
                    if name not in ("prepare","prepare-android","python","pack","layout"):
                        if not (shutil.which("java") and shutil.which("javac")):
                            raise FileNotFoundError("Нужен JDK 21")
                        run("javac","-version")
                    actions[name]()
                except sp.CalledProcessError as error:
                    rc=error.returncode or 1
                except (FileNotFoundError,PermissionError) as error:
                    rc=2; print("BLOCKED",error)
                except Exception:
                    traceback.print_exc()
                    rc=1
            body=path.read_text(encoding="utf-8",errors="replace")
            blocked=rc==2 or any(marker in body for marker in
                ("SDK location not found","License for package","UnknownHostException","Operation not permitted",
                 "Could not resolve host","Failed to find target with hash string"))
            status="PASS" if rc==0 else "BLOCKED" if blocked else "FAIL"
            line=f"{name}: {status} exit={rc} elapsed_s={time.monotonic()-begin:.3f}"
            with path.open("a",encoding="utf-8") as f: print(line,file=f)
            print(line,flush=True)
            if rc:
                print("\n".join(body.splitlines()[-18:]),flush=True)
                result=1
            else:
                for row in body.splitlines():
                    if row.startswith(("Replay PASS","Soak PASS","Mac worst","CoreTest PASS","NamedDriveTest PASS","ManualTest PASS","MatchTest PASS","OK (","IntegratedMatch PASS","Integrated trace","Integrated viewer",
                            "MechanismsTest PASS","VisionTest PASS","VisionFlowTest PASS","HubContract PASS",
                            "LimelightBallsTest PASS","LLPacketTest PASS","SeasonPacketTest PASS","VisionJournalTest PASS","BB9.5 ",
                            "Season stream","BlueCarpet PASS","Carpet stream","SeasonVision PASS","TagBench PASS","Tag pixels","SeasonVisionTest PASS","StreamMetricsTest PASS","FieldEval PASS",
                            "DuoTest PASS","DuoRehearsalTest PASS","BoundaryTest PASS","CrewLabTest PASS","LiveLab PASS","RecorderTest","InventoryProofTest","NavigationTest","NavigationBench",
                            "Scout index PASS","Team profiles PASS","FloorObservation PASS","Floor trial PASS","Live Duo demo PASS",
                            "DurationLog PASS","Durability PASS","DiagnosticsTest PASS","us=n/","wall_s=","WheelAgreementTest","StrategyTest","FieldTest","MatchSuite",
                            "Lifecycle PASS","Lifecycle CSV PASS","Model comparison PASS","Duo lessons PASS",
                            "Stroke PASS","Stroke CSV PASS","Endurance ","LoopCost comparison PASS",
                            "Duo offline lessons PASS","Board input contracts PASS","Simulator JAR PASS","Paired smoke PASS",
                            "Release reader PASS","APK reader PASS","APK PASS","APK SHA256",
                            "PASS BIOBUZZ","RulesTest","SeasonOracle PASS","Black9 PASS","Ran ","SOURCE ZIP")):
                        print(" ",row)
    return result


if __name__=="__main__":
    sys.exit(main())
