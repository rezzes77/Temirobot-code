"""Generate an offline illustration of one run and the five-method summary."""
import argparse
import csv
from html import escape
import json
from pathlib import Path

ROOT=Path(__file__).resolve().parents[1]
LABELS={
    'TIME_ONLY':('Расчёт по времени','#ffb370'),
    'ENCODERS':('Энкодеры','#ea889f'),
    'FUSED':('Энкодеры + IMU','#8fbaff'),
    'LATE_AS_NOW':('Без поправки времени','#c4a4ff'),
    'REWIND':('С поправкой времени','#59ddca'),
}


def data():
    folder=ROOT/'data/navigation'
    result=[]
    with (folder/'bench.csv').open(encoding='utf-8',newline='') as file:
        for row in csv.DictReader(file):
            label,color=LABELS[row['method']]
            result.append(dict(method=row['method'],label=label,color=color,
                rms=float(row['rms_cm']),p95=float(row['p95_cm']),cpu=float(row['cpu_ns'])))
            assert int(row['runs'])==144 and int(row['samples'])==144*1499
    assert list(LABELS)==[v['method'] for v in result]
    with (folder/'path.csv').open(encoding='utf-8',newline='') as file:
        trajectory=[]
        for i,row in enumerate(csv.DictReader(file)):
            assert int(row['ms'])==100*i
            trajectory.append([int(row['ms']),float(row['x']),float(row['y']),float(row['theta']),
                              *(float(row[k+'_'+axis]) for k in LABELS for axis in 'xy')])
    assert len(trajectory)==300
    return result,trajectory


def svg(result,trajectory):
    layers=['<svg xmlns="http://www.w3.org/2000/svg" width="1080" height="564" viewBox="0 0 1080 564" role="img">',
            '<title>Условный маршрут и ошибка положения для пяти методов</title>',
            '<rect width="1080" height="564" rx="20" fill="#101b24"/>',
            '<g font-family="Arial,sans-serif" fill="#f1f6f8">']
    def text(x,y,label,size=16,color='#f1f6f8',anchor='start'):
        layers.append(f'<text x="{x}" y="{y}" font-size="{size}" text-anchor="{anchor}" fill="{color}">{escape(label)}</text>')
    def line(x,y,x1,y1,color='#2a3a46',width=1):
        layers.append(f'<path d="M{x} {y}L{x1} {y1}" fill="none" stroke="{color}" stroke-width="{width}"/>')
    muted='#acbec9'
    def tx(x): return 60+(x-60)*1.85
    def ty(y): return 484-(y-60)*1.85
    text(34,47,'Навигация на виртуальном стенде',28)
    text(34,79,'Один маршрут · seed 411306',17,muted)
    for v in range(60,261,40):
        line(tx(v),ty(60),tx(v),ty(260))
        line(tx(60),ty(v),tx(260),ty(v))
        text(50,ty(v)+4,str(v),13,muted,'end')
        text(tx(v),508,str(v),13,muted,'middle')
    text(60,104,'Y, см',12,muted)
    text(448,488,'X, см',12,muted)
    def path(ix,color,w,dash='none'):
        pts=' '.join(f'{tx(t[ix]):.1f},{ty(t[ix+1]):.1f}' for t in trajectory)
        layers.append(f'<polyline points="{pts}" fill="none" stroke-width="{w}" stroke="{color}" '
                      f'stroke-dasharray="{dash}" stroke-linejoin="round"/>')
    path(1,'#e2ecf4',6)
    for idx in (0,1,2,3,4):
        path(4+2*idx,result[idx]['color'],2 if idx!=4 else 2.7,('6 3' if idx in (0,3) else 'none'))
    for point,fill in ((trajectory[0],'#fff'),(trajectory[-1],'#59ddca')):
        layers.append(f'<circle cx="{tx(point[1]):.1f}" cy="{ty(point[2]):.1f}" r="5" fill="{fill}" stroke="#101b24"/>')
    line(34,537,57,537,'#e2ecf4',5)
    text(68,542,'Истинный путь модели',15,muted)
    text(510,79,'Ошибка координат на 144 маршрутах',20)
    text(510,119,'Метод',15,muted); text(997,119,'RMSE, см',15,muted,'end')
    for i,item in enumerate(result):
        y=153+i*58
        text(510,y,item['label'],17,item['color'])
        text(997,y,f"{item['rms']:.2f}".replace('.',','),18,'#fff','end')
        line(510,y+16,997,y+16,width=8)
        line(510,y+16,510+487*item['rms']/30,y+16,item['color'],8)
    text(510,471,'Задержка наблюдений 120–200 мс.',16,muted)
    text(510,497,'Обе нижние серии используют неподвижный ориентир',16,muted)
    text(510,522,'стенда. Метки CELL исключены из коррекции.',16,muted)
    return '\n'.join(layers+['</g></svg>',''])


def main():
    cli=argparse.ArgumentParser(description=__doc__)
    cli.add_argument('--check',action='store_true')
    opt=cli.parse_args()
    results,trajectory=data()
    js='window.TEMIROBOT_NAV='+json.dumps(dict(results=results,track=trajectory),
                                         separators=(',',':'),ensure_ascii=False,allow_nan=False)+';\n'
    for output,content in [('docs/navigation.svg',svg(results,trajectory)),('sim/navigation.js',js)]:
        path=ROOT/output
        if opt.check:
            if path.read_text(encoding='utf-8')!=content:
                raise SystemExit('Повторить tools/navigation_plot.py для '+output)
        else:
            path.write_text(content,encoding='utf-8')
    print('Navigation plot PASS points',len(trajectory))


if __name__=='__main__':
    main()
