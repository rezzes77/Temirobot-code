/* BB9.5 field exercise. Only saved response samples, no connection to the controller. */
(() => {
  'use strict';
  const T=window.Temi;
  const {e,btn,pair,option,viewIntro,icon,clamp,fit,num,pct,message,save,black:B}=T;
  const el=id=>T.$('bb-'+id);
  const group=(style,...nodes)=>e('div',{class:style},...nodes);
  const action=(id,label,fn,kind='btn outline',symbol)=>{
    const button=btn(label,fn,kind,symbol);
    button.id='bb-'+id;
    return button;
  };
  const code={FORMAT:'Ответ другого формата',VALUE:'Ошибка чисел',BAD_PACKET:'Повреждённый пакет',
    WRONG_SLOT:'Другой слот',STALE:'Задержка больше 220 мс',FROZEN:'Кадр завис',REPEATED:'Повтор',
    OUT_OF_ORDER:'Нарушен порядок',WAIT_NEXT:'Прогрев',INVALID_TARGET:'Только просмотр',
    LAB_ONLY:'D · только просмотр',DETECTED:'Цели с v=1',CLEAR:'Целей нет'};
  const scenes=[
    ['Дальний мяч',1,6,'При плавном сдвиге мяч виден. На опросах 9–16 изображение быстро сдвигается, и второе наблюдение не подтверждает первое. После остановки мяч находится снова.'],
    ['Два мяча',2,12,'На фоне тёмных предметов видны два перфорированных мяча. Экран показывает их диаметр и углы в системе координат камеры. Номера относятся только к текущему кадру.'],
    ['Одни помехи',0,26,'На поле нет мячей. В опросах 27–30 текстура небольшого диска с бликом проходит проверку формы. После его исчезновения прежняя точка сразу убирается.']
  ];
  const expected=()=>el('expected').value===''?null:Number(el('expected').value);
  const angle=v=>v===null?'—':num(v,2)+'°';
  const sample=(x,u)=>Number.isFinite(x)?num(x,1)+' '+u:'—';
  let log,index=0,revision=0;
  const mismatch=r=>r.usable&&expected()!==null&&r.points.length!==expected();
  const status=r=>!r.usable&&r.state==='INVALID_TARGET'?'Прогрев':code[r.state];

  // A point schematic with the camera aspect ratio and the actual measured radii.
  function plot() {
    if(!log||T.$('black').hidden) return;
    const row=log.rows[index],{ctx:c,w,h}=fit(el('plot'));
    if(!w||!h) return;
    c.clearRect(0,0,w,h);
    const ratio=(row.w||4)/(row.h||3);
    const width=Math.min(w-30,(h-18)*ratio),height=width/ratio,a=(w-width)/2,b=(h-height)/2;
    c.fillStyle='#173d62';c.fillRect(a,b,width,height);
    c.strokeStyle='#416485';c.lineWidth=1;
    for(let i=0;i<=8;i++) {
      const x=a+i*width/8;
      c.beginPath();c.moveTo(x,b);c.lineTo(x,b+height);c.stroke();
    }
    for(let i=0;i<=6;i++) {
      const y=b+i*height/6;
      c.beginPath();c.moveTo(a,y);c.lineTo(a+width,y);c.stroke();
    }
    c.strokeStyle='#b2d1ed';c.lineWidth=1.5;
    c.beginPath();c.moveTo(w/2-8,h/2);c.lineTo(w/2+8,h/2);c.moveTo(w/2,h/2-8);c.lineTo(w/2,h/2+8);c.stroke();
    c.textBaseline='middle';c.textAlign='center';c.font='600 13px system-ui';
    if(!row.points.length) {
      c.fillStyle='#eff7ff';
      c.fillText(row.usable?'Нет наблюдений':status(row),w/2,h/2+34,w-40);
    }
    for(const [i,p] of row.points.entries()) {
      const x=a+(p.x+1)*width/2,y=b+p.y*height,r=p.d*width/2;
      c.save();c.beginPath();c.rect(a,b,width,height);c.clip();
      c.beginPath();c.arc(x,y,r,0,2*Math.PI);c.fillStyle='#101c28';c.fill();
      c.lineWidth=2;c.strokeStyle=i===0?'#ffcd3b':'#e0f6ff';c.stroke();
      c.restore();
      const x0=clamp(x+r+13,14,w-14),y0=clamp(y-r-12,14,h-14);
      c.fillStyle=c.strokeStyle=i===0?'#ffcd3b':'#e0f6ff';
      c.beginPath();c.moveTo(x+r*.7,y-r*.7);c.lineTo(x0,y0);c.stroke();
      c.beginPath();c.arc(x0,y0,10,0,2*Math.PI);c.fill();
      c.fillStyle='#10232e';c.fillText(String(i+1),x0,y0);
    }
    el('plot').setAttribute('aria-label',row.usable?'На схеме целей '+row.points.length:status(row));
    const band=fit(el('bars')),g=band.ctx;
    g.clearRect(0,0,band.w,band.h);
    const gap=band.w/log.rows.length,top=Math.max(1,...log.rows.map(r=>r.points.length),expected()??0);
    for(const [i,r] of log.rows.entries()) {
      const bar=6+(band.h-19)*r.points.length/top;
      g.fillStyle=!r.usable?'#869597':mismatch(r)?'#ffab79':'#79d3c1';
      g.fillRect(i*gap,band.h-bar,Math.max(.5,gap-Math.min(2,gap*.15)),bar);
    }
    g.fillStyle='#ffcd3b';
    g.fillRect(index*gap,0,Math.max(2,gap-1),5);
  }

  function show(idx) {
    if(!log) return;
    index=clamp(idx,0,log.total-1);
    const r=log.rows[index];
    el('range').value=String(index);
    el('prev').disabled=!index;
    el('next').disabled=index===log.total-1;
    el('poll').textContent=(index+1)+' / '+log.total;
    el('time').textContent=num(r.t/1000,2)+' с';
    el('state').textContent=status(r);
    el('count').textContent=r.usable?'Видно '+r.points.length:'Нет свежего замера';
    el('subtitle').textContent='Слот '+log.slot+(r.seq?'  ·  Кадр '+r.seq+'  ·  '+r.w+' × '+r.h:'');
    const target=el('points');
    target.replaceChildren();
    if(!r.usable) target.append(e('p',{class:'note'},'Предыдущие координаты сброшены. Этот опрос исключён из сравнения.'));
    else if(!r.points.length) target.append(e('p',{class:'note'},'Скрипт не передал целей в текущем ответе.'));
    else {
      const table=e('table',{class:'table','aria-label':'Координаты кандидатов'},
        e('thead',null,e('tr',null,...['№','X, пикс.','Y, пикс.','Ø, пикс.','Влево','Вверх'].map(s=>e('th',{scope:'col'},s)))),
        e('tbody',null,...r.points.map((p,i)=>e('tr',null,e('th',{scope:'row'},String(i+1)),
          ...[num(p.cx,1),num(p.cy,1),num(p.diameter,1),angle(p.left),angle(p.up)].map(v=>e('td',null,v))))));
      target.append(group('table-scroll',table),e('p',{class:'note'},
        'Начало координат в левом верхнем углу. X растёт вправо, Y вниз. Знак плюс у углов означает влево и вверх. Номер цели может измениться в следующем кадре.'));
    }
    plot();
  }

  function summarize() {
    const n=expected();
    const report=el('comparison');
    report.replaceChildren();
    if(n===null) report.append(e('p',{class:'note'},'Для сравнения задайте число видимых мячей. Оно должно быть постоянным во время записи.'));
    else {
      const counts=B.compare(log,n);
      report.append(e('dl',{class:'info-grid'},pair('Число совпало',counts.same+' из '+log.fresh+' · '+pct(counts.fraction)),
        pair('Опросов с избытком',counts.over),pair('Опросов с недостачей',counts.under),
        pair('Пропусков подряд',counts.maxMiss),pair('Не вошло в сравнение',counts.missing)));
    }
    el('jump').disabled=n===null||!log.rows.some(mismatch);
    plot();
  }

  function load(text,name,which=null) {
    const updated=B.parse(text);
    log=updated;
    const demo=which===null?null:scenes[which];
    el('expected').value=demo?String(demo[1]):'';
    el('example').value=demo?String(which):'';
    el('file-name').textContent=name;
    el('info').textContent=log.lab?'BB9.6D-LAB · формат 7496. Все точки доступны только для разбора на компьютере, даже при v=1. Робот не принимает этот формат.':
      demo?demo[3]:log.synthetic?'Учебные данные. Задержки и FPS камеры не измерялись.':
      log.archive?'Числа из предыдущей записи с камеры. Нет измерения времени опроса.':
      'Запись с Mac. Частота USB-опроса и FPS камеры измеряются отдельно. Неизвестна задержка между экспозицией и чтением на настоящем роботе.';
    el('metrics').replaceChildren(pair('Учтено опросов',log.fresh+' / '+log.total),
      pair('Наблюдения',log.observed),pair('С целями при v=0',log.v0),
      pair(log.lab?'Допущено к управлению':'Цели при v=1',log.accepted),pair('FPS камеры',num(log.fps,1)));
    el('timing').replaceChildren(pair('Опрос на Mac',sample(log.sampleHz,'Гц')),pair('Захват',sample(log.cl,'мс')),
      pair('Обработка',sample(log.tl,'мс')));
    el('range').max=String(log.total-1);
    message(el('error'));
    const first=log.rows.findIndex(r=>r.usable&&r.points.length);
    show(demo?demo[2]:Math.max(0,first));
    summarize();
  }

  const example=i=>{
    revision++;
    load(window.TEMIROBOT_DEMO['bb95_'+(i+1)],'Учебная серия · '+scenes[i][0],i);
  };
  function jump() {
    for(let step=1;step<=log.total;step++) {
      const at=(index+step)%log.total;
      if(mismatch(log.rows[at])) { show(at); return; }
    }
  }
  async function openFile(event) {
    const file=event.target.files[0];
    event.target.value='';
    if(!file) return;
    const token=++revision;
    try {
      if(file.size>B.maxBytes) throw new Error('Файл больше 1 МиБ.');
      const text=await file.text();
      if(token===revision) load(text,file.name);
    } catch(error) {
      if(token===revision) message(el('error'),error.message+' На экране осталась предыдущая запись.');
    }
  }

  T.modules.black={init(){
    const input=e('input',{type:'file',accept:'.jsonl,.ndjson',id:'bb-file',onchange:openFile,hidden:true});
    const plotEl=e('canvas',{id:'bb-plot',role:'img'});
    const bars=e('canvas',{id:'bb-bars',role:'img','aria-label':'Число наблюдений в каждом опросе',
      onpointerdown:ev=>{
        if(!log||ev.button!==0) return;
        const box=bars.getBoundingClientRect();
        show(Math.floor(log.total*(ev.clientX-box.left)/box.width));
      }});
    const stage=group('bb-screen',
      group('row',e('strong',{id:'bb-count'}),e('span',{id:'bb-state'})),
      plotEl,group('row',e('span',{id:'bb-subtitle'}),e('span',{id:'bb-time'})),bars,
      group('row bb-scrub',action('prev','',()=>show(index-1),'icon','prev'),
        e('input',{type:'range',min:0,max:34,step:1,id:'bb-range','aria-label':'Опрос камеры',oninput:ev=>show(+ev.target.value)}),
        action('next','',()=>show(index+1),'icon','next'),e('output',{id:'bb-poll',for:'bb-range'})));
    const controls=group('actions',input,
      action('open','Открыть JSONL',()=>input.click(),'btn primary','folder'),
      e('label',{class:'bb-select'},'Пример',e('select',{id:'bb-example',onchange:ev=>{
        if(ev.target.value!=='') example(Number(ev.target.value));
      }},e('option',{value:'',disabled:true},'Свой файл'),...scenes.map(([label],i)=>option(i,label)))),
      action('export','Координаты CSV',()=>save(log.lab?'bb96d-lab.csv':'bb95-opros.csv',B.csv(log),'text/csv;charset=utf-8'),'btn outline','save'),
      e('a',{class:'link',href:'#optics'},'Журнал Limelight',icon('east')));
    const left=group('stack',stage,
      e('p',{class:'note'},'Столбцы показывают число кандидатов. Оранжевый означает несовпадение с заданным числом, серый отмечает пропуск. Выберите опрос на полосе или воспользуйтесь стрелками.'),
      e('section',{class:'block'},e('h3',null,'Координаты на изображении'),group('stack',e('div',{id:'bb-points'}))));
    const right=group('stack',e('section',{class:'block'},e('h3',null,'Сверка с наблюдателем'),
      e('label',{class:'bb-select'},'Мячей в кадре',e('select',{id:'bb-expected',onchange:summarize},
        option('','Неизвестно'),...Array.from({length:9},(_,n)=>option(n,String(n))))),
      e('div',{id:'bb-comparison'}),action('jump','К следующему расхождению',jump,'btn outline','next'),
      e('p',{class:'note'},'Сравнивается число целей. Правильная сумма возможна и при промахе, если рядом есть ложная цель.')),
      e('section',{class:'block'},e('h3',null,'Что показывает запись'),e('p',{id:'bb-info'}),
        e('dl',{id:'bb-timing',class:'info-grid'}),
        e('p',{class:'note'},'Задержки и FPS приведены по медиане. При v=0 координаты доступны только для просмотра. Наблюдения в разных кадрах могут относиться к одному мячу.')));
    T.$('black').append(viewIntro('Чёрные мячи на синем поле',
      'Пролистайте ответы камеры и найдите пропуски или лишние цели.','BB9.5 и D · только просмотр'),
      controls,e('p',{id:'bb-error',class:'error',hidden:true,role:'alert'}),
      e('strong',{id:'bb-file-name'}),e('dl',{class:'key-values',id:'bb-metrics'}),
      group('two-wide bb-columns',left,right),
      e('details',{class:'block'},e('summary',null,'Как записать пробу на Mac с наставником'),
        e('p',null,'Для проверки на 2 м отмерьте расстояние на полу. Положите один мяч. Отдельно снимите пустой ковёр и похожие предметы. В каждой серии сохраняйте число мячей до конца записи.'),
        e('p',null,'В каталоге с Check-FPS.command запустите команду, указав активный слот BB9.5 и новое имя. Для слота 9 замените 0 на 9. Утилита только читает числовые ответы.'),
        e('code',null,'python3 ./Check-FPS.command --slot 0 --record black-200cm.jsonl'),
        e('p',null,'Для отдельного теста D с наставником укажите уже выбранный свободный слот от 3 до 8. Нужен экспериментальный скрипт 7496. Пример для слота 3'),
        e('code',null,'python3 ./Check-FPS.command --trial-slot 3 --record lab-200cm.jsonl'),
        e('p',null,'Нажмите «Открыть JSONL», затем выберите фактическое число мячей. Для проверки отдельных целей используйте раздел «Разметка».')));
    el('prev').setAttribute('aria-label','Предыдущий опрос');
    el('next').setAttribute('aria-label','Следующий опрос');
    const watcher=new ResizeObserver(plot);
    watcher.observe(plotEl);watcher.observe(bars);
    example(1);
  },show:plot};
})();
