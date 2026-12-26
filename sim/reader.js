/* Recorder's two CSV formats. The writer emits one physical line per sample, never multiline fields. */
(() => {
  'use strict';
  const legacy='run,profile,phase,ms,state,reason,low,high,collected,released,left_tps,right_tps,voltage,frame_age_ms,cycle_ms';
  const full=legacy+',pickup_requests,feed_requests,inventory,cam,seen,target,u,v,q,left_deg,tags,cluster,'+
    'cmd_fl,cmd_fr,cmd_bl,cmd_br,cmd_intake,gate_cmd,roller_left,roller_right,roller_unit,armed,zero_failures,dropped';
  const integers=['ms','low','high','collected','released'];
  const measurements=['left_tps','right_tps','voltage','frame_age_ms','cycle_ms'];
  const powers=['cmd_fl','cmd_fr','cmd_bl','cmd_br','cmd_intake'];
  const totals=['pickup_requests','feed_requests','dropped','zero_failures'];
  const other=['u','v','q','left_deg',...powers,'gate_cmd','roller_left','roller_right'];
  const target=['POLLEN','RED_NECTAR','BLUE_NECTAR'];
  const limit=8*1024*1024, capacity=20000;
  const phaseTime={AUTO:30000,TELEOP:120000};
  const check=(ok,message)=>{ if(!ok) throw new Error(message); };
  function split(line) {
    if (!line.includes('"')) return line.split(',');
    const cells=[];
    let field='',quoted=false;
    for(let j=0;j<line.length;j++) {
      const ch=line[j];
      if(ch==='"') {
        if(quoted && line[j+1]==='"') { field+='"';j++; }
        else if(quoted) { check(j+1===line.length || line[j+1]===',','Текст после кавычки');quoted=false; }
        else { check(!field.length,'Кавычка внутри поля'); quoted=true; }
      } else if(ch===',' && !quoted) { cells.push(field);field=''; }
      else field+=ch;
    }
    check(!quoted,'Незакрытые кавычки');
    return [...cells,field];
  }
  function numeric(s,k,integer) {
    if(!s) return null;
    const syntax=integer?/^\d+$/:/^[+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?$/;
    const n=Number(s);
    check(syntax.test(s) && Number.isFinite(n) && Math.abs(n)<=Number.MAX_SAFE_INTEGER,'Неверное число '+k);
    return n;
  }
  function newer(r,prev) {
    check(r.inventory.trim() && r.cam.trim(),'Пустое состояние камеры или загрузки');
    check(r.armed===0 || r.armed===1,'Неверный armed');
    for(const k of totals) check(r[k]!=null && (!prev || r[k]>=prev[k]),'Неверный счётчик '+k);
    check(r.seen==null || r.seen<=12,'Число детекций');
    if(r.target) {
      check(target.includes(r.target) && r.seen>0 && r.u>0 && r.u<1 && r.v>0 && r.v<1 && r.q>=.5 && r.q<=1,
        'Проверьте класс, число и координаты целей');
    } else check([r.u,r.v,r.q].every(v=>v==null) && !r.seen,'Координаты без цели');
    check((r.left_deg==null || Math.abs(r.left_deg)<=180) && (r.tags==null || r.tags<=16),'Угол или число меток');
    if (r.cluster) check(['30','34','38','42'].includes(r.cluster) && r.tags>0,'Нет меток нужной группы');
    for(const k of powers) check(r[k]!=null && Math.abs(r[k])<=1 && (!r[k] || r.armed),'Команда '+k);
    check(r.gate_cmd==null || (r.gate_cmd>=0 && r.gate_cmd<=1 && r.armed),'Положение сервопривода');
    const rollers=[r.roller_left,r.roller_right],unit=r.roller_unit;
    check(['off','tps','power'].includes(unit) && rollers.every(Number.isFinite),'Единицы роликов');
    if(unit==='off') check(rollers.every(v=>v===0),'Ролики включены при off');
    else check(rollers.every(v=>v!==0 && (unit==='tps' || Math.abs(v)<=1)) && r.armed,'Задание роликов');
    r.nonzero=powers.some(k=>r[k]!==0) || r.gate_cmd!=null || unit!=='off';
    if(r.state==='CLOSED') check(!r.armed && r.cam==='CLOSED' && !r.nonzero,'Неполное завершение');
  }
  function parse(text) {
    check(typeof text==='string' && text.length<=limit,'Нужен файл CSV до 8 МиБ.');
    const lines=text.replace(/^\ufeff/,'').trimEnd().split(/\r?\n/,capacity+2);
    check(lines.length>1 && lines.length<=capacity+1,'Допустимо от 1 до 20 000 строк данных.');
    const columns=split(lines[0]),head=columns.join(','),extended=head===full;
    check((extended || head===legacy) && columns.length===(extended?39:15),'Нужен заголовок Recorder на 15 или 39 столбцов.');
    const ints=extended?[...integers,...totals,'seen','armed','tags']:integers;
    const fields=extended?[...measurements,...other]:measurements;
    const runs=new Map();
    for(let i=1;i<lines.length;i++) {
      try {
        check(lines[i].length<=2400 && !/[\u0000-\u001f\ufffd]/.test(lines[i]),'Повреждённая строка');
        const cells=split(lines[i]);
        check(cells.length===columns.length,'Неверное число полей');
        const r={};
        columns.forEach((key,index)=>r[key]=cells[index]);
        check(/^[A-Za-z0-9_.-]{1,120}$/.test(r.run) && r.profile.trim() && r.state.trim() &&
          Object.hasOwn(phaseTime,r.phase),'Идентификатор, профиль, этап или состояние');
        check(r.profile.length<=100 && r.state.length<=120 && r.reason.length<=256,'Слишком длинный текст');
        for(const k of ints) r[k]=numeric(r[k],k,true);
        for(const k of fields) r[k]=numeric(r[k],k,false);
        check(r.ms!=null && r.ms<=86400000,'Нет корректного времени от старта');
        check((r.low==null && r.high==null)||(r.low!=null && r.high!=null && r.low<=r.high && r.high<=4),'Границы загрузки');
        for(const k of measurements.slice(2)) check(r[k]==null || r[k]>=0,'Отрицательное '+k);
        let run=runs.get(r.run);
        if(!run) {
          check(runs.size<300,'Более 300 запусков в файле');
          run={extended,id:r.run,profile:r.profile,phase:r.phase,rows:[],last:{},length:0};runs.set(r.run,run);
        }
        const prev=run.rows.at(-1);
        if(prev) {
          const terminal=extended && r.state==='CLOSED' && r.ms===prev.ms;
          check((r.ms>prev.ms || terminal) && prev.state!=='CLOSED','Повтор времени, нарушение порядка или данные после CLOSED');
          check(run.profile===r.profile && run.phase===r.phase,'Смена профиля или этапа');
        }
        if(extended) newer(r,prev);
        for(const k of ['collected','released']) {
          if(r[k]==null) continue;
          check(run.last[k]==null || run.last[k]<=r[k],'Счётчик '+k+' уменьшился');
          run.last[k]=r[k];
        }
        r.overdue=!!(r.nonzero && r.ms>=phaseTime[r.phase]);
        run.rows.push(r);run.length=r.ms;
      } catch(err) { throw new Error('Строка '+(i+1)+'. '+err.message+'.'); }
    }
    return runs;
  }
  function summary(run) {
    const list=run.rows, final=list.at(-1), extended=run.extended;
    const diagnostics=list.map(r=>r.cycle_ms).filter(v=>v>0).sort((a,b)=>a-b);
    const nature=extended?(final.state==='CLOSED'?(final.zero_failures?'failed':'closed'):'truncated'):'legacy';
    const reasons=/FAULT|JAM|ZERO_FAILED|WRITE_|READ_ERROR|READ_OR_STEP_|OUTPUT_PROFILE|MOTION_DURING_FEED|PAD_LOST|DISCONNECT|VETO|STALE|EXCEPTION/;
    const badFrame=/^(USB|NO_RESULT|SLOT|TYPE|SIGNATURE|EXPIRED|MALFORMED|REORDERED|OFFLINE|UNAVAILABLE|OPEN_FAILED|LOCAL_CLOCK|ERROR)$/;
    const flagged=r=>reasons.test([r.state,r.reason,r.inventory,r.cam].join(' ')) ||
      badFrame.test(r.cam) || r.zero_failures>0 || r.overdue;
    let late=0,unknown=0;
    const events=[];
    list.forEach((r,i)=>{
      if(r.overdue) late++;
      if(r.low==null || r.high!==r.low) unknown++;
      const p=list[i-1],issue=flagged(r);
      if(!p || i===list.length-1 || issue!==flagged(p) || r.state!==p.state || r.reason!==p.reason ||
        r.inventory!==p.inventory || r.low!==p.low || r.high!==p.high || r.dropped!==p.dropped || r.cam!==p.cam)
        events.push({i,issue});
    });
    return {final,nature,late,unknown,events,problems:events.filter(e=>e.issue),
      p95:diagnostics[Math.ceil(diagnostics.length*.95)-1]??null,max:diagnostics.at(-1)??null};
  }
  window.Temi.reader={parse,summary,legacy,full,limit,powers,phaseTime};
})();
