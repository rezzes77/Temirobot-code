"""No network. Selected score and corruption checks run in the extracted kit too."""
import csv
import gzip
import os
import tempfile
import unittest
from dataclasses import replace
from pathlib import Path

import analyze
import prepare


class Snapshot(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.folder = Path(os.getenv('TEMIROBOT_SEASON_TEST',prepare.SNAPSHOT))
        cls.matches, cls.events, cls.source = analyze.load(cls.folder)

    def test_counts(self):
        n = self.source['counts']
        self.assertEqual(n['matches'],len(self.matches))
        self.assertEqual(n['scheduled'],len(self.matches)+n.get('unplayed_or_unscored',0)+n.get('invalid',0))
        self.assertEqual(len(self.events),n['cached_events'])
        self.assertTrue(all(e['type'] in prepare.TYPES for e in self.events.values()))
        for r,b in self.matches:
            self.assertEqual(r.total,r.auto+r.tele+5*b.minor+20*b.major)
            self.assertEqual(b.total,b.auto+b.tele+5*r.minor+20*r.major)
            for v in (r,b):
                self.assertEqual(v.mobility+20*v.tips+2*v.cell+v.garden+v.flower,v.net)
                self.assertEqual(v.bonus,int(v.mobility>=16)+int(v.tips>=4)+int(v.tips>=7))

    def test_csv(self):
        with gzip.open(self.folder/'scores.csv.gz','rt') as f:
            source = csv.reader(f)
            self.assertEqual(next(source),prepare.FIELDS)
            rows = [[v if j in (0,2,4,18) else int(v) for j,v in enumerate(line)]
                    for line in source if line[0] in ('KZAKQ1','KZSEQ1')]
        verification = prepare.crosscheck(rows)
        self.assertEqual(verification,self.source['checks'])
        self.assertEqual(sum(v['compared'] for v in verification.values()),146)
        self.assertTrue(all(not v['mismatch'] for v in verification.values()))

    def test_eligibility(self):
        r,b = self.matches[0]
        r=replace(r,level='Quals',total=100,dq=1,surrogate=0,swarm=1,p1=1,p2=1)
        b=replace(b,level='Quals',total=99,dq=0,surrogate=2,swarm=1,p1=0,p2=0)
        t=analyze.rankings([(r,b)])
        self.assertEqual(t[r.event,r.team1],(1,0,0,0,0))
        self.assertEqual(t[r.event,r.team2][1],6)
        self.assertEqual(t[b.event,b.team1][1],1)
        self.assertNotIn((b.event,b.team2),t)
        with self.assertRaises(ValueError):
            analyze.points(replace(r,level='DoubleElim'),b)

    def test_regions(self):
        kz,_,_=analyze.load(self.folder,region='KZ')
        v=analyze.study(kz)
        self.assertEqual(v['games'],303)
        self.assertEqual(v['qual']['rp']['parkEssential'],190)
        self.assertEqual(v['playoff']['rp'],{})
        self.assertEqual(sum(v['qual']['rp']['counts']),v['qual']['alliances'])
        self.assertEqual(analyze.clustered_mean(kz,12,20),analyze.clustered_mean(kz,12,20))
        with self.assertRaises(ValueError):
            analyze.load(self.folder,event='NO_EVENT')
        a,_,_=analyze.load(self.folder,event='KZAKQ1')
        self.assertEqual(len(a),47)
        self.assertIsNone(analyze.clustered_mean(a))

    def test_integrity(self):
        with tempfile.TemporaryDirectory() as d:
            root=Path(d)
            (root/'source.json').write_bytes((self.folder/'source.json').read_bytes())
            (root/'events.csv').write_bytes(b'broken')
            with self.assertRaisesRegex(ValueError,'checksum'):
                analyze.load(root)
        for bad in (-1,True,1.2,None,'5'):
            with self.assertRaises(ValueError):
                prepare.number(bad)
        self.assertEqual(prepare.flower_score('PRBP///','R'),5)
        self.assertEqual(prepare.flower_score('PRBP///','B'),8)
        self.assertEqual(prepare.flower_score('PRBP///','R',True),8)

    def test_minimal_projection(self):
        red,blue=self.matches[0]
        only=[(red,blue)]
        s=analyze.study(only)
        self.assertEqual(s['games'],1)
        self.assertEqual(s['pairStability']['top']['three'],0)
        self.assertEqual(analyze.quantile([1,4,6,8],.5),5)
        self.assertIsNone(analyze.quantile([],0))

    def test_separate_supplement(self):
        ms,events,source=analyze.load(prepare.ROOT/'data'/'nonadvancement')
        self.assertFalse(set(events).intersection(self.events))
        self.assertEqual(len(ms),2142)
        self.assertTrue(all(e['type']=='NonAdvancement' for e in events.values()))
        counts=source['counts']
        self.assertEqual(counts['invalid'],4)
        self.assertEqual(len(ms)+counts['invalid']+counts['unplayed_or_unscored'],counts['scheduled'])


if __name__=='__main__':
    unittest.main()
