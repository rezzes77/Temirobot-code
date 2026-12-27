"""Release mechanics on a tiny, explicitly synthetic tree. No APK build or hardware."""
from contextlib import redirect_stdout
from io import StringIO
import json
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile
from unittest import TestCase,main
import seal
from build_kit import text_report,export,CHECKS


class TrainingKit(TestCase):
    def setUp(self):
        folder=TemporaryDirectory(prefix='temirobot-kit-')
        self.addCleanup(folder.cleanup)
        self.root=root=Path(folder.name).resolve()/'Тренировка NEXT'
        root.mkdir()
        self.rev=rev='1'*40
        for name in seal.FIXED:
            dest=root/name
            dest.parent.mkdir(exist_ok=True,parents=True)
            if name.endswith('/BB9.6D-LAB.py'):
                with redirect_stdout(StringIO()):
                    export(dest)
            else:
                dest.write_text('Demo '+name,encoding='utf-8')
        (root/'Start.command').chmod(0o755)
        (root/'sim').mkdir()
        (root/'sim/index.html').write_text('<title>test</title>')
        self.source=source=root/('Temirobot-NEXT-source-'+rev[:12]+'.zip')
        with ZipFile(source,'x') as z:
            z.comment=rev.encode('ascii')
            z.write(root/'sim/index.html','sim/index.html')
            z.write(root/'Start.command','sim/Start.command')
            z.write(root/'Start.cmd','sim/Start.cmd')
        run=dict(release_epoch=1780000000,stages_seconds=dict.fromkeys(CHECKS,1.5),
                 unit={'UnitTest':10},lint={'unused':2},started_utc='2026-01-01')
        record=dict(revision=rev,hardware_checked=False,runs=[run,run],source_sha256=seal.sha(source),
                    apk={'sha256':seal.sha(root/'Temirobot-NEXT-debug.apk'),'package':'test.fixture','version':'0',
                         'version_code':1,'sdk_min':24,'sdk_target':28,'abi':['test'],'modes':[]},
                    simulator={'sha256':seal.sha(root/'Temirobot-Simulator.jar'),'resources':1},source_files=3)
        (root/'qa/release.json').write_text(json.dumps(record))
        (root/'qa/verification.txt').write_text(text_report(record),encoding='utf-8')
        self.out=root.parent/('Temirobot-Training-'+rev[:12]+'.zip')

    def build(self,verify=False):
        with redirect_stdout(StringIO()):
            seal.build(self.root,verify)

    def test_portable(self):
        for name in ['user.txt','rollback.bundle','.DS_Store','private.jsonl','sim/extra.js','qa/old.txt']:
            (self.root/name).write_text('MUST_NOT_EXPORT')
        self.build()
        self.build(True)
        self.build()
        with ZipFile(self.out) as result:
            self.assertIsNone(result.testzip())
            self.assertEqual(len(result.namelist()),len(seal.FIXED)+3)
            for name in result.namelist():
                self.assertNotIn(b'MUST_NOT_EXPORT',result.read(name))
            self.assertIn('Temirobot-NEXT/СТАРТ.html',result.namelist())
        self.assertNotIn('user.txt',(self.root/'SHA256SUMS').read_text())
        self.assertEqual((self.root/'user.txt').read_text(),'MUST_NOT_EXPORT')

    def test_no_substitution(self):
        for name in ('Temirobot-NEXT-debug.apk','Temirobot-Simulator.jar','limelight/lab/BB9.6D-LAB.py',
                     'sim/index.html','Start.command','Start.cmd',self.source.name):
            f=self.root/name
            old=f.read_bytes()
            f.write_bytes(old+b'x')
            with self.assertRaises(ValueError):
                self.build()
            self.assertFalse(self.out.exists())
            f.write_bytes(old)

    def test_existing_checksum(self):
        file=self.root/'SHA256SUMS'
        file.write_text('Do not replace')
        with self.assertRaises(ValueError):
            self.build()
        self.assertEqual(file.read_text(),'Do not replace')

    def test_executable(self):
        (self.root/'Start.command').chmod(0o644)
        with self.assertRaises(ValueError):
            self.build()

    def test_changed_after_packing(self):
        self.build()
        (self.root/'qa/extended.txt').write_text('Changed')
        with self.assertRaises(ValueError):
            self.build(True)

    def test_reject_local_reference(self):
        (self.root/'qa/extended.txt').write_text('/'+'Users/'+ 'fixture')
        with self.assertRaises(ValueError):
            self.build()

    def test_changed_sidecar(self):
        self.build()
        self.out.with_suffix('.zip.sha256').write_text('mismatch')
        with self.assertRaises(ValueError):
            self.build(True)


if __name__=='__main__':
    main()
