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
