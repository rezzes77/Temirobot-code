"""Small negative tests of the release consistency check. Synthetic records only."""
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile
from check_project import require
from check_release import ANDROID, BUILD_CONFIG, CHECKS, files, stamp, tests as read_results


def create(root,name,text):
    path=root/name
    path.parent.mkdir(parents=True,exist_ok=True)
    path.write_text(text)
    return path


def main():
    rejected=0
    def reject(fn):
        nonlocal rejected
        try:
            fn()
        except ValueError:
            rejected+=1
            return
        raise AssertionError("Inconsistent package accepted")

    with TemporaryDirectory(prefix="Копия NEXT ") as scratch:
        root=Path(scratch)
        src=create(root,"tests/core/Local.java","class Local {}")
        with ZipFile(root/"one.zip","w") as z:
            z.write(src,src.relative_to(root))
        with ZipFile(root/"one.zip") as z:
            require(files(root,z)==1,"tree")
            src.write_text("// edited")
            reject(lambda:files(root,z))
            src.write_text("class Local {}")
            extra=create(root,"android/TeamCode/src/Other.java","class Other {}")
            reject(lambda:files(root,z))
            extra.unlink()
        first=stamp(root)
        create(root,"android/local.properties","sdk.dir=fixture")
        create(root,"android/TeamCode/build/generated/Temp.java","compiled")
        create(root,"android/.gradle/history.dat","cache")
        require(stamp(root)==first,"build output influenced inputs")

        apk={"sha256":"a"*64}
        jar={"sha256":"b"*64}
        def read():
            return read_results(root,apk,jar)
        for s in CHECKS:
            text=f"stage {s} Darwin arm64 3.11\nall_run=1780000000000000000 inputs={first}\n"
            if s=="assemble":
                text+="APK PASS v2 FIRST debug\nAPK SHA256 "+apk["sha256"]+"\n"
            if s=="simulator":
                text+="Simulator JAR PASS example.jar "+jar["sha256"]+"\n"
            if s in ("projects","tasks","assemble","unit","lint"):
                text+="-PtemirobotReleaseEpoch=1798329600\n"
            create(root,".verify/logs/"+s+".log",text+f"{s}: PASS exit=0 elapsed_s=1.000\n")
        config=create(root,BUILD_CONFIG,'APP_BUILD_TIME = "2026-12-27T00:00:00.000+0000";')
        for name in ("First","Second"):
            xml=(f'<testsuite name="{name}" tests="5" failures="0" errors="0" skipped="0">'
                 +'<testcase/>'*5+'</testsuite>')
            suite=create(root,ANDROID/("test-results/testDebugUnitTest/TEST-"+name+".xml"),xml)
        lint=create(root,ANDROID/"reports/lint-results-debug.xml",
                    '<issues><issue id="Sample" severity="Warning"/></issues>')
        require(read()["lint"]=={"Warning Sample":1},"should report existing warnings")

        def change(path,start,end):
            text=path.read_text()
            require(start in text,"fixture")
            path.write_text(text.replace(start,end))
            reject(read)
            path.write_text(text)
        change(src,"Local","NewSource")
        change(config,"00:00:00","00:00:01")
        change(suite,'failures="0"','failures="1"')
        change(suite,'skipped="0"','skipped="1"')
        change(suite,'tests="5"','tests="6"')
        change(lint,'Warning','Error')
        logs=root/".verify/logs"
        change(logs/"assemble.log","a"*64,"0"*64)
        change(logs/"simulator.log","b"*64,"0"*64)
        change(logs/"tasks.log","1798329600","1798329601")
        for stage in CHECKS:
            change(logs/(stage+".log"),"PASS exit","FAIL exit")
            change(logs/(stage+".log"),"1780000000","1780000001")
            change(logs/(stage+".log"),"stage ","SKIP optional layer\nstage ")
        require(len(read()["stages_seconds"])==14,"recovery")
    print("Release reader PASS stable inputs, isolated tree, build time, tests, lint. Rejected",rejected)


if __name__=="__main__":
    main()
