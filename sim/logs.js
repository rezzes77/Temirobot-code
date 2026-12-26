/* Post-practice review. No connection to RC or file system beyond explicit browser file selection. */
(() => {
  'use strict';
  const T=window.Temi;
  const { $, e, icon, btn, option, fill, num, pct, time, clamp, fit, close, modal, message, viewIntro, reader }=T;
  const { group, subtitle, note, block, stats, info, picker }=T.layout;
  const channels={
    motor:{label:'Шасси и сбор', keys:reader.powers,unit:'доля', titles:['FL','FR','BL','BR','Сбор']},
    gate:{label:'Подача и ролики',keys:['gate_cmd','roller_left','roller_right'],unit:'доля', titles:['Заслонка','Левый','Правый']},
    tps:{label:'Скорость по энкодерам',keys:['left_tps','right_tps'],unit:'тик/с', titles:['Левый','Правый']},
    rpm:{label:'Задание скорости',keys:['roller_left','roller_right'],unit:'тик/с',titles:['Левый','Правый']},
    supply:{label:'Напряжение',keys:['voltage'],unit:'В',titles:['Батарея']},
    loop:{label:'Время такта',keys:['cycle_ms'],unit:'мс',titles:['Период']},
    frames:{label:'Возраст кадра',keys:['frame_age_ms'],unit:'мс',titles:['Кадр']},
    cargo:{label:'Границы загрузки',keys:['low','high'],unit:'шт.',titles:['Минимум','Максимум']},
    requests:{label:'Попытки и импульсы',keys:['pickup_requests','feed_requests','collected','released'],unit:'шт.',
      titles:['Сбор','Подача','Вход','Выход']}
  };
  const colors=['#ffce46','#61e7be','#ff9396','#78baff','#dda5ff'];
  const regular=Object.keys(channels);
  const health={
    cadence:{label:'Все такты с начала',keys:['p50_ms','p95_ms','p99_ms','worst_ms'],unit:'мс',
      titles:['p50','p95','p99','Макс.']},
    work:{label:'Чтение и управление',keys:['p95_work_us','worst_work_us'],unit:'мс',titles:['p95','Макс.']},
    cpu:{label:'CPU процесса RC',keys:['cpu_pct'],unit:'% ядра',titles:['Процесс']},
    heap:{label:'Память Java',keys:['heap_kib','heap_limit_kib'],unit:'МиБ',titles:['Занято','Лимит']},
    hz:{label:'Новые результаты',keys:['hz'],unit:'Гц',titles:['Приём']},
    faults:{label:'Паузы и разрывы',keys:['gaps','interruptions'],unit:'шт.',titles:['Цикл','Камера']},
    packets:{label:'Опрос камеры',keys:['new_frames','repeats','rejects'],unit:'шт.',titles:['Новые','Повторы','Отброшено']}
  };
  Object.assign(channels,health);
  const labels={POLLEN:'POLLEN',RED_NECTAR:'NECTAR красный',BLUE_NECTAR:'NECTAR синий'};
  const notices={
    LINK:'Потеряна связь с Driver Station. Перед новым запуском проверьте связь и положение механизмов.',
    PAD_CHANGED:'Изменился владелец геймпада. Проверьте назначение обоих водителей.',
    DEADLINE_OR_GAP:'Сработало ограничение времени или обнаружена задержка. Сверьте часы и число длинных пауз.',
    STALE_OR_STOP:'Разрешение на выдачу команды истекло или поступил STOP.',
    DUO_PAD_LOST:'Потерян геймпад. После восстановления связи начните новый запуск.',
    CHECK_AFTER_INTAKE:'После сбора количество нужно подтвердить вручную.',
    CHECK_AFTER_GATE:'После команды заслонке пересчитайте мячи.',
    UNKNOWN_LOAD:'Неизвестно, сколько мячей в роботе.',
    OPERATOR_TOTAL:'Количество подтверждено оператором.',
    COUNT_PENDING:'Число ожидает подтверждения.',
    LIVE_VETO:'Состояние управления изменилось во время записи.',
    USB:'Нет связи с камерой.',CLEAR:'В принятом кадре нет объектов.',
    SLOT:'Неверный номер pipeline.',SIGNATURE:'Камера передаёт другой формат.',
    EXPIRED:'Прежний кадр устарел.',STALE:'Повтор или устаревший кадр.',
    JAM:'Сработала защита от заклинивания.',TIME_LIMIT:'Сработало ограничение времени.'
  };
  const format=(v,places=0,unit='')=>Number.isFinite(v)?num(v,places)+unit:'—';
  const loadText=r=>r.low==null?'—':r.low===r.high?String(r.low):r.low+'–'+r.high;
  const stamp=ms=>Math.floor(ms/60000)+':'+String(Math.floor(ms/1000)%60).padStart(2,'0')+'.'+String(ms%1000).padStart(3,'0');
  function interlock(row) {
    if(!row?.state.startsWith('HALT_'))return '';
    const timed=/_CUT_(LEASE|CLOCK)_(-?\d{1,10})_(-?\d{1,4})_([0-8])$/.exec(row.state);
    const other=/_CUT_(LIVE|VETO|HOLD|BLOCK)_([0-8])$/.exec(row.state);
    if(!timed&&!other)return '';
    let reason;
    if(timed)reason=timed[1]==='CLOCK'?'Часы показали время раньше начала такта.':
      'Срок команды истёк. Возраст '+timed[2]+' мс при лимите '+timed[3]+' мс.';
    else reason={LIVE:'Проверка разрешения перед записью не прошла. Проверьте STOP, связь, время и геймпады.',
      VETO:'Управление изменилось во время записи.',HOLD:'Кнопка проверки отпущена.',BLOCK:'Нет разрешения на запись.'}[other[1]];
    return reason+' Вызовов до остановки в этом такте · '+(timed||other).at(-1)+'. Аварийная запись нулей считается отдельно.';
  }
  const read=(r,k,type)=>{
    if(r[k]==null) return null;
    if(type==='work') return r[k]/1000;
    if(type==='heap') return r[k]/1024;
    if(k==='roller_left'||k==='roller_right') {
      if((type==='rpm' && r.roller_unit!=='tps')||(type==='gate' && r.roller_unit==='tps')) return null;
    }
    if(k==='cycle_ms' && (!r[k] || r.state==='CLOSED')) return null;
    return r[k];
  };
  let runs=null,run=null,summary=null,idx=0,active=false,serial=0,clock=0,base=0,origin=0,
    demo=true,filename='',showProblems=false,eventOffset=0,plotArea=null;
  function drawPlot() {
    if(!active || !run || $('log').hidden) return;
    const type=$('log-channel').value,channel=channels[type];
    const {ctx:g,w,h}=fit($('log-plot'));
    const x0=61,x1=w-21,top=15,bottom=h-28;
    if(w<115 || h<60) return;
    const rows=run.rows, ms=rows[idx].ms, t0=rows[0].ms,t1=run.length;
    const x=t=>t1===t0?(x0+x1)*.5:x0+(x1-x0)*(t-t0)/(t1-t0);
    plotArea={x0,x1,t0,t1};
    let min=Infinity,max=-Infinity;
    for(const key of channel.keys) for(const r of rows) {
      const v=read(r,key,type); if(v==null) continue;
      min=Math.min(min,v);max=Math.max(max,v);
    }
    const empty=!Number.isFinite(min);
    if(type==='motor'||type==='gate') {min=-1;max=1;}
    else if(type==='cargo') {min=0;max=4;}
    else if(type==='supply') {min=Math.floor(min);max=Math.ceil(max);}
    else {min=Math.min(0,min);max=Math.max(0,max);}
    if(max===min) max=min+1;
    if(empty) {min=0;max=1;}
    const y=v=>bottom-(v-min)*(bottom-top)/(max-min);
    g.fillStyle='#152b30';g.fillRect(0,0,w,h);g.lineWidth=1;
    g.font='12px ui-monospace, monospace';g.fillStyle='#bed0d0';g.textAlign='right';
    if(!empty) for(let i=0;i<=4;i++) {
      const v=min+(max-min)*i/4,t=y(v);
      g.beginPath();g.moveTo(x0,t);g.lineTo(x1,t);g.strokeStyle=v===0?'#759192':'#30494c';g.stroke();
      g.fillText(num(v,Math.max(0,max-min<=3?2:max-min<15?1:0)),x0-8,t+4,51);
    }
    const n=t0===t1?0:w<390?2:w<660?4:6;
    for(let i=0;i<=n;i++) {
      const t=t0+(t1-t0)*i/(n||1),xx=x(t);
      g.textAlign=i===n?'right':'center';
      g.fillText(time(t),xx,bottom+19);
    }
    for(const event of summary.problems) {
      const t=x(rows[event.i].ms);g.fillStyle='#ff93968c';g.fillRect(t-1,bottom+1,3,5);
    }
    g.save(); g.beginPath();g.rect(x0-5,top-7,x1-x0+11,bottom-top+14);g.clip();
    if(empty) {
      g.fillStyle='#dbe8e6';g.font='15px system-ui';g.textAlign='center';
      g.fillText('Нет замеров в этом запуске',(x0+x1)*.5,(top+bottom)*.5,x1-x0-10);
    } else {
      // Dots are samples. No interpolation across missing RC data, even when cycle_ms is present.
      for(const [i,k] of channel.keys.entries()) {
        g.fillStyle=colors[i];
        const d=rows.length>400?2.3:4.4;
        for(const r of rows) {
          const v=read(r,k,type);if(v==null) continue;
          g.fillRect(x(r.ms)-d/2,y(v)-d/2,d,d);
        }
      }
    }
    g.fillStyle='#fff';g.fillRect(x(ms)-.7,top,1.4,bottom-top);
    if(!empty) for(const [i,k] of channel.keys.entries()) {
      const v=read(rows[idx],k,type); if(v==null) continue;
      g.beginPath();g.strokeStyle=colors[i];g.lineWidth=2;g.arc(x(ms),y(v),4+i*.8,0,Math.PI*2);g.stroke();
    }
    g.restore();
  }
  function describeSample() {
    const r=run.rows[idx],missing='—';
    const title=group('row flow',e('strong',null,r.state),e('span',{class:'tag'},(idx+1)+' / '+run.rows.length));
    const cut=interlock(r.state==='CLOSED' ? run.rows[idx-1] : r);
    const hint=[cut?'':r.reason,r.inventory,r.cam].filter(x=>x && Object.hasOwn(notices,x)).map(x=>notices[x]);
    if(cut)hint.unshift(cut);
    const current=[
      ['Причина',r.reason||missing],['Этап',r.phase],['Загрузка',loadText(r)],
      ['Вход / выход',format(r.collected)+' / '+format(r.released)],['Питание',format(r.voltage,2,' В')],
      ['Такт',format(read(r,'cycle_ms','loop'),0,' мс')],['Возраст кадра',format(r.frame_age_ms,0,' мс')]];
    if(run.extended) current.push(['Источник',r.inventory],['Связь с камерой',r.cam],
      ['Найдено',format(r.seen)],['Основная цель',labels[r.target]||missing],
      ['Центр u, v',r.target?num(r.u,3)+' · '+num(r.v,3):missing],['Уверенность',r.q!=null?pct(r.q):missing],
      ['Угол влево',format(r.left_deg,1,'°')],['Метки / начало группы',format(r.tags)+' / '+(r.cluster||missing)]);
    if(r.loops!=null) current.push(['Тактов с начала',num(r.loops)],
      ['Период p50 / p95 / p99, мс',[r.p50_ms,r.p95_ms,r.p99_ms].join(' / ')],['Длинных пауз',num(r.gaps)],
      ['Работа p95 / макс., мкс',num(r.p95_work_us)+' / '+num(r.worst_work_us)],
      ['CPU процесса',format(r.cpu_pct,0,'% ядра')],['Память Java',format(read(r,'heap_kib','heap'),1,' МиБ')],
      ['Приём результатов',format(r.hz,1,' Гц')],['Разрывы потока',format(r.interruptions)]);
    $('log-sample').replaceChildren(title,info(current));
    if(hint.length) $('log-sample').append(e('p',{class:'callout'},hint.join(' ')));
    const vector=$('log-vector'); vector.hidden=!run.extended;
    if(run.extended) {
      const suffix=r.roller_unit==='tps'?' тик/с':r.roller_unit==='power'?' (доля)':'';
      vector.replaceChildren(subtitle('Запрошенные команды',r.armed?'Допуск есть':'Без допуска'),
        info([['FL / FR',num(r.cmd_fl,3)+' / '+num(r.cmd_fr,3)],['BL / BR',num(r.cmd_bl,3)+' / '+num(r.cmd_br,3)],
          ['Сбор',num(r.cmd_intake,3)],['Заслонка',r.gate_cmd==null?'Нет команды':num(r.gate_cmd,3)],
          ['Ролики',r.roller_unit==='off'?'Выкл.':num(r.roller_left,2)+' / '+num(r.roller_right,2)+suffix],
          ['Заявки на сбор / подачу',r.pickup_requests+' / '+r.feed_requests],
          ['Ошибки записи нуля',num(r.zero_failures)],['Пропущено строк',num(r.dropped)]]),
        note('Команда не доказывает физический результат. У сервопривода без новой команды положение неизвестно.'));
    }
    const desc=r.overdue?'Ненулевая команда за границей периода. Прекратите проверку и покажите журнал наставнику.':
      r.zero_failures>0?'При остановке были ошибки записи нуля. Перед следующим запуском разберите их с наставником.':'';
    message($('log-warning'),desc);
  }
  function describeChannel() {
    const type=$('log-channel').value,channel=channels[type],r=run.rows[idx];
    $('log-legend').replaceChildren(...channel.keys.map((k,i)=>{
      const dot=e('i',{class:'dot'});dot.style.backgroundColor=colors[i];
      const v=read(r,k,type);
      const digits=['motor','gate','work'].includes(type)?3:type==='supply'?2:['hz','heap'].includes(type)?1:0;
      return e('span',null,dot,channel.titles[i],e('b',null,format(v,digits)));
    }),e('span',{class:'log-unit'},channel.unit));
    const p=$('log-explain');
    p.textContent=({
      cadence:'Перцентили и максимум по всем тактам с начала запуска. Первый такт не имеет предыдущего.',
      work:'Время от начала чтения до окончания проверки и выдачи команд. Без записи CSV и вывода телеметрии.',
      cpu:'Процесс Robot Controller со всеми его потоками. 100% соответствует времени одного ядра. Значение может быть выше.',
      heap:'Оценка занятой памяти в куче Java. Сюда не входят нативные буферы камеры.',
      hz:'Новые принятые результаты в секунду. Для расчёта нужно хотя бы 500 мс между замерами. Частота сенсора может отличаться.',
      faults:'Превышения допустимого интервала цикла и прерывания уже работающего потока с начала запуска.',
      packets:'Накопленные счётчики с момента START. Замёрзший результат может быть одновременно повторным и отброшенным.'
    })[type]||'Точки показывают сохранённые отсчёты. Пропуски остаются пустыми.';
    p.textContent+=Object.hasOwn(health,type)?' Нажмите на точку для перехода к замеру.':' Нажмите на график для перехода к ближайшей строке.';
    drawPlot();
  }
  function setIndex(i) {
    idx=clamp(i,0,run.rows.length-1);
    const t=stamp(run.rows[idx].ms);
    $('log-now').textContent=t;
    $('log-slide').value=String(idx);
    $('log-slide').setAttribute('aria-valuetext',t+' · '+run.rows[idx].state);
    $('log-back').disabled=idx===0;$('log-next').disabled=idx===run.rows.length-1;
    for(const a of document.querySelectorAll('#log-events button[data-row]')) {
      a.classList.toggle('past',Number(a.dataset.row)===idx);
    }
    describeSample();describeChannel();
  }
  function stop() {
    if(!clock) return;
    clearInterval(clock);clock=0;
    $('log-play').replaceChildren(icon('play'));$('log-play').setAttribute('aria-label','Пуск');
  }
  function chooseIndex(i) { stop();setIndex(i); }
  function replay() {
    if(clock) { stop();return; }
    if(run.rows.length<2) return;
    if(idx===run.rows.length-1) setIndex(0);
    base=performance.now(); origin=run.rows[idx].ms;
    $('log-play').replaceChildren(icon('pause'));$('log-play').setAttribute('aria-label','Пауза');
    clock=setInterval(()=>{
      const until=origin+(performance.now()-base)*Number($('log-speed').value);
      let next=idx;
      while(next+1<run.rows.length && run.rows[next+1].ms<=until) next++;
      if(next!==idx) setIndex(next);
      if(idx===run.rows.length-1) stop();
    },40);
  }
  function eventList() {
    const total=showProblems?summary.problems:summary.events;
    const chunk=40, from=eventOffset*chunk;
    const buttons=total.slice(from,from+chunk).map(({i,issue})=>{
      const r=run.rows[i];
      return e('button',{class:'event'+(issue?' alert':'')+(idx===i?' past':''),'data-row':i,onclick:()=>chooseIndex(i)},
        e('time',null,stamp(r.ms)),e('span',null,r.state,e('small',null,[r.reason,r.cam].filter(Boolean).join(' · '))));
    });
    const list=$('log-events');
    list.replaceChildren(...(buttons.length?buttons:[note('В этом запуске нет таких отметок.')]));
    list.scrollTop=0;
    const pages=$('log-pagination');
    pages.hidden=total.length<=chunk;
    const prev=btn('Раньше',()=>{eventOffset--;eventList();},'btn quiet');
    const next=btn('Позже',()=>{eventOffset++;eventList();},'btn quiet');
    prev.disabled=!from;next.disabled=from+chunk>=total.length;
    pages.replaceChildren(prev,e('span',null,(from+1)+'–'+Math.min(total.length,from+chunk)+' из '+total.length),next);
    $('log-filter').replaceChildren(showProblems?'Все изменения':'Замечания · '+summary.problems.length);
    $('log-filter').setAttribute('aria-pressed',String(showProblems));
  }
  function describeRun() {
    const s=summary,n=s.nature;
    const status={
      legacy:'Старый формат. Команды, ошибки записи нуля и CLOSED не сохранялись.',
      failed:'CLOSED содержит ошибки записи нуля. Проверьте остановку с наставником.',
      truncated:'В конце нет CLOSED. Проверить запись нулевой команды по файлу нельзя.',
      closed:'Есть CLOSED. В файле записан запрос нулевых выходов без ошибок записи.'
    };
    const final=s.final;
    const more=(s.late?' Есть команды после лимита времени.':'')+(final.dropped?' Пропущено строк при записи — '+final.dropped+'.':'');
    const warning=['failed','truncated'].includes(n)||s.late;
    $('log-summary').replaceChildren(stats([['Строк в запуске',num(run.rows.length)],['Последняя запись',stamp(final.ms)],
      ['p95 такта, мс',num(s.p95)],['Максимум, мс',num(s.max)],['Загрузка неясна',num(s.unknown)]]),
      e('p',{class:warning?'error':'callout'},status[n]+more+' Физическую остановку подтверждает наблюдатель.'));
    if(s.sample) {
      const r=s.sample;
      $('log-summary').append(note('Статистика по всем тактам до '+stamp(r.ms)+'. Всего '+num(r.loops)+
          ', длинных пауз '+num(r.gaps)+', разрывов потока камеры '+format(r.interruptions)+'.'));
    } else $('log-summary').append(note('p95 и максимум по сохранённым ненулевым интервалам. Между строками могли быть другие задержки.'));
  }
  function selectRun() {
    stop();run=runs.get($('log-run').value);summary=reader.summary(run);showProblems=false;eventOffset=idx=0;
    const source=demo?'Синтетический пример':run.id.startsWith('SIM_')?'Локальный файл · Синтетический пример':'Локальный файл';
    $('log-info').textContent=source+' · '+filename+' · '+run.profile+' · '+run.phase;
    $('log-slide').max=run.rows.length-1;
    $('log-play').disabled=$('log-slide').disabled=run.rows.length<2;
    const types=run.profiled?Object.keys(channels):run.extended?regular:['supply','tps','loop','frames','cargo'];
    const current=$('log-channel').value;
    fill($('log-channel'),Object.fromEntries(types.map(k=>[k,channels[k].label])));
    if(types.includes(current)) $('log-channel').value=current;
    else if(run.profiled) $('log-channel').value='cadence';
    describeRun();eventList();setIndex(0);
  }
  function load(text,name,synthetic) {
    const parsed=reader.parse(text);
    serial++;
    stop(); runs=parsed;filename=name;demo=synthetic;
    $('log-run').replaceChildren(...[...runs.keys()].map(k=>option(k,k)));
    $('log-channel').replaceChildren();
    message($('log-error'));selectRun();
  }
  function example(id) {
    serial++;
    load(window.TEMIROBOT_DEMO[id],id+'.csv',true);
  }
  function control(id,label,code,fn) {
    return e('button',{id,class:code==='play'?'icon go':'icon dark','aria-label':label,title:label,onclick:fn},icon(code));
  }
  T.modules.log={init(){
    const file=e('input',{id:'log-file',type:'file',accept:'.csv,text/csv',hidden:true});
    file.onchange=async()=>{
      const f=file.files[0];file.value='';if(!f) return;
      stop();const seq=++serial;
      try {
        if(f.size>reader.limit) throw new Error('Размер CSV превышает 8 МиБ.');
        const text=await f.text(); if(seq===serial) load(text,f.name,false);
      } catch(err) {
        if(seq===serial) message($('log-error'),err.message+' Предыдущий журнал оставлен открытым.');
      }
    };
    const select=picker('log-run','Запуск',{},selectRun),ch=picker('log-channel','График',{},describeChannel);
    const plot=e('canvas',{id:'log-plot',role:'img','aria-label':'Измеренные точки выбранного канала по времени. Для перехода используйте ползунок.'});
    plot.onpointerdown=ev=>{
      if(!plotArea || ev.button!==0) return;
      const {x0,x1,t0,t1}=plotArea;
      const at=t0+clamp((ev.clientX-plot.getBoundingClientRect().left-x0)/(x1-x0),0,1)*(t1-t0);
      const key=$('log-channel').value;
      let best=-1;
      for(let i=0;i<run.rows.length;i++) {
        if(Object.hasOwn(health,key) && !channels[key].keys.some(k=>run.rows[i][k]!=null)) continue;
        if(best===-1 || Math.abs(run.rows[i].ms-at)<=Math.abs(run.rows[best].ms-at)) best=i;
      }
      if(best!==-1) chooseIndex(best);
    };
    const scrub=group('log-scrub',control('log-back','Строка назад','prev',()=>chooseIndex(idx-1)),
      control('log-play','Пуск','play',replay),control('log-next','Строка вперёд','next',()=>chooseIndex(idx+1)),
      e('input',{id:'log-slide',type:'range',min:0,max:0,step:1,'aria-label':'Строка журнала',oninput:ev=>chooseIndex(Number(ev.target.value))}),
      e('output',{id:'log-now',for:'log-slide'}),
      e('select',{id:'log-speed','aria-label':'Скорость журнала',onchange:()=>{base=performance.now();origin=run.rows[idx].ms;}},
        ...[1,2,4,8,16].map(v=>option(v,v+'×'))));
    const filter=btn('Замечания',()=>{showProblems=!showProblems;eventOffset=0;eventList();},'link');filter.id='log-filter';
    $('log').append(viewIntro('Журнал робота','Откройте CSV после тренировки. Данные остаются в этой вкладке.','Recorder · 15, 39 или 54 поля'),
      group('actions',file,btn('Открыть CSV',()=>{stop();file.click();},'btn primary','folder'),
        e('a',{href:'#practice',class:'btn outline',id:'to-practice'},icon('compare'),'Наблюдатель A/B'),
        e('a',{href:'#optics',class:'btn outline',id:'to-optics'},icon('camera'),'Limelight'),
        e('a',{href:'#wheels',class:'btn outline',id:'to-wheel-log'},icon('route'),'Энкодеры'),
        e('a',{href:'#wiring',class:'btn outline',id:'to-wiring'},icon('layers'),'Схема XML'),
        btn('Пример Duo',()=>example('duo')),btn('Цикл и CPU',()=>example('health')),btn('Старый формат',()=>example('robot'))),
      e('p',{id:'log-error',class:'error',role:'alert',hidden:true}),
      group('fields',select,ch,e('strong',{id:'log-info',class:'note'})),
      e('div',{id:'log-summary',class:'stack'}),e('p',{id:'log-warning',class:'error',role:'alert',hidden:true}),
      group('two-wide log-grid',group('stack',group('log-scene',group('log-head',e('div',{id:'log-legend'})),plot,scrub),
        e('p',{id:'log-explain',class:'note'}),
        block(group('row flow',e('h3',null,'Изменения'),filter),e('div',{id:'log-events'}),
          e('div',{id:'log-pagination',class:'row flow'}),note('Замечания включают потерю связи, отказы и ошибки. Код причины нужно сопоставить с тем, что видел наставник.'))),
        group('stack',e('section',{id:'log-sample',class:'block'}),e('section',{id:'log-vector',class:'block'}))));
    new ResizeObserver(drawPlot).observe(plot);
    addEventListener('temi:pause',stop);
    document.addEventListener('visibilitychange',()=>{if(document.hidden) stop();});
    example('duo');
  },show(){active=true;drawPlot();},hide(){active=false;stop();},load};
})();
