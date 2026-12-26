"""Independent Kabsch check of browser Horn solutions and the production Java mount.
No downloads, no sensor input. All coordinates in cm.
"""
import json
import subprocess
from pathlib import Path
import sys
import numpy as np

ROOT = Path(__file__).resolve().parents[2]
RNG = np.random.default_rng(671209)
JS = """
const {mount}=require('./tools/vision/mount_report.cjs');
const data=JSON.parse(require('fs').readFileSync(0,'utf8'));
for(const [camera,body] of data) {
    const model=mount.solve(camera.map((p,i)=>({camera_cm:p,body_cm:body[i]})));
    console.log(JSON.stringify(model));
}
"""


def reference(camera, body):
    p = camera[:, [2, 0, 1]] * [1, -1, -1]
    a, b = p.mean(axis=0), body.mean(axis=0)
    u, _, vt = np.linalg.svd((p - a).T @ (body - b))
    d = np.diag([1, 1, np.linalg.det(vt.T @ u.T)])
    r = vt.T @ d @ u.T
    return r, b - r @ a


def fixture(index):
    # Arbitrary rotations including exact half turns, plus bias and anisotropic noise.
    n = int(RNG.integers(8, 23))
    p = RNG.uniform([-70, -55, 80], [75, 60, 320], size=(n, 3))
    a = RNG.uniform(-np.pi, np.pi, size=3)
    a[1] *= .475
    if index < 4:
        a[:] = 0
        if index:
            a[1] = np.pi / 4 if index == 2 else 0
            a[index - 1] = np.pi if index != 2 else np.pi / 4
    x, y, z = a
    c, s = np.cos, np.sin
    rx = [[1, 0, 0], [0, c(x), -s(x)], [0, s(x), c(x)]]
    ry = [[c(y), 0, s(y)], [0, 1, 0], [-s(y), 0, c(y)]]
    rz = [[c(z), -s(z), 0], [s(z), c(z), 0], [0, 0, 1]]
    rotation = np.array(rz) @ ry @ rx
    t = RNG.uniform([-30, -30, 17], [30, 30, 75])
    target = (p[:, [2, 0, 1]] * [1, -1, -1]) @ rotation.T + t
    if index > 3 and index % 3:
        target += RNG.normal(0, [.5, .8, 1.6], size=(n, 3))
    return p, target


def main(classes):
    cases = [fixture(i) for i in range(768)]
    inputs = json.dumps([(a.tolist(), b.tolist()) for a, b in cases], allow_nan=False)
    js = subprocess.check_output(["node", "--max-old-space-size=64", "-e", JS], input=inputs,
                                 cwd=ROOT, text=True)
    models = list(map(json.loads, js.splitlines()))
    lines = []
    worst = 0
    for (camera, target), fit in zip(cases, models, strict=True):
        r, t = reference(camera, target)
        err = max(abs(r - fit["rotation"]).max(), abs(t - fit["translation_cm"]).max())
        worst = max(worst, err)
        if not err < 1e-8:
            raise ValueError("Horn/SVD disagreement", err)
        predicted = (camera[:, [2, 0, 1]] * [1, -1, -1]) @ r.T + t
        for point, expect in zip(camera, predicted, strict=True):
            row = [*fit["translation_cm"], *fit["angles_deg"], *point, *expect]
            lines.append(" ".join(map(str, row)))
    subprocess.run(["java", "-Xmx40m", "-ea", "-cp", classes, "tests.MountOracle"],
                   input="\n".join(lines)+"\n", cwd=ROOT, text=True, check=True)
    print("Mount SVD PASS", len(cases), "fits, seed=671209, largest element difference", worst)


if __name__ == "__main__":
    main(sys.argv[1])
