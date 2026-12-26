"""Offline checks. No USB, network, or SDK required."""
import contextlib
import io
from pathlib import Path
import runpy
import unittest
from unittest.mock import patch

monitor = runpy.run_path(str(Path(__file__).resolve().parents[2]/'limelight/Check-FPS.command'))
packet = monitor['packet']


def sample(n, padding=0):
    return dict(pID=9, ts=n, v=1, tl=2.5,
                PythonOut=[7301, n, -.4, .5, .12, .4, .5, .22]+[0]*padding)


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

    def simulate(self, slot=9, frozen=False, connected=True):
        n = 0
        def get(local, path):
            nonlocal n
            self.assertEqual(local, 'fixture')
            if path == '/status':
                return dict(hwType=7, fps=81, pipelineIndex=slot)
            self.assertEqual(path, '/results')
            n += 1
            return {'Results': sample(1 if frozen else n, 24)}

        out = io.StringIO()
        main = monitor['main']
        with patch.dict(main.__globals__, usb=lambda: 'fixture' if connected else None, get=get), \
                patch('time.sleep'), contextlib.redirect_stdout(out):
            result = main()
        return result, out.getvalue()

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
