"""Create a portable training set beside an already verified, clean source ZIP.

The two builds must succeed independently. Never run a device command. Installed
release artifacts are copies. Nothing is linked to the mutable Android build tree.
"""
import argparse
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
from zipfile import ZipFile

TOOLS=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(TOOLS))
sys.path.insert(1,str(TOOLS/'vision'))
from check_release import APK, SIM, ROOT, CHECKS, compare, digest, require
from black_trial import export


def text_report(summary):
    left,right=summary['runs']
    a=summary['apk']
    jar=summary['simulator']
    stages=[f"{key:11} PASS {left['stages_seconds'][key]:8.3f}     PASS {right['stages_seconds'][key]:8.3f}" for key in CHECKS]
    lint=[f"  {key} × {n}" for key,n in sorted(left['lint'].items())]
    return '\n'.join([
        'Temirobot NEXT · проверка выдачи',
        'Ревизия '+summary['revision'],
        '',
        'Учебная версия. Робот и камера не подключались. Физический допуск не подтверждён.',
        'Match остаётся пассивным. За физические проверки и установку отвечает наставник.',
        '',
        'A. Локальный проект. Начало UTC '+left['started_utc'],
        'B. Отдельная чистая распаковка без .git. Начало UTC '+right['started_utc'],
        'Использованы установленные SDK и JDK, общий проверенный кэш зависимостей,',
        'публичная отладочная подпись FIRST и одинаковое время сборки.',
        'Это проверка двух сборок на одном Mac с общей средой.',
        'Установка на пустом ПК без сети не проверялась.',
        f"Значение TEMIROBOT_RELEASE_EPOCH {left['release_epoch']}",
        f"Все файлы исходников в двух каталогах сверены с ZIP. Всего {summary['source_files']}.",
        'APK и JAR побайтно совпали в обоих запусках.',
        '',
        'Этап        A, секунды        B, секунды',
        *stages,
        '',
        f"Android unit, пройдено {sum(left['unit'].values())}.",
        f"Android lint, ошибок 0, предупреждений {sum(left['lint'].values())}.",*lint,
        '',
        f"Приложение {a['package']} · {a['version']} ({a['version_code']})",
        f"minSdk {a['sdk_min']} · targetSdk {a['sdk_target']} · {', '.join(a['abi'])}",
        f"Подпись v2 проверена. Активных OpMode в DEX {len(a['modes'])}. PortCheck отключён.",
        f"В симуляторе подтверждено ресурсов {jar['resources']}.",
        '',
        'SHA-256',
        '  Исходники   '+summary['source_sha256'],
        '  Приложение  '+a['sha256'],
        '  Симулятор   '+jar['sha256'],
        '',
        'Смотрите release.json для времён, имён OpMode и контрольных сумм.',
        'Описание экспериментов и ограничений находится в СТАРТ.html.',
        'Отдельные проверки после сборки записаны в qa/extended.txt.',
        '',
    ])


def content(folder,source,summary):
    rev=summary['revision']
    require([r['git_checkout'] for r in summary['runs']]==[True,False],"Checkout and extracted source are required")
    require(source.name=='Temirobot-NEXT-source-'+rev[:12]+'.zip','Unexpected source ZIP name')
    require(not summary['hardware_checked'] and summary['apk']['signature_v2'],'Unexpected delivery state')
    for top in ('qa','sim','docs','limelight/lab'):
        (folder/top).mkdir(parents=True)
    apk=folder/'Temirobot-NEXT-debug.apk'
    jar=folder/SIM.name
    shutil.copyfile(APK,apk)
    shutil.copyfile(ROOT/SIM,jar)
    require(digest(apk)==summary['apk']['sha256'] and digest(jar)==summary['simulator']['sha256'],
            'Artifact changed during copy')
    with ZipFile(source) as z:
        for e in z.infolist():
            if e.is_dir():
                continue
            name=e.filename
            sub=Path(name)
            if name in ('sim/Start.command','sim/Start.cmd'):
                sub=Path(sub.name)
            elif sub.parts[0]=='sim' and sub.suffix in ('.js','.css','.html','.svg','.woff2'):
                pass
            elif name.startswith('docs/') and sub.suffix in ('.svg','.pdf'):
                pass
            elif name not in ('limelight/black_balls_9.py','limelight/biobuzz.py','limelight/next-config.json',
                              'limelight/Check-FPS.command','limelight/Copy-Script.command'):
                continue
            target=folder/sub
            with target.open('xb') as out:
                out.write(z.read(e))
            if e.external_attr>>16 & 0o111:
                target.chmod(0o755)
    export(folder/'limelight/lab/BB9.6D-LAB.py')
    subprocess.run(['node',str(TOOLS/'kit/make_guide.cjs'),rev,str(folder/'СТАРТ.html')],check=True,cwd=ROOT)
    (folder/'qa/release.json').write_text(json.dumps(summary,ensure_ascii=False,indent=2,allow_nan=False)+'\n',
                                          encoding='utf-8',newline='\n')
    # Local plain text has no HTTP charset. Preserve Cyrillic in browsers and Windows editors.
    (folder/'qa/verification.txt').write_text(text_report(summary),encoding='utf-8-sig',newline='\n')
    return sorted(f.relative_to(folder) for f in folder.rglob('*') if f.is_file())


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('zip',type=Path)
    parser.add_argument('--against',type=Path,required=True)
    args=parser.parse_args()
    source=args.zip.resolve(strict=True)
    output=source.parent
    report=compare(source,args.against)
    with tempfile.TemporaryDirectory(dir=output.parent,prefix='kit-stage-') as stage:
        folder=Path(stage)
        entries=content(folder,source,report)
        for name in entries:
            dest=output/name
            require(dest.resolve()==dest,'Unexpected link '+str(name))
            if dest.exists():
                require(dest.is_file() and digest(dest)==digest(folder/name),'Will not overwrite '+str(name))
        for name in entries:
            dest=output/name
            dest.parent.mkdir(parents=True,exist_ok=True)
            if not dest.exists():
                os.link(folder/name,dest)
        print('Portable files checked',len(entries),report['revision'][:12])
    print('Next: finish additional tests, add qa/extended.txt and run tools/kit/seal.py')


if __name__=='__main__':
    main()
