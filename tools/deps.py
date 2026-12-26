"""Pin public libraries for Mac tests. No Android SDK or license installation."""
import hashlib
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
CACHE = Path(os.environ.get("TEMIROBOT_CACHE", ROOT / ".verify/deps")).resolve()
MAVEN = "https://repo.maven.apache.org/maven2/"
FIRST = "e14c2aeb33e84d4ea21697beeea9ac49557be870"
DESKTOP = "opencv-4.10.0-3.jar"

LIBS = {}
for name, checksum in {
    "RobotCore": "9962d23f3c17de03f93ae7509ddab7a92fdccd9acdcf9d7bf9d3de0b5f0ee3eb",
    "Hardware": "aac18059bb25bcd839c2ecd58b1cd3a320a9deec7515ab1182fc0b02b9b19613",
    "FtcCommon": "9a59782b3c1e25d627134b65314a8f5ed1b97e8cc3a711269e86a0d5fbc7da2a",
    "Vision": "96a2a8d0c1071612d1656dcf6e90dafc3863ec1f31a5017152e2f66725a536f4",
}.items():
    LIBS[name+".aar"] = (MAVEN+f"org/firstinspires/ftc/{name}/12.0.0/{name}-12.0.0.aar", checksum)
LIBS.update({
    "opencv.aar": (MAVEN+"org/openftc/opencv-repackaged-bundled-dylibs/4.10.0-A/opencv-repackaged-bundled-dylibs-4.10.0-A.aar",
        "81e8b70373cf56b6d3683fd4c56e4d9e0c75e6ed60c33a3053f1d54393af944f"),
    "android-all.jar": (MAVEN+"org/robolectric/android-all/11-robolectric-6757853/android-all-11-robolectric-6757853.jar",
        "62f577ca49f62f0da5d6a2a839d80ef377054b9ccd14811035593bf351295b31"),
    "junit.jar": (MAVEN+"junit/junit/4.13.2/junit-4.13.2.jar",
        "8e495b634469d64fb8acfa3495a065cbacc8a0fff55ce1e31007be4c16dc57d3"),
    "hamcrest.jar": (MAVEN+"org/hamcrest/hamcrest-core/1.3/hamcrest-core-1.3.jar",
        "66fdef91e9739348df7a096aa384a5685f4e875584cce89386a7a47251c4d8e9"),
    DESKTOP: (MAVEN+"io/github/julienmerconsulting/apertix/opencv/4.10.0-3/opencv-4.10.0-3.jar",
        "61ba0288eeebb8585e35aba3be2e31ab5e4959e1d90e3a58649236dee76d6245")
})
KEY = ROOT/"android/libs/ftc.debug.keystore"
KEY_INFO = (f"https://raw.githubusercontent.com/FIRST-Tech-Challenge/FtcRobotController/{FIRST}/libs/ftc.debug.keystore",
            "a0250b88796e15c18a0cc840e979c7ad9247e0014fe3ef3ca2e1834c7387cc5e")


def digest(path):
    sha = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024*1024), b""):
            sha.update(chunk)
    return sha.hexdigest()


def ensure(path, info, download):
    url, sha = info
    if not path.exists() and download:
        if os.environ.get("TEMIROBOT_OFFLINE") == "1":
            raise FileNotFoundError(f"Offline, нет {path.name}")
        path.parent.mkdir(parents=True, exist_ok=True)
        print("GET", url, flush=True)
        with tempfile.NamedTemporaryFile(dir=path.parent) as tmp:
            subprocess.run(["curl", "--proto", "=https", "-fsSL", "--retry", "2", "--max-time", "300",
                            url, "-o", tmp.name], check=True)
            if digest(Path(tmp.name)) != sha:
                raise ValueError("SHA256 mismatch "+path.name)
            os.link(tmp.name, path)  # refuses to overwrite a concurrent file
    if not path.is_file():
        raise FileNotFoundError(f"Нет {path.name}. Сначала ./tools/verify.sh prepare")
    if digest(path) != sha:
        raise ValueError(f"Неверная SHA-256 {path.name}. Существующий файл не изменён.")
    print("SHA256 PASS", path.name, sha)
    return path


def classpath(out):
    result = []
    for name, info in LIBS.items():
        if name == DESKTOP:
            continue
        src = ensure(CACHE/name, info, False)
        if name.endswith(".aar"):
            target = out/(src.stem+".jar")
            with zipfile.ZipFile(src) as archive:
                target.write_bytes(archive.read("classes.jar"))
            src = target
        result.append(str(src))
    return os.pathsep.join(result)


def prepare_android():
    """Only the FIRST public debug signing fixture. No desktop-test libraries."""
    return ensure(KEY, KEY_INFO, True)


def prepare():
    if sys.version_info[:2] != (3, 11):
        raise RuntimeError("Для фиксации пакетов используйте Python 3.11")
    for name, info in LIBS.items():
        ensure(CACHE/name, info, True)
    prepare_android()
    venv = ROOT/".venv"
    python = venv/"bin/python"
    if not python.exists():
        if venv.exists():
            raise RuntimeError("Неполное окружение .venv, используйте отдельную копию")
        subprocess.run([sys.executable, "-m", "venv", str(venv)], check=True)
    req = ROOT/"tools/vision/requirements.txt"
    pip = [str(python), "-m", "pip", "--disable-pip-version-check", "--no-cache-dir"]
    wheels = ("numpy-2.2.6-*.whl", "opencv_python_headless-4.12.0.88-*.whl")
    if os.environ.get("TEMIROBOT_OFFLINE") != "1" and not all(any(CACHE.glob(name)) for name in wheels):
        subprocess.run(pip+["download", "--only-binary=:all:", "--dest", str(CACHE), "-r", str(req)],check=True)
    subprocess.run(pip+["install", "--no-index", "--find-links", str(CACHE), "-r", str(req)],check=True)
    subprocess.run([str(python), "-c", "import cv2,numpy;print('OpenCV',cv2.__version__,'NumPy',numpy.__version__)"],check=True)
