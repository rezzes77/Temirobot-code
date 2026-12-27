"""Offline checks. No USB, network, or SDK required."""
import contextlib
import io
import json
from tempfile import TemporaryDirectory
from pathlib import Path
import runpy
import unittest
from unittest.mock import patch

monitor = runpy.run_path(str(Path(__file__).resolve().parents[2]/'limelight/Check-FPS.command'))
packet = monitor['packet']


def sample(n, padding=0):
    return dict(pID=9, ts=n, v=1, tl=2.5,
                PythonOut=[7301, n, -.4, .5, .12, .4, .5, .22]+[0]*padding)


def extended(seq, count=3, valid=0):
    angles = [11.64, 1.04] if count else [0, 0]
    targets = [k for i in range(count) for k in (-.4+.1*i, .5, .04)]
    return dict(pID=0, ts=seq, v=valid, tl=2.5,
                PythonOut=[7401, seq, count, 960, 720, 1]+angles+targets+[0]*(24-len(targets)))


class MonitorTest(unittest.TestCase):
    def test_packet(self):
        for padding in (0, 24):
            stamp, balls = packet(sample(2, padding), None)
            self.assertEqual(len(balls), 2)
            self.assertIsNone(packet(sample(2), stamp))
            self.assertIsNone(packet(sample(1), stamp))
        self.assertIsNotNone(packet(sample(1), (.1, 1000000)))
        empty = dict(sample(2), v=0, PythonOut=[7301, 2]+[0]*6)
        self.assertEqual(packet(empty, None)[1], [])
        for change in [dict(v=0), dict(ts=None), dict(pID=0), dict(PythonOut=[7301, 1]),
                       dict(PythonOut=[7301, 1, float('nan'), .5, .2, 0, 0, 0])]:
            self.assertIsNone(packet(dict(sample(2), **change), None))

    def test_extended(self):
        for count in range(9):
            for valid in (0, 1):
                frame = extended(2, count, valid)
                self.assertIsNone(packet(frame, None))
                stamp, balls = packet(frame, None, 0)
                self.assertEqual(len(balls), count)
                self.assertIsNone(packet(frame, stamp, 0))
        frame = extended(3)
        frame['PythonOut'][4:8] = [540, 0, 0, 0]
        self.assertIn('углы недоступны', packet(frame, None, 0)[1][0])
        frame['PythonOut'][6] = 1
        self.assertIsNone(packet(frame, None, 0))
        self.assertIsNone(packet(dict(extended(2), v=None), None, 0))
        self.assertIsNone(packet(dict(extended(2), PythonOut=extended(2)['PythonOut'][:8]), None, 0))
        for i, v in ((0, 7400), (1, 1.1), (2, 2), (2, 4), (2, 3.2), (2, 9),
                     (3, 4097), (4, 0), (5, 0), (6, 34), (7, -40), (8, 1.1),
                     (9, 0), (10, .51), (12, float('nan')), (31, .1)):
            bad = extended(3)
            bad['PythonOut'][i] = v
            self.assertIsNone(packet(bad, None, 0), (i, v))
        bad = extended(3, 0)
        bad['PythonOut'][7] = .1
        self.assertIsNone(packet(bad, None, 0))

    def simulate(self, slot=9, frozen=False, connected=True, argv=(), supplier=None):
        n = 0
        def get(local, path):
            nonlocal n
            self.assertEqual(local, 'fixture')
            if path == '/status':
                return dict(hwType=7, fps=81, pipelineIndex=slot)
            self.assertEqual(path, '/results')
            n += 1
            seq = 1 if frozen else n
            return {'Results': supplier(seq) if supplier else sample(seq, 24)}

        out = io.StringIO()
        main = monitor['main']
        with patch.dict(main.__globals__, usb=lambda: 'fixture' if connected else None, get=get), \
                patch('time.sleep'), contextlib.redirect_stdout(out):
            result = main(argv)
        return result, out.getvalue()

    def test_extended_summary(self):
        args = ('--slot', '0')
        result, text = self.simulate(slot=0, argv=args, supplier=extended)
        self.assertEqual(result, 0)
        for part in ('Слот 0', 'шаров 3', 'yaw +11.64°', 'pitch +1.04°', '#3',
                     'SDK v=0', 'движение запрещено', '7401 обновляются'):
            self.assertIn(part, text)
        self.assertEqual(self.simulate(slot=9, argv=args, supplier=extended)[0], 3)
        result, text = self.simulate(slot=0, argv=args, frozen=True, supplier=extended)
        self.assertEqual(result, 4)
        self.assertNotIn('шаров 3', text)

    def test_record(self):
        def live(n):
            return dict(extended(n), cl=12.0, not_part_of_log='do not export')
        with TemporaryDirectory() as work:
            file=Path(work)/'Серия 1.jsonl'
            args=('--slot','0','--record',str(file))
            result,_=self.simulate(slot=0,argv=args,supplier=live)
            self.assertEqual(result,0)
            text=file.read_text()
            self.assertNotIn('not_part_of_log',text)
            self.assertNotIn('do not export',text)
            events=list(map(json.loads,text.splitlines()))
            self.assertEqual(events[0],dict(format='Temirobot BB9.5 1',slot=0,source='monitor'))
            self.assertEqual(events[-1],dict(end='CLOSED',samples=20))
            self.assertEqual(len(events),22)
            for i,row in enumerate(events[1:-1],1):
                self.assertEqual(sorted(row),sorted(['idx','ts','t','fps','pID','v','cl','tl','PythonOut']))
                self.assertEqual(row['idx'],i)
                self.assertEqual(row['PythonOut'][1],i)
                self.assertEqual(row['v'],0)
                self.assertEqual(row['fps'],81)
            self.assertEqual(self.simulate(slot=0,argv=args,supplier=live)[0],5)
            self.assertEqual(file.read_text(),text)
            file.unlink()
            self.assertEqual(self.simulate(slot=0,argv=args,supplier=live,frozen=True)[0],4)
            self.assertEqual(len(file.read_text().splitlines()),22)
            file.unlink()
            self.assertEqual(self.simulate(slot=0,argv=args,supplier=extended)[0],0)
            self.assertEqual(file.read_text().count('"issue":"VALUE"'),20)
            file.unlink()
            self.assertEqual(self.simulate(slot=9,argv=args,supplier=extended)[0],3)
            self.assertEqual(json.loads(file.read_text().splitlines()[-1])['end'],'INTERRUPTED')
            file.unlink()
            self.assertEqual(self.simulate(slot=9,argv=('--record',str(file)))[0],0)
            self.assertEqual(file.read_text().count('"issue":"FORMAT"'),20)


    def test_summary(self):
        result, text = self.simulate()
        self.assertEqual(result, 0)
        for part in ('медиана 81.0', 'медиана 2.50 мс', 'шаров 2', '7301 обновляются'):
            self.assertIn(part, text)
        self.assertEqual(self.simulate(slot=0)[0], 3)
        self.assertEqual(self.simulate(connected=False)[0], 2)
        result, text = self.simulate(frozen=True)
        self.assertEqual(result, 4)
        self.assertNotIn('шаров 2', text)


if __name__ == '__main__':
    unittest.main()
