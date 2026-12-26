/* WheelCheck reader and field measurement workbook. No output path to the robot. */
(() => {
  'use strict';
  const T=window.Temi;
  const wheels=['FL','FR','BL','BR'];
  const signs=wheels.map(r=>T.namedProfile.pins.find(p=>p[0]===r)[4]);
  const fields='start end dir sign delta total'.split(' ');
  const prefix='version,source,run,event,seq,start_ms,stop_ms,readings,gap_ms,span_ms,';
  const header=prefix+fields.flatMap(x=>wheels.map(w=>w.toLowerCase()+'_'+x)).join(',');
  const reference='run,source,seq,split,kind,reference';
  const kinds={STILL:'Покой',FL:'Только FL',FR:'Только FR',BL:'Только BL',BR:'Только BR',
    LINE:'Прямая, см',TURN:'Поворот, °'};
  const maxBytes=32768,maxRuns=12;
  function check(ok,msg) { if(!ok) throw new Error(msg); }
  function csv(text,expected,lo,hi) {
    check(typeof text==='string' && text.length<=maxBytes && !/[^\x20-\x7e\r\n\ufeff]/.test(text),
      'Нужен числовой CSV до 32 КиБ.');
    const [h,...lines]=text.replace(/^\ufeff/,'').trimEnd().split(/\r?\n/);
    check(h===expected,'Проверьте заголовок WheelCheck и вид файла.');
    check(lines.length>=lo && lines.length<=hi,'Недопустимое число строк.');
    const n=h.split(',').length;
    return lines.map((line,i)=>{
      const row=line.split(',');
      check(line.length<512 && row.length===n,`Строка ${i+2}. Нужны ${n} полей.`);
      return row;
    });
  }
  function parse(text) {
    const lines=csv(text,header,2,33),end=lines.pop();
    const [,source,run]=end;
    check(end[0]==='1' && end[3]==='END' && end[4]===String(lines.length) && !end.slice(5).some(Boolean),
      'Нужен журнал с END и полным числом замеров.');
    check(source==='FIELD'?/^W[a-z0-9]{1,28}$/.test(run):
      source==='SYNTHETIC' && /^SIM_WHEEL_[A-Z0-9_]{1,16}$/.test(run),'Неизвестный код файла или источник.');
    let prior=-1;
    const samples=lines.map((v,i)=>{
      const need=(test,msg)=>check(test,`${run} · ${i+1}. ${msg}`);
      const integer=(s,min,max)=>/^(?:0|-?[1-9]\d{0,10})$/.test(s) && +s>=min && +s<=max;
      need(v[0]==='1' && v[1]===source && v[2]===run && v[3]==='MEASURE' && v[4]===String(i+1),'Нарушен порядок замеров.');
      need(v.slice(5,10).every(x=>integer(x,0,119499)),'Время вне пределов режима.');
      const [start,stop,readings,gap,span]=v.slice(5,10).map(Number);
      need(start>prior && stop-start>=500 && readings>=3 && readings<=4000 && gap>=60 && gap<=350 && span<=120 &&
        (readings-1)*gap>=stop-start && (readings-2)*60+gap<=stop-start,'Сроки не согласуются с частотой чтения.');
      prior=stop;
      const values=Object.fromEntries(fields.map((f,j)=>[f,v.slice(10+j*4,14+j*4).map(Number)]));
      need(v.slice(10,18).every(x=>integer(x,-2147483648,2147483647)) &&
        v.slice(18,26).every(x=>x==='1'||x==='-1') &&
        v.slice(26).every(x=>integer(x,-200000000,200000000)),'Ожидались целые показания энкодеров.');
      for(let k=0;k<4;k++) {
        const raw=(values.end[k]-values.start[k])|0;
        const d=values.delta[k],total=values.total[k];
        need(values.sign[k]===signs[k] && d===raw*values.dir[k]*signs[k],
          'Проверьте знаки и начальные показания '+wheels[k]+'.');
        need(total>=Math.abs(d) && (total-d)%2===0 && total<=250*(stop-start+(readings-1)*120)+32*(readings-1),
          'Невозможное полное перемещение '+wheels[k]+'.');
      }
      return {run,source,seq:i+1,start_ms:start,stop_ms:stop,readings,gap_ms:gap,span_ms:span,...values};
    });
    return {source,run,samples};
  }

  function readSheet(text,log) {
    const lines=csv(text,reference,1,32);
    check(lines.length===log.samples.length,'Для каждого замера нужна строка в ведомости.');
    let set='';
    const rows=lines.map(([run,source,seq,split,kind,value],i)=>{
      const need=(ok,reason)=>check(ok,`${log.run} · ${i+1}. ${reason}`);
      need(log.run===run && log.source===source && seq===String(i+1),'Уточните файл, источник или порядковый номер.');
      need(['tune','test'].includes(split) && (!set || split===set),'Один файл относится только к одной серии.');
      set=split;
      need(Object.hasOwn(kinds,kind),'Укажите вид измерения.');
      need(/^-?(?:0|[1-9]\d{0,2})(?:\.\d{1,3})?$/.test(value),'Нужно число с точкой.');
      const v=Math.abs(+value);
      need(kind==='LINE'?v>=35 && v<=400:kind==='TURN'?v>=45 && v<=180:v===0,
        'Для прямой нужны 35–400 см, для разворота 45–180°, для остальных проб 0. Учитывайте знак.');
      return {split,kind,reference:+value};
    });
    return rows;
  }
  function sheet(log,split,entries) {
    check(log.samples.length===entries.length,'Проверьте число измерений.');
    const text=[reference,...log.samples.map((s,i)=>
      [s.run,s.source,s.seq,split,entries[i].kind,entries[i].reference].join(','))].join('\r\n')+'\r\n';
    readSheet(text,log);
    return text;
  }
  const add=(a,b)=>a+b;
  const mean=v=>v.reduce(add,0)/v.length;
  const med=v=>T.survey.stats(v).median;
  const summarize=v=>v.length?{n:v.length,rms:Math.sqrt(mean(v.map(x=>x*x))),...T.survey.stats(v)}:null;
  const each=fn=>wheels.map((_,i)=>fn(i));
  const ratios=(a,b)=>a.map((x,i)=>x/b[i]);
  const twoSides=dist=>[(dist[0]+dist[2])/2,(dist[1]+dist[3])/2];
  const counts=(arr,k)=>[arr.filter(r=>r.reference>0).length,arr.filter(r=>r.reference<0).length].every(x=>x>=k);
  const relativeGap=(a,b)=>Math.abs(a-b)/((Math.abs(a)+Math.abs(b))/2);
  function evaluate(sample,ref) {
    const r={...sample,...ref,issues:[]};
    const {kind,delta,total,reference:x}=r;
    const movement=kind==='LINE'||kind==='TURN';
    const selected=wheels.indexOf(kind);
    for(let i=0;i<4;i++) {
      const d=delta[i],t=total[i],w=wheels[i]+' ';
      if(!movement && i!==selected) {
        if(t>3) r.issues.push(w+'движение вне пробы');
        continue;
      }
      if(t-Math.abs(d)>Math.max(8,Math.floor(t/20))) r.issues.push(w+'смена направления');
      const sign=movement?Math.sign(x)*(kind==='TURN' && i%2===0?-1:1):1;
      if(Math.abs(d)<10) r.issues.push(w+'мало тиков');
      else if(Math.sign(d)!==sign) r.issues.push(w+'проверьте знак');
    }
    if(r.gap_ms>200 || r.span_ms>80) r.issues.push('Медленное чтение. Повторите замер.');
    if(!r.issues.length && kind==='LINE') r.scale=delta.map(d=>d/x);
    return r;
  }

  function solve(rows) {
    const lines=rows.filter(r=>r.kind==='LINE'),turns=rows.filter(r=>r.kind==='TURN');
    const train=lines.filter(r=>r.split==='tune'),test=lines.filter(r=>r.split==='test');
    const turnsA=turns.filter(r=>r.split==='tune'),turnsB=turns.filter(r=>r.split==='test');
    const needed=[],warnings=[];
    const result={needed,warnings,shared_ticks_cm:null,per_wheel_ticks_cm:null,
      forward_reverse_difference:null,track_cm:null,control_line:null,control_turn:null};
    if(rows.some(r=>r.issues.length)) warnings.push('Есть ошибки в отдельных замерах. Проверьте строки под предупреждением.');
    if(!counts(train,2)) needed.push('Для масштаба нужны две прямые вперёд и две назад в серии расчёта.');
    if(!counts(test,1)) needed.push('Проверьте прямую в обоих направлениях в отдельной записи.');
    if(turns.length && !counts(turnsA,2)) needed.push('Для оценки колеи нужны два поворота в каждую сторону в серии расчёта.');
    if(turns.length && !counts(turnsB,1)) needed.push('Проверьте по одному повороту в каждую сторону в отдельной записи.');
    if(!counts(train,2) || train.some(r=>!r.scale)) return result;

    // The app's straight Odometry uses one common ticks/cm. Also show a separate
    // wheel normalization to diagnose gearing/slip before considering a common fit.
    const perWheel=each(i=>med(train.map(r=>r.scale[i])));
    const shared=med(train.map(r=>mean(r.scale)));
    result.shared_ticks_cm=shared;result.per_wheel_ticks_cm=perWheel;
    const forward=train.filter(r=>r.reference>0),reverse=train.filter(r=>r.reference<0);
    result.forward_reverse_difference=each(i=>relativeGap(med(forward.map(r=>r.scale[i])),med(reverse.map(r=>r.scale[i]))));
    if(result.forward_reverse_difference.some(x=>x>.03)) warnings.push('Направления расходятся более чем на 3%.');
    if(perWheel.some(x=>Math.abs(x/shared-1)>.03)) warnings.push('Отдельное колесо отличается от общего масштаба более чем на 3%.');
    if(train.some(r=>r.scale.some((x,i)=>Math.abs(x/perWheel[i]-1)>.04)))
      warnings.push('На прямой разброс одного из колёс больше 4%. Проверьте проскальзывание и замеры.');
    for(const row of [...lines,...turns]) {
      if(row.issues.length) continue;
      row.wheel_cm=ratios(row.delta,perWheel);
      const [left,right]=twoSides(row.wheel_cm);
      if(row.kind==='LINE') {
        row.shared_cm=mean(row.delta)/shared;
        row.distance_error_cm=row.shared_cm-row.reference;
        row.individual_cm=mean(row.wheel_cm);
        row.side_gap_cm=right-left;
        row.shared_range_cm=(Math.max(...row.delta)-Math.min(...row.delta))/shared;
      } else {
        row.drift_cm=(left+right)/2;
        if(row.split==='tune') row.track_cm=(right-left)/(row.reference*Math.PI/180);
      }
    }
    if(test.length && test.every(r=>r.scale)) {
      result.control_line={shared_error_cm:summarize(test.map(r=>r.distance_error_cm)),
        per_wheel_error_cm:summarize(test.map(r=>r.individual_cm-r.reference)),
        side_gap_cm:summarize(test.map(r=>r.side_gap_cm)),
        shared_range_cm:summarize(test.map(r=>r.shared_range_cm))};
      if(test.some(r=>Math.abs(r.distance_error_cm)>Math.max(2,Math.abs(r.reference)*.03)))
        warnings.push('На контрольной прямой ошибка общего масштаба превышает 2 см или 3% по большему пределу.');
      if(test.some(r=>Math.abs(r.side_gap_cm)>Math.max(2,Math.abs(r.reference)*.04) ||
        r.shared_range_cm>Math.max(3,Math.abs(r.reference)*.06)))
        warnings.push('Колёса по-разному оценивают длину контрольной прямой.');
    }
    if(!counts(turnsA,2) || turnsA.some(r=>r.issues.length)) return result;
    const track=med(turnsA.map(r=>r.track_cm));
    if(track<10 || track>100) {
      warnings.push('Нет правдоподобной эффективной колеи для этой модели. Проверьте повороты.');
      return result;
    }
    result.track_cm=track;
    if(turnsA.some(r=>Math.abs(r.track_cm/track-1)>.08)) warnings.push('Эффективная колея меняется более чем на 8%.');
    for(const row of turns) {
      if(row.issues.length) continue;
      const [l,r]=twoSides(row.wheel_cm);
      row.heading_deg=(r-l)/track*180/Math.PI;
      row.heading_error_deg=row.heading_deg-row.reference;
    }
    if(turns.some(r=>Math.abs(r.drift_cm)>3)) warnings.push('Середина базы сместилась при повороте более чем на 3 см по расчёту.');
    if(turnsB.length && turnsB.every(r=>!r.issues.length)) {
      result.control_turn={error_deg:summarize(turnsB.map(r=>r.heading_error_deg)),
        drift_cm:summarize(turnsB.map(r=>r.drift_cm))};
      if(result.control_turn.error_deg.maxAbs>5) warnings.push('На контроле ошибка поворота больше 5°.');
    }
    return result;
  }

  function examine(inputs) {
    check(Array.isArray(inputs) && inputs.length>0 && inputs.length<=maxRuns,'Загрузите от 1 до 12 пар файлов.');
    const ids=new Set(),rows=[];
    let source;
    for(const pair of inputs) {
      const log=parse(pair.journal);
      check(!ids.has(log.run),'Повторяется код запуска '+log.run+'.');
      check(!source || source===log.source,'Нельзя смешивать примеры и измерения команды.');
      source=log.source;
      ids.add(log.run);
      const refs=readSheet(pair.sheet,log);
      log.samples.forEach((sample,i)=>rows.push(evaluate(sample,refs[i])));
    }
    const model=solve(rows);
    const status=model.warnings.length?'REPEAT':model.needed.length?'MORE_DATA':
      source==='SYNTHETIC'?'EXAMPLE_ONLY':'REVIEW_WITH_MENTOR';
    return {version:1,kind:'OFFLINE_WHEELS',source,status,order:wheels.slice(),runs:[...ids],model,rows};
  }
  T.wheels={wheels,kinds,header,reference,parse,readSheet,sheet,evaluate,examine,maxBytes,maxRuns};
})();
