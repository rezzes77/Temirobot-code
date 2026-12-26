"""Offline, read-only BIOBUZZ telemetry viewer for tests.IntegratedMatch."""
import argparse
import csv
import json
import math
from pathlib import Path

RUNS = {
    "CYCLE": "Auto · подбор и парковка",
    "DRIVER": "TeleOp · четыре цикла",
    "AUTO_LIMIT": "Auto · проверка лимита",
    "LOST_CELL": "TeleOp · потеря цели",
    "STOP": "TeleOp · команда STOP",
}
TEXT = "state reason mechanism vision".split()
FLAGS = "tracking entry at_gate exit home dpad_down dpad_right rb a y x".split()
NUMBERS = ("ms x_cm fl fr bl br intake left_tps right_tps gate_write low high "
           "collected released writes forward").split()


def load(source):
    runs = {key: [] for key in RUNS}
    with source.open(encoding="utf-8", newline="") as stream:
        for row in csv.DictReader(stream):
            rows = runs[row["run"]]
            values = [row[k] for k in TEXT]
            values.extend({"": None, "true": 1, "false": 0}[row[k]] for k in FLAGS)
            for k in NUMBERS:
                v = row[k]
                if not v and k in ("forward", "gate_write"):
                    values.append(None)
                    continue
                n = float(v)
                if not math.isfinite(n):
                    raise ValueError(k)
                values.append(int(n) if n.is_integer() else n)
            time_index = len(TEXT) + len(FLAGS)
            ms = values[time_index]
            if (not rows and ms != 0) or (rows and ms <= rows[-1][time_index]):
                raise ValueError(f"Invalid time {ms} in {row['run']}")
            rows.append(values)
    if any(len(rows) < 2 for rows in runs.values()):
        raise ValueError("Expected five complete IntegratedMatch scenarios")
    # Escape HTML delimiters even inside the embedded JSON script element.
    return json.dumps([RUNS, TEXT + FLAGS + NUMBERS, runs], ensure_ascii=False,
                      separators=(",", ":")).replace("<", r"\u003c")


PAGE = """<!doctype html>
<html lang="ru"><head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'">
<title>Temirobot · Разбор матча BIOBUZZ</title>
<style>
*{box-sizing:border-box}body{margin:0;background:#f3f4f1;color:#172f30;font:15px/1.4 system-ui,sans-serif;
font-variant-numeric:tabular-nums}main{width:min(1120px,94%);margin:clamp(14px,4vh,48px) auto}
header,.bar,.controls,.stats,.axis{display:flex;align-items:center;gap:12px}
header,.bar,.axis{justify-content:space-between}h1{font-size:clamp(23px,3vw,34px);margin:0;letter-spacing:-.04em}
small,label,footer{font-size:13px;color:#485e60}small{font-weight:700;letter-spacing:.08em}
header strong{background:#fce3a3;color:#624310;padding:7px 11px;border-radius:5px;font-size:13px}
.controls{margin:20px 0 14px;align-items:end;gap:8px}label{flex:1;min-width:0}
button,select{border:1px solid #bccac6;color:inherit;font:inherit;font-size:15px;background:white;
height:44px;padding:0 12px;border-radius:7px;cursor:pointer}
select{display:block;width:100%;margin-top:4px;color:#172f30}button{min-width:44px}
button:hover,select:hover{border-color:#117b74}button:disabled{opacity:.45;cursor:default}
:focus-visible{outline:3px solid #ed9536;outline-offset:3px}
section{background:#142f32;color:white;padding:18px 24px;border-radius:12px;--label:132px;--value:160px}
.bar{margin-bottom:12px;flex-wrap:wrap}.bar button{background:#26464a;border-color:#608081;font-size:14px}
.bar button:hover{background:#386166}#time{font-size:30px;font-weight:650;letter-spacing:-.04em}
#moment{flex:1;color:#b4dad4;font-size:16px}#lanes{position:relative}
.lane{display:grid;grid-template-columns:var(--label) minmax(0,1fr) var(--value);align-items:center;min-height:36px}
.lane output{text-align:right;font-size:14px}.strip{height:18px;position:relative;background:#274448;cursor:crosshair;
background-image:linear-gradient(90deg,#496062 1px,transparent 1px);background-size:25% 100%}
.strip i{position:absolute;height:100%;min-width:2px;background:#68d6be}
.lane:nth-child(2n) i{background:#8dc8ef}.lane:nth-child(5) i{background:#ffca6a}
.lane:last-child i{background:#728688}.lane:last-child{margin-bottom:4px}
#cursor{position:absolute;top:0;bottom:0;border-left:2px solid white;pointer-events:none}
.rail{margin:0 var(--value) 0 var(--label);position:relative}
input{width:calc(100% + 16px);height:28px;margin:0 -8px;display:block;cursor:ew-resize;accent-color:#ffd180}
.axis{font-size:12px;color:#c1d5d3;gap:1px}.stats{margin:15px 0 10px;display:grid;grid-template-columns:repeat(4,1fr);gap:10px 20px}
.stats div{border-bottom:1px solid #c9d4d0;padding-bottom:8px;min-width:0;overflow-wrap:anywhere}
.stats span{display:block;font-size:13px;color:#485e60}.stats b{font-weight:600}
footer{margin-top:14px}#detail{font-family:ui-monospace,monospace;font-size:13px;overflow-wrap:anywhere}
@media(max-width:760px){.controls,header{flex-wrap:wrap}label:first-child{flex-basis:100%}
section{--label:94px;--value:104px;padding:12px;font-size:13px}.lane output{font-size:12px}
.stats{grid-template-columns:repeat(2,1fr)}#moment{order:3;flex-basis:100%;font-size:14px}
.axis span:nth-child(even){display:none}.controls{margin-top:10px}.lane{min-height:32px}}
@media(max-width:450px){section{--label:78px;--value:92px;padding:10px}.lane{font-size:12px}
.rail{margin:3px var(--value) 3px var(--label)}#time{font-size:24px}.stats{font-size:14px}.controls{gap:4px}}
</style></head><body>
<main>
<header><div><small>TEMIROBOT / BIOBUZZ</small><h1>Разбор матча</h1></div>
<strong>Синтетические данные · только просмотр</strong></header>
<div class="controls">
<label>Сценарий<select id="run"></select></label>
<label>Ключевое событие<select id="events"></select></label>
<button id="prev" aria-label="Предыдущее событие">←</button>
<button id="next" aria-label="Следующее событие">→</button>
</div>
<section aria-label="Команды по времени">
<div class="bar"><output id="time"></output><div id="moment"></div><button id="zoom"></button></div>
<div id="lanes"></div>
<div class="rail"><input type="range" aria-label="Время от старта" id="seek" min="0" step="1"><div class="axis" id="axis"></div></div>
</section>
<div class="stats" id="stats"></div>
<div id="detail"></div>
<footer>Полосы отмечают активные команды и слежение за целью. Нажмите на дорожку или выберите событие.
Стрелки на ползунке меняют отсчёт. Датчик выхода подтверждает прохождение мяча, попадание в цель не проверяется.
Модель не подключается к роботу.</footer>
<noscript>Для просмотра включите JavaScript в браузере.</noscript></main>
<script type="application/json" id="data">__DATA__</script>
<script>
"use strict";
const $=id=>document.getElementById(id), [names,keys,data]=JSON.parse($("data").textContent);
const fmt=(x,n=0)=>x.toFixed(n).replace(".",","), seconds=t=>fmt(t/1000,3)+" с";
const pct=x=>fmt(x*100,1)+"%", dash="—";
const labels={WAIT:"Старт",CHECK:"Проверка",PRELOAD:"Предзагрузка",PICKUP:"Подбор",SECOND:"Второй запуск",
 PARK:"Парковка",ROBOT:"Ручное управление",ASSIST:"Помощь в наведении",HALT:"Остановка",CLOSED:"Сеанс закрыт",
 DISARMED:"Ожидание",INTAKE:"Захват",VERIFY:"Проверка входа",STORED:"Мяч принят",SPINUP:"Разгон",
 STABLE:"Стабильно",READY:"Готовность",FEED_ONE:"Подача мяча",RECOVER:"Возврат",RECOVERED:"Цикл завершён",
 STOPPED:"Отключено",CHASE:"Сближение",TRACKING:"Поиск",IN_REACH:"В зоне захвата",REACQUIRE:"Повторный поиск",
 NO_CAMERA:"Без камеры",TIP_PENDING:"Цель сместилась",NO_CELL:"Цель потеряна",
 ROUTE_COMPLETE_CHECK_PARK:"Маршрут завершён",DEADLINE_OR_GAP:"Лимит времени",STOP:"Команда STOP"};
const tracks=[
 ["Движение",r=>r.fl||r.fr||r.bl||r.br,r=>fmt(r.fl*100)+" / "+fmt(r.fr*100)+" %"],
 ["Слежение",r=>r.tracking,r=>r.tracking?"Активно":"Выкл."],
 ["Захват",r=>r.intake,r=>pct(r.intake)],
 ["Ролики",r=>r.left_tps||r.right_tps,r=>r.left_tps+" / "+r.right_tps],
 ["Заслонка",r=>r.gate_write!=null,r=>r.gate_write==null?dash:fmt(r.gate_write,2)+" из 1"],
 ["Остановка",r=>r.state==="HALT"||r.state==="CLOSED",r=>r.state==="HALT"||r.state==="CLOSED"?"Да":"Нет"]];
function add(parent,tag,text=""){
 const el=document.createElement(tag); el.textContent=text; parent.append(el); return el;
}
let rows,events,at,lo,hi,windowed;
const lanes=tracks.map(([name])=>{
 const lane=add($("lanes"),"div");lane.className="lane";add(lane,"span",name);
 const rail=add(lane,"div");rail.className="strip";
 rail.onclick=e=>{const box=rail.getBoundingClientRect();
  const ms=rows[lo].ms+(rows[hi].ms-rows[lo].ms)*(e.clientX-box.left)/box.width;
  show(nearest(ms));};
 return [rail,add(lane,"output")];
});
const cursor=add($("lanes"),"div");cursor.id="cursor";
const nearest=ms=>{let i=rows.findIndex(r=>r.ms>=ms);
 if(i<0)return rows.length-1;return i&&ms-rows[i-1].ms<rows[i].ms-ms?i-1:i;};
const fraction=i=>(rows[i].ms-rows[lo].ms)/(rows[hi].ms-rows[lo].ms)*100;
function draw(){
 const last=rows[rows.length-1].ms, start=Math.max(0,Math.min(last-6000,rows[at].ms-3000));
 lo=windowed?nearest(start):0; hi=windowed?nearest(start+6000):rows.length-1;
 $("zoom").hidden=last<=6000;$("zoom").textContent=windowed?"Весь сценарий":"Увеличить до 6 с";
 $("axis").replaceChildren();
 for(let k=0;k<=4;k++)add($("axis"),"span",fmt((rows[lo].ms+(rows[hi].ms-rows[lo].ms)*k/4)/1000,2)+" с");
 lanes.forEach(([rail],n)=>{
  rail.replaceChildren();const active=tracks[n][1];
  for(let i=lo;i<hi;){
   if(!active(rows[i])){i++;continue}
   const begin=i++;while(i<hi&&active(rows[i]))i++;
   const bar=add(rail,"i");bar.style.left=fraction(begin)+"%";bar.style.width=(fraction(i)-fraction(begin))+"%";
   bar.title=seconds(rows[begin].ms)+" – "+seconds(rows[i].ms);
  }
 });
 $("seek").min=lo;$("seek").max=hi;
}
function show(i,redraw=false){
 at=i;if(redraw||at<lo||at>hi)draw();
 const r=rows[i];$("seek").value=i;$("seek").setAttribute("aria-valuetext",seconds(r.ms));
 $("time").textContent=seconds(r.ms);
 $("moment").textContent=r.vision==="NO_CELL"?"Цель потеряна · подача заблокирована":
  [labels[r.state],labels[r.reason]||labels[r.mechanism]].join(" · ");
 cursor.style.left="calc(var(--label) + (100% - var(--label) - var(--value)) * "+fraction(i)/100+")";
 lanes.forEach(([,out],n)=>out.textContent=tracks[n][2](r));
 $("events").value=events.includes(at)?String(at):"";
 $("prev").disabled=at===0;$("next").disabled=at===rows.length-1;
 const sensors=["entry","at_gate","exit","home"].map((k,j)=>r[k]?["Вход","Мяч у заслонки","Выход","HOME"][j]:"").filter(Boolean);
 const buttons=["dpad_down","dpad_right","rb","a","y","x"].filter(k=>r[k]).map(k=>k.toUpperCase());
 if(r.forward)buttons.push("Стик "+pct(r.forward));
 $("stats").replaceChildren();
 for(const [name,value] of [
  ["Камера",labels[r.vision]||r.vision||dash],["Координата X",fmt(r.x_cm,2)+" см"],
  ["Подобрано / вышло",r.collected+" / "+r.released],["Записей на приводы",r.writes],
  ["Передние / задние колёса",[r.fl,r.fr,r.bl,r.br].map(v=>fmt(v*100)).join(" · ")+" %"],
  ["Ролики, левый / правый",r.left_tps+" / "+r.right_tps+" тик/с"],
  ["Активные датчики",sensors.join(", ")||dash],["Геймпад",buttons.join(" + ")||dash]]){
  const box=add($("stats"),"div");add(box,"span",name);add(box,"b",value);
 }
 $("detail").textContent=[r.state,r.mechanism,r.vision,r.reason].filter(Boolean).join(" / ");
}
function choose(){
 const key=$("run").value;
 rows=data[key].map(row=>Object.fromEntries(keys.map((k,i)=>[k,row[i]])));
 events=[];$("events").replaceChildren(new Option("Выбрать событие",""));
 rows.forEach((r,i)=>{
  const p=rows[i-1];
  let event=i===0?"Старт":i===rows.length-1?"Конец записи":
   r.state==="HALT"?labels[r.reason]:r.vision==="NO_CELL"&&p.vision!==r.vision?"Потеря цели":
   r.released>p.released?"Подтверждён выход":r.collected>p.collected?"Мяч принят":
   r.mechanism!==p.mechanism&&["READY","FEED_ONE","INTAKE","SPINUP","RECOVERED"].includes(r.mechanism)?labels[r.mechanism]:
   r.state!==p.state&&["PICKUP","PARK","SECOND"].includes(r.state)?labels[r.state]:
   r.ms===30000||r.ms===120000?"Граница периода":"";
  if(event){events.push(i);$("events").add(new Option(seconds(r.ms)+" · "+event,i));}
 });
 windowed=key==="CYCLE"||key==="DRIVER";
 const focus={CYCLE:"INTAKE",DRIVER:"FEED_ONE",AUTO_LIMIT:"HALT",LOST_CELL:"NO_CELL",STOP:"HALT"}[key];
 show(Math.max(0,rows.findIndex(r=>[r.mechanism,r.state,r.vision].includes(focus))),true);
}
Object.entries(names).forEach(([key,name])=>$("run").add(new Option(name,key)));
$("run").onchange=choose;
$("events").onchange=e=>{if(e.target.value)show(+e.target.value,true)};
$("next").onclick=()=>show(events.find(i=>i>at),true);
$("prev").onclick=()=>show(events.filter(i=>i<at).pop(),true);
$("seek").oninput=e=>show(+e.target.value);
$("zoom").onclick=()=>{windowed=!windowed;show(at,true)};
choose();
</script></body></html>
"""


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    if args.output.resolve() == args.source.resolve():
        parser.error("The HTML destination must differ from the input")
    html = PAGE.replace("__DATA__", load(args.source))
    args.output.write_text(html, encoding="utf-8")
    print("BIOBUZZ offline simulation viewer", args.output)


if __name__ == "__main__":
    main()
