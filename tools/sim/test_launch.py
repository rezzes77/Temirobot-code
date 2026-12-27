"""Verify the portable launcher away from the build tree, without a browser or listener."""
from pathlib import Path
import os
import shutil
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[2]
JAR = ROOT/".verify"/"Temirobot-Simulator.jar"
VM = ["java", "-ea", "-XX:+UseSerialGC", "-XX:ActiveProcessorCount=2",
      "-Xms24m", "-Xmx88m", "-Djava.awt.headless=true", "-jar"]


def check(cwd, args, *, success=True, expected="", env=None):
    result = subprocess.run([str(x) for x in args], cwd=cwd, stdout=subprocess.PIPE,
                            stderr=subprocess.STDOUT, timeout=45, env=env)
    output = result.stdout.decode("utf-8", "replace")
    if (result.returncode == 0) != success or expected not in output or "http://127.0.0.1:" in output:
        raise ValueError(f"launcher result {result.returncode} {output[-800:]}")
    if success and ("Temirobot PASS" not in output or "match=158s | Duo=CLOSED" not in output):
        raise ValueError("incomplete self-check")
    return output


def check_offline(launcher):
    # Substitute the macOS opener. No GUI, browser, Java, listener or device access.
    kit=launcher.parent
    tools=kit/"stub JDK"/"bin"
    tools.mkdir(parents=True)
    opener=tools/"open"
    opener.write_text('#!/bin/bash\nset -eu\n[ "$#" = 1 ] && [ -s "$1" ] || exit 5\ncat "$1"\n')
    opener.chmod(0o755)
    java=tools/"java"
    java.write_text('#!/bin/bash\ntouch jvm_invoked\nexit 6\n')
    java.chmod(0o755)
    env={**os.environ,"PATH":str(tools)+os.pathsep+"/usr/bin:/bin","JAVA_HOME":str(tools.parent)}
    def launch(*args):
        return subprocess.run([launcher,*args],cwd=kit.parent,env=env,stdout=subprocess.PIPE,
                              stderr=subprocess.STDOUT,timeout=15)
    if launch("--offline").returncode!=1 or launch("--offline","--check").returncode!=2:
        raise AssertionError("missing page / invalid argument accepted")
    (kit/"sim").mkdir()
    for page in ("index.html","sim/index.html"):
        (kit/page).write_text(page+"\n",encoding="ascii")
        result=launch("--offline")
        if result.returncode or result.stdout.splitlines()[-1]!=page.encode("ascii"):
            raise AssertionError("wrong offline entry "+page)
    if (kit/"jvm_invoked").exists():
        raise AssertionError("offline mode tried to start Java")
    print("Offline PASS source and training kit layouts, no JVM, missing page and extra flag rejected")


def main():
    if not JAR.is_file():
        raise FileNotFoundError("build the simulator JAR first")
    # Temporary copies only. This intentionally doesn't depend on the path to this checkout.
    with tempfile.TemporaryDirectory(prefix="kit ", dir=JAR.parent) as temp:
        new = Path(temp)/"Тренировка FTC #1"
        new.mkdir()
        archive = new/JAR.name
        shutil.copy2(JAR, archive)
        check(temp, [*VM, archive, "--check"])
        script = "Start.cmd" if os.name=="nt" else "Start.command"
        launcher = new/script
        shutil.copy2(ROOT/"sim"/script, launcher)
        env = {**os.environ, "JAVA_HOME":str(new/"Missing JDK")}
        if os.name=="nt":
            run = ["cmd.exe", "/d", "/c", launcher]
        else:
            subprocess.run(["/bin/bash","-n",str(launcher)],check=True)
            run = [launcher]
        check(temp, [*run, "--check"], env=env)
        check(temp, [*run, "--invalid"], success=False, expected=script)
        if os.name!="nt":
            check_offline(launcher)
        # A valid ZIP after an incomplete transfer still must not pass a kit check.
        with zipfile.ZipFile(archive) as src, zipfile.ZipFile(new/"damaged.jar", "x") as dst:
            for item in src.infolist():
                data=src.read(item)
                if item.filename=="board/scout-data.js":
                    data=data[:-1]
                dst.writestr(item,data)
        check(temp,[*VM,new/"damaged.jar","--check"],success=False,expected="damaged resource scout-data.js")
        check(temp,[*VM,archive,"--check"])
        print("Launcher PASS", script, "copied JAR, spaces, Cyrillic, outdated JAVA_HOME, damaged asset, no listener")


if __name__ == "__main__":
    main()
