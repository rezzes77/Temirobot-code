/* Desktop-only review of final achievements. Cross-checked against Scoreboard, Ranking,
 * the archived season and bundled Java replays, independent of all actuator logic. */
(() => {
  'use strict';
  const T=window.Temi, format='TEMIROBOT_SCORE_1', maxBytes=16384;
  const columns=['leave','autoPark','telePark','autoTips','teleTips','cell','garden','minor','major'];
  const caps=[2,2,2,99,99,56,56,99,99]; // software field sizes, not rulings
  const standard=Object.freeze([16,4,7]);
  const need=(v,s)=>{ if(!v)throw new Error(s); };
  const number=(n,lo,hi)=>Number.isSafeInteger(n) && n>=lo && n<=hi;
  const array=(a,n)=>Array.isArray(a) && a.length===n && Object.keys(a).length===n;
  const obj=(a,keys)=>a && typeof a==='object' && !Array.isArray(a) &&
    Object.keys(a).length===keys.length && keys.every(k=>Object.hasOwn(a,k));
  const copy=o=>JSON.parse(JSON.stringify(o));
  const side=(...values)=>Object.fromEntries(columns.map((k,i)=>[k,values[i]??0]));
  const blank=()=>({sides:[side(),side()],flowers:['','','','']});
  function sheet(state=blank(),kind='QUALIFICATION',seed=null) {
    return {format,kind,limits:standard.slice(),seed,base:copy(state),trial:copy(state)};
  }
  const example=()=>sheet({sides:[side(2,0,1,1,2,1,2),side(1,1,1,1,2,1,1)],flowers:['RPB','','','']});
  function inspect(state) {
    need(obj(state,['sides','flowers']) && array(state.sides,2) && array(state.flowers,4),
         'Нужны два альянса и четыре FLOWER.');
    let n=0;
    state.sides.forEach((v,i)=>{
      need(obj(v,columns),'Проверьте состав колонок альянса.');
      columns.forEach((k,j)=>need(number(v[k],0,caps[j]),
        `${i?'Синие':'Красные'} · ${k}. Введите целое число от 0 до ${caps[j]}.`));
      n+=v.cell+v.garden;
    });
    const count={P:0,R:0,B:0};
    for(const stack of state.flowers) {
      need(typeof stack==='string' && stack.length<=56 && !/[^PRB]/.test(stack),
        'Используйте только P, R, B снизу вверх. Пустая строка означает пустой объём.');
      for(const ball of stack) count[ball]++;
      n+=stack.length;
    }
    need(count.P<=40,'В четырёх FLOWER больше 40 POLLEN.');
    need(count.R<=8 && count.B<=8,'Во FLOWER больше 8 NECTAR одного цвета.');
    need(n<=56,'В CELL, GARDEN и FLOWER вместе больше 56 мячей. Проверьте двойной учёт.');
    return {count,n};
  }
  function scoring(state,kind='QUALIFICATION',limits=standard) {
    need(kind==='QUALIFICATION'||kind==='PLAYOFF','Неизвестный этап.');
    need(array(limits,3) && limits.every(k=>number(k,1,99)) && limits[2]>=limits[1],
      'Пороги должны быть от 1 до 99. Второй порог TIP не ниже первого.');
    const inventory=inspect(state);
    const rows=state.sides.map((a,i)=>{
      const b=state.sides[1-i];
      const leave=a.leave*3,autoPark=a.autoPark*5,telePark=a.telePark*5;
      const mobility=leave+autoPark+telePark,tips=a.autoTips+a.teleTips;
      const autoHive=a.autoTips*20,teleHive=a.teleTips*20,cell=a.cell*2;
      return {leave,autoPark,telePark,mobility,tips,autoHive,teleHive,cell,garden:a.garden,
        auto:leave+autoPark+autoHive,bottom:0,owned:0,credit:5*b.minor+20*b.major};
    });
    const stacks=state.flowers.map(s=>{
      const colors=s.replaceAll('P','');
      if(!colors) return {low:-1,high:-1,points:0};
      const low=Number(colors[0]==='B'),high=Number(colors.at(-1)==='B');
      rows[low].bottom+=5;
      rows[high].owned+=2*s.length;
      return {low,high,points:2*s.length};
    });
    for(const r of rows) {
      r.tele=r.telePark+r.teleHive+r.cell+r.bottom+r.owned+r.garden;
      r.net=r.auto+r.tele;
      r.total=r.net+r.credit;
      r.progress=[r.mobility,r.tips,r.tips];
      r.need=limits.map((v,i)=>Math.max(0,v-r.progress[i]));
      r.bonus=r.need.map(k=>Number(k===0));
    }
    const lead=rows[0].total-rows[1].total;
    rows.forEach((r,i)=>{
      r.win=lead===0?1:rows[i].total>rows[1-i].total?3:0;
      r.rp=kind==='QUALIFICATION'?r.win+r.bonus.reduce((n,k)=>n+k,0):null;
    });
    const outcome=lead>0?'RED_WIN':lead<0?'BLUE_WIN':kind==='PLAYOFF'?'ADDITIONAL_MATCH':'DRAW';
    return {rows,lead,outcome,stacks,inventory};
  }
  function evaluate(v) {
    need(obj(v,['format','kind','limits','seed','base','trial']) && v.format===format &&
      (v.seed===null || number(v.seed,1,999999999)), 'Нужен файл TEMIROBOT_SCORE_1.');
    const base=scoring(v.base,v.kind,v.limits),trial=scoring(v.trial,v.kind,v.limits);
    return {base,trial};
  }
  function serialize(s) {
    evaluate(s);
    return JSON.stringify(s,null,2)+'\n';
  }
  function load(text) {
    need(typeof text==='string' && text.length<=maxBytes,'Файл расчёта до 16 КиБ.');
    let s;
    try { s=JSON.parse(text); } catch { throw new Error('Не удалось прочитать JSON расчёта.'); }
    evaluate(s);
    return s;
  }
  // Trace v1 reports z in whole mm. Heights and radii in the model are multiples of
  // 0.5 mm. A piece touching only the cylindrical base is outside the scoring volume.
  function inFlower(piece) {
    const radius=piece[0]<40?35.5:45.5;
    const center=piece[6]-.5; // Math.round(center) of integer floor plus 35.5 or 45.5
    return piece[1]===1 && center+radius>101 && center-radius<546;
  }
  function project(points,locations) {
    const sides=points.map(p=>side(p[3]/3,p[4]/5,p[5]/5,p[6],p[7],p[8]/2,p[11]));
    const layers=[[],[],[],[]];
    for (const p of locations) if (inFlower(p)) layers[p[2]].push(p);
    const flowers=layers.map(a=>a.sort((x,y)=>x[3]-y[3])
      .map(p=>p[0]<40?'P':p[0]<48?'R':'B').join(''));
    return {sides,flowers};
  }
  function transfer(game) {
    const pts=game.frames.at(-1)[3];
    const s=sheet(project(pts,game.locations.at(-1)),game.kind,game.seed);
    const {trial}=evaluate(s);
    trial.rows.forEach((r,i)=>{
      const p=pts[i];
      need(r.total===p[0] && p[12]===0 && r.auto===p[1] && r.tele===p[2] &&
        r.owned===p[9] && r.bottom===p[10] && (r.rp??-1)===game.result.rp[i],
        'Баллы повтора расходятся с расположением мячей.');
    });
    return s;
  }
  T.scoring={columns,caps,standard,side,blank,sheet,copy,example,scoring,evaluate,serialize,load,
    transfer,inFlower,project,maxBytes};
})();
