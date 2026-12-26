"""Publish compact summaries and an SVG from frozen facts. No server or plotting dependencies."""
import argparse
import html
import json
from pathlib import Path
from analyze import load, study
from prepare import ROOT, SNAPSHOT


def fmt(v):
    return '—' if v is None else f'{v:,.1f}'.replace(',',' ').replace('.',',')


def graphics(results, through):
    text = ['<svg xmlns="http://www.w3.org/2000/svg" width="1080" height="654" viewBox="0 0 1080 654" role="img">',
            '<title>Очки альянса и вклад каждого компонента BIOBUZZ</title>',
            '<rect width="1080" height="654" rx="22" fill="#101b24"/>',
            '<g font-family="Arial, sans-serif" fill="#f1f6f8">']
    def label(x,y,s,size=17,color='#f4f7f6',anchor='start',bold=False):
        text.append(f'<text x="{x}" y="{y}" fill="{color}" font-size="{size}" font-weight="{700 if bold else 400}" '
                    f'text-anchor="{anchor}">{html.escape(s)}</text>')
    def bar(x,y,w,h,c):
        text.append(f'<rect x="{x:.1f}" y="{y:.1f}" width="{max(w,0):.1f}" height="{max(h,0):.1f}" fill="{c}" rx="2"/>')
    teal, gold, muted = '#59ddca','#ffd17a','#acbec9'
    label(42,49,'BIOBUZZ    /    очки за матч',26,bold=True)
    for i,(stage,c,name) in enumerate([('qual',teal,'Квалификация'),('playoff',gold,'Плей-офф')]):
        n=results[stage]['matches']
        x=557+i*270
        bar(x,37,14,14,c)
        label(x+23,50,f'{name}  ·  {n}',17,c)
    label(42,95,'Доля результатов альянсов, включая штрафные очки соперника',18)
    hist=[[100*v/results[key]['alliances'] for v in results[key]['histogram']] for key in ('qual','playoff')]
    ymax=max(max(v) for v in hist)
    scale=150/ymax
    for i in range(13):
        x=65+76*i
        label(x+18,312,str(i*25)+('+' if i==12 else ''),14,muted,'middle')
        for j,c in enumerate([teal,gold]):
            h=hist[j][i]*scale
            bar(x+j*20,288-h,18,h,c)
            if h>=40:
                label(x+6+27*j,281-h,str(round(hist[j][i]))+'%',12,c,'middle',True)
    bar(42,288,996,1,'#7595a5')
    label(42,341,'Нижняя граница интервала в 25 очков. Последняя группа открыта справа.',15,muted)
    label(42,395,'Средний вклад в собственные очки без штрафов',19,bold=True)
    items=[('autoHive','TIP в AUTO'),('teleHive','TIP в TeleOp'),('cell','Остаток в CELL'),('flower','FLOWER'),
           ('leave','LEAVE'),('autoPark','PARK в AUTO'),('park','PARK в TeleOp'),('garden','GARDEN')]
    peak=max(results[key]['components'][k] for key in ['qual','playoff'] for k,_ in items)
    for i,(k,name) in enumerate(items):
        x=42+(i//4)*507
        y=423+(i%4)*46
        label(x,y+18,name,16)
        for j,(key,c) in enumerate([('qual',teal),('playoff',gold)]):
            v=results[key]['components'][k]; w=255*v/peak
            bar(x+165,y+j*15,w,9,c)
            label(x+172+w,y+9+j*15,fmt(v),13,c)
    label(42,632,'Источник   FIRST FTC Events через FTCScout    /    '+str(results['games'])+' матчей    /    срез '+through,14,muted)
    return '\n'.join(text+['</g></svg>'])+'\n'


def render(matches,events,source):
    groups={'all':matches, 'KZ':[m for m in matches if events[m[0].event]['region']=='KZ'],
            'KZAKQ1':[m for m in matches if m[0].event=='KZAKQ1'],
            'KZSEQ1':[m for m in matches if m[0].event=='KZSEQ1'],
            'UZ':[m for m in matches if events[m[0].event]['region']=='UZ']}
    data={name:study(ms,name=='all') for name,ms in groups.items() if ms}
    data['through']=source['through']
    return {'sim/season.js':'window.TEMIROBOT_SEASON=' + json.dumps(data,separators=(',',':'),allow_nan=False)+';\n',
            'docs/season.svg':graphics(data['all'],source['through'])}


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--data',type=Path,default=SNAPSHOT)
    p.add_argument('--dest',type=Path,default=ROOT)
    p.add_argument('--check',action='store_true')
    args=p.parse_args()
    for name,content in render(*load(args.data)).items():
        f=args.dest/name
        if args.check:
            if f.read_text(encoding='utf-8')!=content:
                raise SystemExit('Update '+name)
        else:
            f.parent.mkdir(parents=True,exist_ok=True)
            f.write_text(content,encoding='utf-8')
        print(name,len(content))
