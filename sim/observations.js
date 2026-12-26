/* Independent observer records. The RC never supplies outcomes or zeros to an observation. */
(() => {
  'use strict';
  const {reader}=window.Temi;
  const fields=('run,source,variant,session,pair,driver,side,position,battery_band,hive_nectar,hive_pollen,'+
    'window_ms,pickup_attempts,pickups_ok,feed_attempts,single_feeds,exits,hits,full_cycles,interventions,'+
    'jams,false_permits,repeat_feeds,leave,park,alliance_tips,critical,durations_ms,park_ms').split(',');
  const header=fields.join(','), conditions=fields.slice(3,12);
  const binary=['leave','park','critical'],safety=['jams','false_permits','repeat_feeds','critical'];
  const rates=[['Подборы','pickups_ok','pickup_attempts'],['По одному','single_feeds','feed_attempts'],
    ['Попадания','hits','exits'],['Полные циклы','full_cycles','pickup_attempts']];
  const maxRows=500,limit=2*1024*1024;
  const check=(ok,why,key)=>{if(!ok) throw Object.assign(new Error(why),{key});};
  function code(value,field) {
    const pattern=field==='driver'?/^D[0-9]{1,12}$/:/^[a-zA-Z0-9][a-zA-Z0-9_.-]{0,79}$/;
    check(typeof value==='string' && pattern.test(value),field==='driver'?'Нужен код вида D01.':
      'Укажите короткий код латиницей или цифрами. Начните с буквы или цифры.',field);
    return value;
  }
  function integer(value,key) {
    if(value==='' || value==null) return null;
    check(/^[0-9]{1,8}$/.test(String(value)) && Number(value)<=99999999,'Нужно целое число от 0 до 99 999 999.',key);
    return Number(value);
  }
  function validate(raw) {
    const row={};
    for(const [k,list] of [['source',['FIELD','SYNTHETIC']],['variant',['A','B']],['side',['RED','BLUE']]]) {
      check(list.includes(raw[k]),'Выберите значение из списка.',k);
      row[k]=raw[k];
    }
    for(const k of ['run','session','pair','driver','position','battery_band']) row[k]=code(raw[k],k);
    check(row.source!=='FIELD'||!/^SIM_/i.test(row.run),'Код SIM_ зарезервирован для тренировочных примеров.','run');
    for(const k of fields.slice(9)) {
      if(k==='durations_ms') continue;
      row[k]=integer(raw[k],k);
      if(binary.includes(k)) check(row[k]==null || row[k]<=1,'Допустимы 0, 1 или пустое поле.',k);
    }
    const times=String(raw.durations_ms??'');
    check(times.length<=1024,'Список длительностей слишком длинный.','durations_ms');
    const values=times?times.split('|').map(v=>integer(v,'durations_ms')):[];
    check(values.every(n=>n>0),'Длительности в мс должны быть положительными и разделены знаком |.','durations_ms');
    check(!values.length || (row.full_cycles!=null && values.length<=row.full_cycles),
      'Длительностей больше, чем подтверждённых полных циклов.','durations_ms');
    row.durations_ms=values.join('|');
    for(const [n,d] of [...rates.map(r=>r.slice(1)),['single_feeds','exits'],['full_cycles','pickups_ok'],['full_cycles','exits']])
      check(row[n]==null || row[d]==null || row[n]<=row[d],'Больше допустимого по полю '+d+'.',n);
    check(row.park_ms==null || (row.park===1 && row.park_ms>0),'Время укажите только при подтверждённом PARK.','park_ms');
    check(row.window_ms==null || row.window_ms>0 && row.window_ms<=120000,'Введите окно от 1 до 120 000 мс.','window_ms');
    check(values.reduce((s,v)=>s+v,0)+(row.park_ms??0)<=(row.window_ms??120000),
      'Циклы и парковка не помещаются в окно.','window_ms');
    return row;
  }
  function records(input) {
    const rows=new Map();
    let source;
    for(const raw of input) {
      const row=validate(raw);
      check(!source || row.source===source,'Примеры и полевые записи хранят отдельно.','source');
      source=row.source;
      check(!rows.has(row.run),'Такой запуск уже есть.','run');
      check(rows.size<maxRows,'Максимум '+maxRows+' записей на лист.');
      rows.set(row.run,row);
    }
    return rows;
  }
  function parse(text) {
    check(typeof text==='string' && text.length<=limit,'Нужен CSV до 2 МиБ.');
    const lines=text.replace(/^\ufeff/,'').replace(/[\r\n]+$/,'').split(/\r?\n/,maxRows+2);
    const h=reader.split(lines.shift());
    check(h.length===fields.length && h.join(',')===header,'Ожидается заголовок observer.csv из 29 полей.');
    check(lines.length && lines.length<=maxRows,'Нужно от 1 до 500 строк наблюдений.');
    return records(lines.map((line,i)=>{
      try {
        check(line.length<=4096 && !/[\u0000-\u001f\ufffd]/.test(line),'Повреждённая строка.');
        const values=reader.split(line);
        check(values.length===fields.length,'Нужно 29 ячеек.');
        return validate(Object.fromEntries(fields.map((key,j)=>[key,values[j]])));
      } catch(err) { throw new Error('Строка '+(i+2)+(err.key?' · '+err.key:'')+' · '+err.message); }
    }));
  }
  function encode(items) {
    const rows=records(items);
    check(rows.size>0,'Добавьте хотя бы одну запись.');
    // Codes, non-negative integers and vertical bars only. No spreadsheet expressions.
    return header+'\n'+[...rows.values()].map(row=>fields.map(k=>row[k]??'').join(',')).join('\n')+'\n';
  }
  function snapshot(run) {
    const last=run.rows.at(-1),duration=reader.phaseTime[run.phase];
    const simulated=/^SIM_/i.test(run.id) || /(?:^|[._-])(?:sim(?:ulator)?|synthetic)(?:$|[._-])/i.test(run.profile);
    const stopped=run.rows.some(r=>r.gaps>0 || r.zero_failures>0 || r.overdue ||
      (r.reason==='DEADLINE_OR_GAP' && r.ms<duration-3000) ||
      /^(LINK|PAD|EXCEPTION|STOP_AFTER_WRITE|STALE_OR_STOP|INVALID_PAD|INIT_EXPIRED|INIT_INTERRUPTED)$/.test(r.reason) ||
      /FAULT|JAM|ZERO_FAILED|WRITE_|READ_ERROR|READ_OR_STEP_|PAD_LOST|PAD_CHANGED|OUTPUT_PROFILE|MOTION_DURING_FEED/.test(r.state+' '+r.reason));
    return {run:run.id,profile:run.profile,phase:run.phase,simulated,stopped,
      incomplete:run.extended && (last.state!=='CLOSED'||last.dropped>0),collected:last.collected,released:last.released};
  }
  function match(row,s) {
    if(!s) return;
    const d=reader.phaseTime[s.phase];
    check(s.run===row.run,'Код запуска отличается от RC.','run');
    check(row.source==='SYNTHETIC' || !s.simulated,'Журнал симулятора нельзя использовать как полевой.','run');
    check(row.window_ms==null || row.window_ms<=d,'Окно длиннее периода '+s.phase+'.','window_ms');
    check(s.phase==='AUTO'||row.leave==null,'LEAVE отмечают только в AUTO.','leave');
    const used=row.durations_ms.split('|').reduce((a,v)=>a+Number(v),0)+(row.park_ms??0);
    check(used<=(row.window_ms??d),'Циклы и PARK выходят за пределы этапа.','window_ms');
  }
  function evaluate(rows,logs) {
    const pairs=new Map(),groups=new Map(),details=new Map();
    for(const row of rows.values()) {
      const s=logs.get(row.run);
      try {match(row,s);} catch(err) {err.message=row.run+' · '+err.message;throw err;}
      const urgent=[],review=[];
      if(s?.stopped) urgent.push('Сбой RC');
      if(s?.incomplete) review.push('Неполный RC');
      if(safety.some(k=>row[k]>0)) urgent.push('Отмечен отказ');
      if(row.exits!=null && ['single_feeds','feed_attempts'].some(k=>row[k]!=null && row.exits>row[k]))
        urgent.push('Проверить двойной выход');
      if(safety.some(k=>row[k]==null)) review.push('Не все отказы проверены');
      if(!s) review.push('Нет RC');
      else {
        for(const [rc,obs,label] of [['collected','pickups_ok','Входы'],['released','exits','Выходы']]) {
          if(s[rc]==null || row[obs]==null) review.push(label+' без сверки');
          else if(s[rc]!==row[obs]) review.push(label+' расходятся');
        }
      }
      details.set(row.run,{urgent,review,paired:false});
      if(!s) continue;
      const g=JSON.stringify([row.source,s.profile,s.phase,row.window_ms]);
      if(!groups.has(g)) groups.set(g,{profile:s.profile,phase:s.phase,window:row.window_ms,n:0,pairs:[]});
      const group=groups.get(g);group.n++;
      if(conditions.some(k=>row[k]==null)) continue;
      const key=JSON.stringify([g,...conditions.map(k=>row[k])]);
      if(!pairs.has(key)) pairs.set(key,{group});
      const duo=pairs.get(key);
      check(!duo[row.variant],row.run+' · вариант '+row.variant+' повторяется в паре '+row.pair+'.','pair');
      duo[row.variant]=row;
    }
    for(const {A,B,group} of pairs.values()) if(A && B) {
      group.pairs.push([A,B]);
      details.get(A.run).paired=details.get(B.run).paired=true;
    }
    for(const group of groups.values()) group.results=rates.map(([label,n,d])=>{
      const use=group.pairs.filter(pair=>pair.every(r=>r[n]!=null && r[d]>0));
      const sum=(i,k)=>use.reduce((s,p)=>s+p[i][k],0);
      const a=sum(0,n),ad=sum(0,d),b=sum(1,n),bd=sum(1,d);
      return {label,a,ad,b,bd,count:use.length,delta:use.length?100*(b/bd-a/ad):null};
    });
    return {details,groups:[...groups.values()],unmatched:[...logs.keys()].filter(id=>!rows.has(id))};
  }
  window.Temi.observers={validate,records,parse,encode,snapshot,match,evaluate,fields,header,binary,limit,maxRows};
})();
