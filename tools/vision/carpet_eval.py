"""Evaluate an unchanged paired blue-floor challenge. No hardware or photo inputs."""
import argparse
from collections import Counter
import hashlib
import importlib.util
import json
from pathlib import Path
import platform
import sys
import time

import season_eval as ev
import carpet_scenes as scenes

np = ev.np
cv2 = ev.cv2
DEFAULT = ev.ROOT / 'data/vision/carpet_benchmark.json'
OLD = 'bab18806c929fad557406902a2cd14c3c8c6fb0db62117eee423e36e74e1a1fd'
DRAWS = 2000
BOOTSTRAP = 810298
ORDER = 12751


def digest(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def baseline(path):
    if digest(path) != OLD:
        raise ValueError('Expected BB26.2 from revision c591d11')
    spec = importlib.util.spec_from_file_location('legacy_bb262', path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def bootstrap(old, current):
    """Resample sequences, holding each family and the old/new pairs together."""
    generator = np.random.default_rng(BOOTSTRAP)
    totals = np.zeros((DRAWS, 2, 3), dtype=np.int32)
    for kind in scenes.CASES:
        raw = np.stack((old[kind], current[kind]), axis=1)
        assert raw.shape == (scenes.REPLICAS, 2, 3)
        which = generator.integers(0, scenes.REPLICAS, (DRAWS, scenes.REPLICAS))
        totals += raw[which].sum(axis=1, dtype=np.int32)
    tp, fp, fn = totals.transpose(2, 0, 1)
    metrics = {'precisionPoints': 100*tp/(tp+fp), 'recallPoints': 100*tp/(tp+fn),
               'falseDetections': fp, 'misses': fn}
    return {k: np.percentile(x[:, 1]-x[:, 0], [2.5, 97.5]).round(4).tolist() for k,x in metrics.items()}


class Measurements:
    def __init__(self):
        self.stats = ev.Stats()
        self.unflagged = ev.Stats()
        self.cases = {k: ev.Stats() for k in scenes.CASES}
        self.counts = Counter()
        self.series = {k: [] for k in scenes.CASES}

    def append(self, kind, packet, truth, elapsed, first):
        predictions = ev.decode(packet)
        raw = self.cases[kind]
        raw.add(predictions, truth, first=first)
        self.stats.add(predictions, truth, elapsed, first=first)
        if packet[14] & 3:
            self.counts['rejected'] += 1
        if packet[14] & 4:
            self.counts['uncertain'] += 1
        self.unflagged.add(predictions if not packet[14] else [], truth, first=first)
        if first:
            self.series[kind].append([0,0,0])
        vector = self.series[kind][-1]
        hits = len(ev.match(predictions, truth)[0])
        vector[0] += hits
        vector[1] += len(predictions) - hits
        vector[2] += len(truth) - hits

    def report(self):
        full = self.stats.report()
        assert np.array_equal(np.array(list(self.series.values())).sum(axis=(0,1)),
                              [full[k] for k in ('tp','fp','fn')])
        return {'full': full, 'unflaggedOnly': self.unflagged.report(), 'flags': dict(self.counts),
                'perCase': {k: v.report() for k,v in self.cases.items()}, 'series': self.series}


def run(models, split, output):
    samples = {name: Measurements() for name in models}
    order = list(models)
    rng = np.random.default_rng(ORDER)
    for model in models.values():
        model._seq = 0
        model.DRAW = True
    for kind in scenes.CASES:
        for number in range(scenes.REPLICAS):
            for model in models.values():
                model._previous = []
            for j,(image, truth) in enumerate(scenes.sequence(kind, number, split)):
                assert (bool(truth) == (kind not in scenes.NEGATIVE)) and image.shape == (240,320,3)
                rng.shuffle(order)
                for key in order:
                    frame = image.copy()
                    t0 = time.perf_counter_ns()
                    _,_,p = models[key].runPipeline(frame, [])
                    elapsed = time.perf_counter_ns() - t0
                    samples[key].append(kind, p, truth, elapsed, j == 0)
                    if output is not None and key == 'current':
                        output.write(json.dumps(dict(ts=3000+40*p[1], pID=1, cl=4, tl=13,
                            PythonOut=p, v=int(bool(p[2]) and not p[14]), pipelineType='Python',
                            testTruth=truth),
                            separators=(',',':'))+'\n')
    return {k: m.report() for k,m in samples.items()}


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--baseline', type=Path, help='Unmodified limelight/biobuzz.py from c591d11')
    p.add_argument('--save', type=Path)
    p.add_argument('--packets', type=Path)
    p.add_argument('--check', action='store_true')
    p.add_argument('--tune', action='store_true')
    args = p.parse_args()
    if args.check and (args.save or args.tune):
        p.error('Verification cannot replace the reference or use the tuning split.')
    split = scenes.TUNE if args.tune else scenes.TEST
    models = {'current':ev.detector}
    if args.baseline:
        models['old'] = baseline(args.baseline)
    output = args.packets.open('x', encoding='utf-8') if args.packets else None
    try:
        results = run(models, split, output)
    finally:
        if output:
            output.close()
    data = {'seed':split, 'draws':DRAWS, 'bootstrap':BOOTSTRAP, 'order':ORDER,
            'source': digest(ev.detector.__file__), 'generator': digest(scenes.__file__),
            'python':platform.python_version(), 'opencv':cv2.__version__, 'numpy':np.__version__,
            'system':sys.platform+' '+platform.machine(), 'results':results}
    for name,result in results.items():
        print('Blue carpet', name, result['full'], result['flags'], result['unflaggedOnly']['tp'])
    if 'old' in results:
        data['baseline'] = OLD
        data['paired95'] = bootstrap(results['old']['series'], results['current']['series'])
        print('Paired 95%', data['paired95'])
    if args.save:
        args.save.write_text(json.dumps(data, sort_keys=True, ensure_ascii=False, separators=(',',':'),
                                        allow_nan=False)+'\n', encoding='utf-8')
    if args.check:
        expected = json.loads(DEFAULT.read_text(encoding='utf-8'))
        for key in ('seed','generator','source','bootstrap','draws','order'):
            assert expected[key] == data[key],key
        a,b = expected['results']['old'], expected['results']['current']
        assert expected['baseline']==OLD and expected['paired95']==bootstrap(a['series'],b['series'])
        actual = results['current']
        assert actual['full']['frames']==len(scenes.CASES)*scenes.REPLICAS*scenes.DURATION
        assert actual['full']['tp']+actual['full']['fn']==(len(scenes.CASES)-len(scenes.NEGATIVE))*scenes.REPLICAS*scenes.DURATION
        for k in ('tp','fp','fn','emptyFalseFrames'):
            assert abs(actual['full'][k] - b['full'][k])<=10,k
        assert actual['full']['recall']>a['full']['recall'] and actual['full']['precision']>a['full']['precision']
        assert a['unflaggedOnly']['tp']<actual['unflaggedOnly']['tp']<=actual['full']['tp']
        if 'old' in results:
            for k in ('tp','fp','fn','emptyFalseFrames'):
                assert abs(results['old']['full'][k] - a['full'][k])<=10,k
            assert min(data['paired95'][k][0] for k in ('precisionPoints','recallPoints'))>0
            assert max(data['paired95'][k][1] for k in ('falseDetections','misses'))<0
        print('BlueCarpet PASS',actual['full']['frames'],'frames',len(scenes.CASES)*scenes.REPLICAS,'sequences')


if __name__=='__main__':
    main()
