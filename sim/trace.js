/* Offline numerical trace reader. These files cannot be played into a hardware path. */
(() => {
  'use strict';
  const kinds=['POLLEN','RED_NECTAR','BLUE_NECTAR'];
  const groups=[30,34,38,42];
  const states=['SINGLE','NO_POSE','GEOMETRY','TRACKING','MOVING','REACQUIRE','STABLE'];
  const maxBytes=4*1024*1024, maxRows=16000;
  const ok=(condition,msg)=>{ if(!condition) throw new Error(msg); };
  const between=(x,a,b)=>Number.isFinite(x) && x>=a && x<=b;
  const int=(x,a,b=1e7)=>Number.isSafeInteger(x) && x>=a && x<=b;
  const list=(x,n)=>Array.isArray(x) && x.length===n;
  const symbol=x=>typeof x==='string' && /^[A-Za-z0-9_]{1,64}$/.test(x);
  const bool=x=>typeof x==='boolean';
  const shape=(row,keys)=>{
    ok(row && Object.getPrototypeOf(row)===Object.prototype &&
      Object.keys(row).length===keys.length && keys.every(k=>Object.hasOwn(row,k)),'Другая структура записи');
  };
  function header(h) {
    shape(h,['version','run','source','mode','slot','ttl','hz']);
    ok(h.version===1 && ['COLORS','APRILTAG'].includes(h.mode) && symbol(h.run),'Нужен журнал Limelight версии 1');
    ok(h.source==='FIELD'?/^V[a-z0-9]{1,24}$/.test(h.run):
       h.source==='SYNTHETIC' && /^SIM_[A-Z0-9_]{1,36}$/.test(h.run),'Неизвестный источник наблюдений');
    ok(int(h.slot,1,8) && int(h.ttl,50,400) && int(h.hz,5,50) && h.ttl*h.hz>=1500,'Проверьте слот, частоту и срок кадра');
  }
  function colors(r) {
    ok(list(r.colors,8),'Ошибочная сводка цветов');
    const [seq,w,h,flags,total,...counts]=r.colors;
    const compact=w===0 && h===0;
    ok(int(seq,1,1e6) && [0,4].includes(flags) && int(total,0,12),'Неверный номер кадра, флаг или число мячей');
    if(compact) ok(!flags && counts.every(x=>x===-1),'Повреждён краткий пакет');
    else ok(int(w,80,4096) && int(h,60,4096) && counts.every(x=>int(x,0,total))
            && counts.reduce((a,b)=>a+b,0)===total,'Размер кадра или сумма P/R/B не сходятся');
    ok(list(r.targets,Math.min(compact?1:4,total)),'Потеряны координаты объектов');
    const positions=new Set();
    for(const target of r.targets) {
      ok(list(target,7),'Неверная длина записи объекта');
      const [type,u,v,d,q,left,up]=target;
      ok(kinds.includes(type) && between(u,0,1) && u>0 && u<1 && between(v,0,1) && v>0 && v<1 &&
        between(q,.5,1) && between(d,0,.561) && d>0,'Неверный класс, диаметр, координаты или Q');
      if(!compact) {
        ok(--counts[kinds.indexOf(type)]>=0,'Показанных объектов больше общего числа в классе');
        ok(between(u*w,.499, w-.499) && between(v*h,.499,h-.499) && d*w>=5.499,'Выход за границы изображения');
      }
      const key=u+' '+v;
      ok(!positions.has(key),'Совпадают центры объектов');
      positions.add(key);
      ok(left===null && up===null || !compact && between(left,-180,180) && between(up,-180,180),'Неверные углы');
    }
    ok(r.evidence===(r.valid && !compact && flags===0 && total>0 && total<=4),'Не сходится признак свежей цели');
    const expected=compact?'8_VALUES_PREVIEW':flags?'BLUE_UNCERTAIN':total>4?'TOP_4_ONLY':
      total===0?'CLEAR':!r.valid?'SDK_V0_PREVIEW':'COLORS';
    ok(r.status===expected,'Статус противоречит составу пакета');
  }
  function tags(r) {
    ok(!r.evidence && Array.isArray(r.tags) && r.tags.length<=16 && Array.isArray(r.clusters) &&
      r.clusters.length<=4,'Неверное число меток или групп');
    ok(r.valid===!!r.tags.length && r.status===(r.tags.length?'RELATIVE_ONLY':'NO_TAG'),'Статус противоречит наличию меток');
    const mask=new Map();
    for(const t of r.tags) {
      ok(list(t,9),'Неверная длина записи AprilTag');
      const [id,x,y,u,v,area,a,b,z]=t;
      ok(int(id,30,45),'ID вне диапазона BIOBUZZ');
      const first=30+4*Math.floor((id-30)/4), bit=1<<(id-first);
      ok(!((mask.get(first)||0)&bit),'Один ID встречается дважды');
      mask.set(first,(mask.get(first)||0)|bit);
      ok((x===null && y===null || between(x,0,4096) && between(y,0,4096)) &&
        between(u,-4096,4096) && between(v,-4096,4096) && between(area,0,100) && area>0,'Координаты или площадь метки');
      ok(between(a,-600,600) && between(b,-600,600) && between(z,0,600) &&
         (z>0 || a===0 && b===0),'Недопустимое положение метки');
    }
    for(const cluster of r.clusters) {
      ok(list(cluster,9),'Неверная длина записи группы');
      const [first,m,state,right,down,depth,roll,error,q]=cluster;
      ok(groups.includes(first) && mask.get(first)===m && int(m,1,15) && states.includes(state),'Группа не согласована с ID');
      mask.delete(first);
      const visible=m.toString(2).split('1').length-1;
      const positioned=!['NO_POSE','SINGLE','GEOMETRY'].includes(state);
      const noPose=r.tags.some(t=>t[0]>=first && t[0]<first+4 && !t[8]);
      ok(noPose===(state==='NO_POSE') && (visible===1 && !noPose)===(state==='SINGLE'),'Несовместимые число меток и состояние позы');
      if(positioned) {
        ok(visible>=2 && between(right,-625,625) && between(down,-625,625) && between(depth,0,600) && depth>0 &&
          between(roll,-180,180) && between(error,0,6),'Проверьте центр, наклон и невязку группы');
      } else ok([right,down,depth,roll,error].every(x=>x===null),'Лишний центр без позы');
      ok(between(q,0,1) && Math.abs(q-(state==='STABLE'?visible/4*(1-error/6):0))<1e-6,'Неверный показатель Q группы');
    }
    ok(mask.size===0,'Отсутствует группа меток');
  }
  const common=['ms','type','status','actual','stats','lost'];
  function record(h,r,prev) {
    ok(r && ['FRAME','STATE','END'].includes(r.type),'Неизвестный вид строки');
    const frame=r.type==='FRAME',color=h.mode==='COLORS';
    const fields=frame?['time','valid','evidence',...(color?['colors','targets']:['tags','clusters'])]:
      r.type==='END'?['full','error']:[];
    shape(r,[...common,...fields]);
    ok(int(r.ms,0,600000) && symbol(r.status) && int(r.actual,-2147483648,2147483647) &&
      list(r.stats,9) && int(r.lost,0),'Недопустимое время, слот или счётчики');
    const [frames,repeats,rejects,lost,gap,p50,p95,pipeline,parse]=r.stats;
    // A new packet after a long gap can re-prime the stream without any rejected reads.
    ok([frames,repeats,rejects,lost].every(n=>int(n,0)) && lost<=frames,'Не сходится число разрывов');
    ok(!frames?[gap,p50,p95,pipeline,parse].every(n=>n===-1):
      int(gap,0,r.ms) && int(p50,0,h.ttl-1) && int(p95,p50,h.ttl-1) &&
        int(pipeline,0,p95) && int(parse,0,p95),'Неверная статистика задержек');
    ok(!prev || (prev.type!=='END' && r.ms>=prev.ms && r.lost>=prev.lost &&
      r.stats.slice(0,5).every((n,i)=>n>=prev.stats[i])),'Запись после конца или обратный порядок');
    const delta=frames-(prev?.stats[0]??0), missing=r.lost-(prev?.lost??0);
    ok(delta>=Number(frame) && delta<=Number(frame)+missing,'Число кадров расходится со счётчиками');
    if(r.type==='END') {
      ok(bool(r.full) && bool(r.error) && (!r.full || r.lost>0) && ['OFF','STOP_FAILED'].includes(r.status) &&
        r.actual===-1,'Неверная последняя строка');
    }
    if(!frame) return;
    ok(r.actual===h.slot && list(r.time,4) && bool(r.valid) && bool(r.evidence),'Иной слот или нет времени');
    const [age,cl,tl,decode]=r.time;
    ok(int(age,0,h.ttl-1) && [cl,tl,decode].every(x=>between(x,0,age)) &&
      cl+tl+decode<=age+1e-6,'Просроченный кадр или противоречивые задержки');
    if(color) colors(r); else tags(r);
  }

  // A filtered-out row still supersedes the previous observation. Use receipt time minus
  // capture age, exactly as FrameGate does, even when no STATE row arrived during a stall.
  function holdUntil(log,i) {
    const row=log.rows[i];
    return row.time?Math.min(row.ms+log.h.ttl-row.time[0],log.rows[i+1]?.ms??Infinity):row.ms;
  }

  // Reconstruct each rolling p50/p95 and inter-frame gap until the first skipped log row.
  function clock(h) {
    const bins=[0,1,2].map(()=>new Uint32Array(h.ttl));
    const q=(idx,p,n)=>{
      let rank=Math.ceil(n*p/100);
      for(let i=0;i<h.ttl;i++) if((rank-=bins[idx][i])<=0) return i;
      return -1;
    };
    let last=-1,gap=0;
    return r=>{
      const n=r.stats[0];
      if(!n || r.lost) return;
      if(last>=0) gap=Math.max(gap,r.ms-last);
      if(r.time) {
        const [age,cl,tl,decode]=r.time;
        bins[0][age]++; bins[1][Math.ceil(cl+tl)]++; bins[2][Math.ceil(decode)]++;
        last=r.ms;
      }
      const check=[gap,q(0,50,n),q(0,95,n),q(1,95,n),q(2,95,n)];
      ok(check.every((x,i)=>x===r.stats[i+4]),'Замеры не подтверждают сводку времени');
    };
  }

  function parse(text) {
    ok(typeof text==='string' && text.length>0 && text.length<=maxBytes &&
      !/[^\x20-\x7e\r\n]/.test(text),'Ожидается числовой журнал .jsonl объёмом до 4 МиБ');
    const lines=text.trimEnd().split(/\r?\n/,maxRows+2);
    ok(lines.length>=2 && lines.length<=maxRows+1,'Нужен заголовок и 1–16 000 записей');
    const rows=[];
    let h,prev,lastFrame,verifyTime;
    for(let i=0;i<lines.length;i++) {
      try {
        ok(lines[i].length>0 && lines[i].length<=8192,'Некорректная длина строки');
        const r=JSON.parse(lines[i]);
        if(!i) { header(r); h=r; verifyTime=clock(h); continue; }
        record(h,r,prev);
        verifyTime(r);
        if(r.type==='FRAME') {
          if(lastFrame) ok(r.ms-lastFrame.ms>=Math.floor(1000/h.hz),'Кадры идут чаще опроса');
          lastFrame=r;
        }
        rows.push(r);
        prev=r;
      } catch(err) {
        const reason=err instanceof SyntaxError?'Нарушен формат JSON':err.message;
        throw new Error(`Строка ${i+1}. ${reason}.`);
      }
    }
    const frames=rows.filter(r=>r.type==='FRAME'), end=rows.at(-1);
    const warnings=[];
    if(end.type!=='END') warnings.push('Нет END. Запись не завершена.');
    if(end.full) warnings.push('Достигнут предел размера.');
    if(end.lost) warnings.push('Потеряно записей при сохранении — '+end.lost+'.');
    if(end.error) warnings.push('Ошибка записи на Hub.');
    if(end.status==='STOP_FAILED') warnings.push('Закрытие опроса не подтверждено.');
    if(!frames.length) warnings.push('Нет сохранённых новых кадров.');
    const rate=frames.length>=2 && !end.lost ? 1000*(frames.length-1)/(frames.at(-1).ms-frames[0].ms) : null;
    const first=rows.findIndex(r=>r.type==='FRAME' && (r.evidence || r.clusters?.some(c=>c[2]==='STABLE')));
    const fallback=rows.findIndex(r=>r.type==='FRAME');
    return {h,rows,frames,end,warnings,rate,selected:first>=0?first:Math.max(0,fallback)};
  }

  // Cells are validated numbers, booleans, or fixed-alphabet codes from the trace.
  const columns=('run source mode ms event status accepted repeats rejected interruptions lost expected_slot actual_slot '+
    'age_ms cl_ms tl_ms parse_ms valid evidence seq width height flags total pollen red blue '+
    'item index state u v x_px y_px diameter_width diameter_px q left_deg up_deg '+
    'cross_x_px cross_y_px area_pct right_cm down_cm forward_cm mask roll_deg residual_cm').split(' ');
  function csv({h,rows}) {
    const lines=[columns.join(',')];
    for(const r of rows) {
      const head=[h.run,h.source,h.mode,r.ms,r.type,r.status,...r.stats.slice(0,4),r.lost,h.slot,r.actual,
        ...(r.time||Array(4)),r.valid,r.evidence,...(r.colors||Array(8))];
      const append=values=>{
        const row=head.concat(values);
        ok(row.length<=columns.length,'Ошибка при экспорте столбцов');
        row.length=columns.length;
        lines.push(row.join(','));
      };
      if(r.targets?.length) {
        const [,w,height]=r.colors;
        r.targets.forEach(([kind,u,v,d,q,left,up],j)=>
          append([kind,j+1,null,u,v,w?u*w-.5:null,height?v*height-.5:null,d,w?d*w:null,q,left,up]));
      } else if(r.tags?.length) {
        for(const [id,x,y,u,v,area,a,b,z] of r.tags)
          append(['TAG',id,null,null,null,x,y,...Array(5),u,v,area,...(z>0?[a,b,z]:[])]);
        for(const [first,mask,state,a,b,z,roll,err,q] of r.clusters)
          append(['CLUSTER',first,state,...Array(6),q,...Array(5),a,b,z,mask,roll,err]);
      } else append([]);
    }
    return lines.join('\r\n')+'\r\n';
  }

  window.Temi.trace={parse,csv,holdUntil,maxBytes,columns,kinds,states};
})();
