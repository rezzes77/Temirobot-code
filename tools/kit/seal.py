"""Build and verify one transferable training archive using only the reviewed allowlist.

Never put the local Git bundle, raw device journals, downloaded dependencies, private files
or temporary folders in it. No existing file is overwritten. Python 3.11+, standard library.
"""
import argparse
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import re
import stat
import tempfile
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED, ZIP_STORED

PREFIX='Temirobot-NEXT/'
FIXED=('СТАРТ.html','Temirobot-NEXT-debug.apk','Temirobot-Simulator.jar',
       'Start.command','Start.cmd','qa/release.json','qa/verification.txt',
       'qa/extended.txt','qa/durability.txt','limelight/lab/BB9.6D-LAB.py')
EXPECTED_LAB='dfbc78dd8fff1460e94b7836c6f30670b98093bb5f7a4c7ed471bcbd9818d572'


def check(ok,label):
    if not ok:
        raise ValueError(label)


def sha(path):
    with path.open('rb') as f:
        return hashlib.file_digest(f,'sha256').hexdigest()


def entries(root):
    report=json.loads((root/'qa/release.json').read_text(encoding='utf-8'))
    rev=report['revision']
    check(re.fullmatch('[a-f0-9]{40}',rev),'Commit identifier')
    short=rev[:12]
    zip_name='Temirobot-NEXT-source-'+short+'.zip'
    expected={zip_name:report['source_sha256'],'Temirobot-NEXT-debug.apk':report['apk']['sha256'],
              'Temirobot-Simulator.jar':report['simulator']['sha256'],'limelight/lab/BB9.6D-LAB.py':EXPECTED_LAB}
    check(report['hardware_checked'] is False and len(report['runs'])==2,'Run metadata')
    for name,digest in expected.items():
        check(sha(root/name)==digest,'Wrong digest for '+name)
    names=set(FIXED)|{zip_name}
    with ZipFile(root/zip_name) as z:
        check(z.comment.decode('ascii')==rev and z.testzip() is None,'Bad source ZIP')
        for entry in z.infolist():
            file=entry.filename
            if entry.is_dir():
                continue
            if file in ('sim/Start.command','sim/Start.cmd'):
                name=Path(file).name
            elif (re.fullmatch(r'sim/[a-zA-Z0-9._-]+\.(js|css|svg|html|woff2)',file)
                  or re.fullmatch(r'docs/[a-zA-Z0-9._-]+\.(svg|pdf)',file)
                  or file in ('limelight/black_balls_9.py','limelight/biobuzz.py','limelight/next-config.json',
                                'limelight/Check-FPS.command','limelight/Copy-Script.command')):
                name=file
            else:
                continue
            check((root/name).read_bytes()==z.read(entry),'Differs from the source '+name)
            names.add(name)
    for name in names:
        f=root/name
        check(f.is_file() and f==f.resolve() and f.stat().st_size>0,'File missing, empty or symlink '+name)
        if name.endswith('.command'):
            check(f.stat().st_mode&stat.S_IXUSR,'Not executable '+name)
        if name.endswith(('.txt','.html','.json')):
            data=f.read_bytes()
            check(b'/'+b'Users/' not in data and b'/private/'+b'var/folders' not in data,'Found local path '+name)
    return short,report['runs'][0]['release_epoch'],sorted(names)


def check_archive(file,root,names):
    with ZipFile(file) as z:
        check(z.namelist()==[PREFIX+n for n in names],'File list or order')
        for name in names:
            entry=z.getinfo(PREFIX+name)
            check(stat.S_ISREG(entry.external_attr>>16) and bool(entry.external_attr>>16 & 0o111)==name.endswith('.command'),
                  'Wrong mode '+name)
            with z.open(entry) as f:
                check(hashlib.file_digest(f,'sha256').hexdigest()==sha(root/name),'Archive mismatch '+name)
    return sha(file)


def once(path,blob):
    if path.exists():
        check(path.is_file() and path==path.resolve() and path.read_bytes()==blob,'Will not overwrite '+path.name)
    else:
        with path.open('xb') as file:
            file.write(blob)


def build(root,verify=False):
    short,epoch,names=entries(root)
    timestamp=datetime.fromtimestamp(epoch,timezone.utc).timetuple()[:6]
    manifest=''.join(sha(root/name)+'  '+name+'\n' for name in names).encode('utf-8')
    sums=root/'SHA256SUMS'
    if not verify:
        once(sums,manifest)
    check(sums.resolve()==sums and sums.read_bytes()==manifest,'Wrong SHA256SUMS')
    names.append(sums.name)
    dest=root.parent/('Temirobot-Training-'+short+'.zip')
    check(dest.resolve()==dest,'Archive name')
    if not dest.exists() and not verify:
        with tempfile.TemporaryDirectory(dir=root.parent,prefix='portable-') as tmp:
            file=Path(tmp)/dest.name
            with ZipFile(file,'x') as z:
                for name in names:
                    item=ZipInfo(PREFIX+name,timestamp)
                    item.create_system=3
                    item.external_attr=(stat.S_IFREG|(0o755 if name.endswith('.command') else 0o644))<<16
                    item.compress_type=ZIP_STORED if name.endswith(('.apk','.zip','.pdf','.jar')) else ZIP_DEFLATED
                    with z.open(item,'w') as dst,(root/name).open('rb') as src:
                        for chunk in iter(lambda:src.read(512*1024),b''):
                            dst.write(chunk)
            check_archive(file,root,names)
            os.link(file,dest)
    digest=check_archive(dest,root,names)
    sidecar=dest.with_suffix('.zip.sha256')
    value=(digest+'  '+dest.name+'\n').encode('ascii')
    if not verify:
        once(sidecar,value)
    check(sidecar.resolve()==sidecar and sidecar.read_bytes()==value,'Package SHA')
    print('Training package PASS',dest.name,len(names),'files',dest.stat().st_size,'bytes SHA256',digest)


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('folder',type=Path)
    p.add_argument('--verify',action='store_true')
    args=p.parse_args()
    build(args.folder.resolve(strict=True),args.verify)
