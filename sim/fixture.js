/* Manual paired survey. All data stays in memory until the user asks for a file. */
(() => {
  'use strict';
  const T=window.Temi,{$,e,btn,option,fill,icon,modal,close,viewIntro,save,message,trace,mount,survey,num,pct,pair}=T;
  const id=key=>$('mt-'+key);
  const group=(style,...children)=>e('div',{class:style},...children);
  const note=msg=>e('p',{class:'note'},msg);
  const action=(key,label,handler,style='btn outline',glyph)=>{
    const b=btn(label,handler,style,glyph);b.id='mt-'+key;return b;
  };
  const keys=['tune','test'],demo=window.TEMIROBOT_DEMO;
  const names={tune:'Расчёт',test:'Контроль',sheet:'Координаты'};
  const vector=(xs,unit)=>xs.map(x=>num(x,2)).join('  /  ')+unit;
  const state={tune:null,test:null},pending={tune:0,test:0,sheet:0};
  let report=null,dirty=false,mode='demo',projection=1,points=[],selected=0,revision=0;
  function info(text) {message(id('error'),text);}
  function source() {
    for(const key of keys) {
      const r=state[key];
      id(key+'-name').textContent=r?`${r.h.run}  ·  ${num(r.ms)} мс`:'Выберите TagCheck JSONL';
      id(key+'-open').textContent=r?'Заменить':'Открыть';
    }
    id('state').textContent=mode==='demo'?'Данные примера':
      keys.some(k=>state[k]?.h.source==='SYNTHETIC')?'Загружен пример':'Свои файлы';
    id('template').hidden=mode!=='demo';
    id('demo').hidden=mode==='demo';
    id('status').textContent=dirty?'Есть правки. Сохраните ведомость до закрытия вкладки.':'';
    const ready=keys.every(k=>state[k]);
    id('add').disabled=id('compute').disabled=!ready;
    id('edit').hidden=mode==='demo';
    id('download').disabled=!report;
    id('fit').hidden=!report;
  }
  function change() { report=null;points=[];info('');source(); }
  function proceed(callback) {
    if(!dirty) return callback();
    modal('Заменить ведомость?',e('p',null,'Скачайте CSV перед заменой, если хотите сохранить правки.'),
      group('actions',btn('Вернуться',close),btn('Заменить',()=>{close();callback();},'btn primary')));
  }
  function begin() {
    ++revision;
    for(const key of keys) state[key]=null;
    for(const f of ['station','from','until','ahead','left','up']) id(f).value='';
    id('series').value='tune';id('target').value='C30';
    mode='manual';dirty=false;
    id('sheet').value=mount.header+'\n';
    change();
  }
  function log(text) {
    const data=trace.parse(text);
    if(data.h.mode!=='APRILTAG' || data.warnings.length) throw new Error('Нужен TagCheck с END без ошибок и потерь.');
    return {text,h:data.h,ms:data.end.ms};
  }
  function example() {
    begin();mode='demo';
    for(const key of keys) state[key]=log(demo['mount_'+key]);
    id('sheet').value=demo.mount_sheet;
    calculate(false);
  }
  function file(key) {
    const img=key!=='sheet';
    const slot=e('input',{id:'mt-'+key+'-file',type:'file',accept:img?'.jsonl,.ndjson':'.csv',hidden:true});
    slot.onchange=async()=>{
      const f=slot.files[0];slot.value='';
      if(!f) return;
      const version=revision,ticket=++pending[key];
      const active=()=>version===revision && ticket===pending[key];
      info('');
      try {
        if(f.size>(img?trace.maxBytes:mount.maxBytes)) throw new Error('Файл слишком большой.');
        const text=await f.text();
        if(!active()) return;
        if(img) {
          const data=log(text);
          if(mode==='demo') begin();
          state[key]=data;
          change();
        } else {
          if(text.replace(/^\ufeff/,'').split(/\r?\n/,1)[0]!==mount.header) throw new Error('Нужен заголовок ведомости для крепления.');
          proceed(()=>{
            if(mode==='demo') begin();
            id('sheet').value=text.replace(/^\ufeff/,'');dirty=false;change();
          });
        }
      } catch(error) {if(active()) info(error.message+' Текущие данные остались на экране.');}
    };
    return slot;
  }
  function download() {
    if(report) save('mount-'+report.tune_run+'-'+report.test_run+'.json',survey.serialize(report));
  }
  function sheetDownload() {
    const text=id('sheet').value;
    // Do not re-export unvalidated arbitrary spreadsheet cells or invalid CSV.
    const valid=text.trimEnd().split('\n').every((line,i)=>i===0?line===mount.header:
      line.split(',').length===10 && line.split(',').every(x=>/^(?:[A-Za-z][A-Za-z0-9_-]{0,40}|-?\d{1,6}(?:\.\d{1,4})?)$/.test(x)));
    if(!valid || text.length>mount.maxBytes) return info('Для выгрузки проверьте заголовок и поля CSV. Допустимы только имена, коды и числа.');
    save('mount-points.csv',text.trimEnd().replaceAll('\n','\r\n')+'\r\n','text/csv;charset=utf-8');
    info('');dirty=false;source();
  }
  function append() {
    const split=id('series').value,{h,ms}=state[split];
    const fields=['station','from','until','ahead','left','up'].map(k=>id(k).value.trim().replace(',','.'));
    const [name,a,b,...xyz]=fields;
    const csv=id('sheet').value.trimEnd();
    if(!csv.startsWith(mount.header) || csv.split('\n').length>100) return info('Проверьте заголовок и число точек. Допустимо до 100.');
    if(!/^[A-Za-z][A-Za-z0-9_-]{0,31}$/.test(name) || csv.split('\n').some(line=>line.split(',')[3]===name))
      return info('Введите уникальную метку точки с латинской буквы.');
    if(![a,b].every(x=>/^(?:0|[1-9]\d{0,5})$/.test(x)) || +b-+a<500 || +b>ms)
      return info('Нужны начало и конец в мс внутри записи. Интервал от 500 мс.');
    if(!xyz.every(x=>/^-?(?:0|[1-9]\d{0,2})(?:\.\d{1,4})?$/.test(x) && Math.abs(+x)<=800) || +xyz[2]<=0)
      return info('Укажите три координаты в сантиметрах, до четырёх знаков после запятой. Высота положительна.');
    const line=[h.run,h.source,split,name,a,b,id('target').value,...xyz].join(',');
    id('sheet').value=csv+'\n'+line+'\n';
    id('sheet').scrollTop=id('sheet').scrollHeight;
    for(const f of ['station','from','until','ahead','left','up']) id(f).value='';
    dirty=true;change();id('station').focus();
  }

  // Equal horizontal/vertical scales, with the robot origin and camera included.
  let marks=[];
  function draw() {
    if(!report || $('mount').hidden) return;
    const canvas=id('plot'),{ctx:c,w,h}=T.fit(canvas);
    const loc=report.model.translation_cm;
    const refs=points.map(p=>p.body_cm);
    const min=Math.min(0,loc[0],...refs.map(p=>p[0])),max=Math.max(0,loc[0],...refs.map(p=>p[0]));
    const low=Math.min(0,loc[projection],...refs.map(p=>p[projection]));
    const high=Math.max(0,loc[projection],...refs.map(p=>p[projection]));
    const k=Math.min((w-70)/(max-min+24),(h-56)/(high-low+28));
    if(k<=0) return;
    const spanX=(w-58)/k,spanY=(h-44)/k;
    const midX=(min+max)/2,midY=(low+high)/2;
    const X=x=>w/2+15+(x-midX)*k,Y=y=>h/2-8-(y-midY)*k;
    const left=X(midX-spanX/2),right=X(midX+spanX/2),top=Y(midY+spanY/2),bottom=Y(midY-spanY/2);
    const step=[10,20,25,50,100,200,250,500,1000].find(t=>t*k>44)||1000;
    c.clearRect(0,0,w,h);
    c.font='12px system-ui';c.fillStyle='#435455';
    function line(a,b,x,y,color='#dbe3e2',width=1) {
      c.strokeStyle=color;c.lineWidth=width;c.beginPath();c.moveTo(a,b);c.lineTo(x,y);c.stroke();
    }
    function axis(mid,span,up) {
      c.textAlign=up?'right':'center';c.textBaseline=up?'middle':'top';
      for(let i=Math.ceil((mid-span/2)/step)*step;i<=mid+span/2;i+=step) {
        const color=i===0?'#7d918d':'#dbe3e2';
        if(up) {line(left,Y(i),right,Y(i),color);c.fillText(String(i),left-6,Y(i));}
        else {line(X(i),top,X(i),bottom,color);c.fillText(String(i),X(i),bottom+6);}
      }
    }
    axis(midX,spanX,false);axis(midY,spanY,true);
    const x=X(loc[0]),y=Y(loc[projection]);
    const ray=report.model.rotation.map(row=>row[0]);
    const d=Math.min(54,Math.max(25,k*32));
    line(x,y,x+d*ray[0],y-d*ray[projection],'#162529',2);
    c.fillStyle='#ffcd3b';c.fillRect(x-5,y-5,10,10);c.strokeStyle='#162529';c.strokeRect(x-5,y-5,10,10);
    marks=refs.map(p=>[X(p[0]),Y(p[projection])]);
    const symbol=(i,active)=>{
      const [x,y]=marks[i];
      const test=i>=report.tune.n;
      c.fillStyle=test?'#175ea7':'#08705e';c.strokeStyle='#fff';c.lineWidth=2;
      c.beginPath();
      if(test) { c.moveTo(x,y-8);c.lineTo(x+8,y);c.lineTo(x,y+8);c.lineTo(x-8,y);c.closePath(); }
      else c.arc(x,y,6,0,Math.PI*2);
      c.fill();c.stroke();
      if(active) {
        c.strokeStyle='#162529';c.beginPath();c.arc(x,y,11,0,Math.PI*2);c.stroke();
        const name=points[i].station;
        c.font='bold 13px system-ui';c.textAlign='center';c.textBaseline='middle';
        const label=name.length>12?name.slice(0,10)+'…':name;
        const size=c.measureText(label).width+14;
        const mid=T.clamp(x,size/2+2,w-size/2-2),v=y<36?y+26:y-26;
        c.fillStyle='#162529';c.fillRect(mid-size/2,v-11,size,22);
        c.fillStyle='white';c.fillText(label,mid,v);
      }
    };
    marks.forEach((_,i)=>{ if(i!==selected) symbol(i,false); });symbol(selected,true);
  }

  function station(i) {
    if(!report) return;
    selected=i;id('point').value=String(i);
    const p=points[i];
    const item=(label,value)=>e('div',null,e('dt',null,label),e('dd',null,value));
    const d=report.influence[i];
    id('point-info').replaceChildren(
      item('Группа и интервал',p.target+'  ·  '+num(p.from_ms)+' – '+num(p.until_ms)+' мс'),
      item('Замер от робота',vector(p.body_cm,' см')),
      item('Расчёт от робота',vector(p.predicted_cm,' см')),
      item('Разница по осям',vector(p.delta_cm,' см')),
      item('Ошибка центра',num(p.error_cm,2)+' см'),
      item('Кадры и покрытие',num(p.counts.usable)+'  ·  '+pct(p.coverage)),
      item('Разброс p95',num(p.jitter_p95_cm,2)+' см'),
      item('Без этой точки',d?
        'Сдвиг на '+num(d.translation_change_cm,2)+' см, поворот на '+num(d.rotation_change_deg,2)+'°':
        'Контроль не участвует в подборе'));
    draw();
  }
  function calculate(scroll=true) {
    change();
    try {
      report=mount.estimate(state.tune.text,state.test.text,id('sheet').value);
    } catch(error) {info(error.message);return;}
    source();
    points=report.tune.stations.concat(report.test.stations);
    const {model,tune,test,warnings}=report;
    const head=report.source==='SYNTHETIC'?'Учебный пример. Все числа синтетические. ':'';
    id('verdict').textContent=head+(warnings.length?warnings.join(' '):
      'Сверьте положение камеры с рулеткой и наставником. Никакие параметры на робот не передаются.');
    id('verdict').className=warnings.length?'error':'callout';
    id('summary').replaceChildren(pair('Точек в двух сериях',tune.n+' + '+test.n),
      pair('RMS расчёта',num(tune.rms_cm,2)+' см'),pair('RMS контроля',num(test.rms_cm,2)+' см'),
      pair('Макс. на контроле',num(test.max_cm,2)+' см'),pair('Масштаб',num(model.scale_ratio,4)));
    id('pose').replaceChildren(
      ...['Вперёд','Влево','Над полом'].map((label,i)=>pair(label,num(model.translation_cm[i],2)+' см')),
      ...['Поворот влево','Наклон вниз','Крен'].map((label,i)=>pair(label,num(model.angles_deg[i],2)+'°')));
    fill(id('point'),Object.fromEntries(points.map((p,i)=>[i,(i<tune.n?'Расчёт':'Контроль')+' · '+p.station])));
    const worst=Math.max(...points.map(r=>r.error_cm),1);
    id('residuals').replaceChildren(...points.map((r,i)=>{
      const val=num(r.error_cm,2)+' см';
      const label=i<tune.n?'Расчёт':'Контроль';
      const row=e('button',{type:'button',class:i<tune.n?'training':'holdout',
        'aria-label':label+', '+r.station+', '+val,onclick:()=>{
          station(i);id('point').focus({preventScroll:true});id('geometry').scrollIntoView({block:'nearest'});
        }},e('span',null,r.station),
        e('meter',{min:0,max:worst,value:r.error_cm,'aria-label':val}),e('b',null,val));
      return row;
    }));
    station(points.findIndex((p,i)=>i>=tune.n && p.error_cm===test.max_cm));
    if(scroll) id('fit').scrollIntoView({block:'start'});
  }
  function direction(val) {
    projection=val;
    for(let i=1;i<=2;i++) id('view'+i).setAttribute('aria-pressed',String(i===val));
    id('ylabel').textContent=val===1?'Влево, см':'Вверх, см';
    draw();
  }
  function editor() {
    const input=(key,label,kind='decimal')=>e('label',null,label,
      e('input',{type:'text',autocomplete:'off',inputmode:kind,id:'mt-'+key,maxlength:kind==='text'?32:14}));
    const select=(key,label,choices)=>e('label',null,label,
      e('select',{id:'mt-'+key},...Object.entries(choices).map(([v,t])=>option(v,t))));
    const area=e('textarea',{id:'mt-sheet',rows:6,maxlength:mount.maxBytes,spellcheck:'false',
      wrap:'off','aria-label':'Ведомость замеров CSV',oninput:()=>{dirty=true;change();}});
    const choice=key=>group('mt-file',e('strong',null,names[key]),e('span',{id:'mt-'+key+'-name'}),
      file(key),action(key+'-open','Открыть',()=>id(key+'-file').click()));
    const block=e('section',{id:'mt-edit',class:'block'},
      group('mt-logs',choice('tune'),choice('test')),
      group('row flow',e('h3',null,'Координаты от робота'),file('sheet'),
        action('import','Открыть CSV',()=>id('sheet-file').click(),'btn outline','folder'),
        action('csv','Сохранить CSV',sheetDownload,'btn outline','save')),
      note('Выберите две записи по X в TagCheck. Нужны минимум 8 положений для расчёта и 4 новых для контроля. Меняйте расстояние, сторону и высоту.'),
      note('Измерьте центр ряда четырёх меток от точки на полу под центром робота. Для цели справа введите отрицательное значение в поле «Влево».'),
      group('mt-fields',select('series','Серия',{tune:'Расчёт',test:'Контроль'}),input('station','Метка точки','text'),
        input('from','Старт, мс','numeric'),input('until','Конец, мс','numeric'),select('target','Группа',{C30:'30–33',C34:'34–37',C38:'38–41',C42:'42–45'}),
        input('ahead','Вперёд, см'),input('left','Влево, см'),input('up','Высота, см'),
        action('add','Добавить',append)),
      area,
      note('Для исправления отредактируйте строку CSV. Разделитель полей — запятая, дробная часть через точку. Опорная точка робота одна для обеих серий.'),
      group('actions',action('compute','Сверить крепление',()=>calculate(),'btn primary','compare'),
        e('span',{id:'mt-status',class:'note',role:'status'})));
    return block;
  }

  T.modules.mount={init(){
    const plot=e('canvas',{id:'mt-plot',role:'img','aria-label':'Положения мишени в сантиметрах относительно робота'});
    plot.onpointerdown=event=>{
      if(!report || event.button!==0) return;
      const rect=plot.getBoundingClientRect(),x=event.clientX-rect.left,y=event.clientY-rect.top;
      const distances=marks.map(([u,v])=>Math.hypot(u-x,v-y));
      const best=Math.min(...distances);
      if(best<=22) station(distances.indexOf(best));
    };
    const hero=group('stack',e('section',{class:'block'},
      group('row flow',e('h3',null,'Положения мишени'),
        group('actions',action('view1','Сверху',()=>direction(1)),action('view2','Сбоку',()=>direction(2)))),
      group('mt-legend',e('span',null,'Расчёт'),e('span',null,'Контроль'),e('span',null,'Камера')),
      group('mt-plane',e('span',{id:'mt-ylabel'}),plot,e('span',null,'Вперёд, см')),
      note('Выберите точку на схеме или в списке. Линия у камеры показывает направление её оптической оси.')));
    const infoPane=e('section',{class:'block',id:'mt-geometry'},e('h3',null,'Ошибка в точке'),
      e('select',{id:'mt-point','aria-label':'Положение мишени',onchange:ev=>station(+ev.target.value)}),
      note('Порядок осей — вперёд, влево, вверх. Разница равна расчёту минус замер.'),
      e('dl',{id:'mt-point-info'}));
    const fit=group('stack',e('p',{id:'mt-verdict',role:'status'}),e('dl',{id:'mt-summary',class:'key-values'}),
      group('two-wide',hero,infoPane),
      e('section',{class:'block'},e('h3',null,'Положение камеры относительно робота'),
        e('dl',{class:'key-values',id:'mt-pose'}),
        note('Смещение в сантиметрах, углы в градусах. Крен задан вокруг оси вперёд. Значения относятся только к этой паре записей.')),
      e('section',{class:'block'},e('h3',null,'Отклонение по точкам'),
        note('Все шкалы одинаковые. Нажмите на строку для перехода к замеру.'),e('div',{id:'mt-residuals'})));
    fit.id='mt-fit';
    $('mount').append(viewIntro('Крепление камеры',
      'Две серии TagCheck и независимые замеры положения мишени. Расчёт выполняется в браузере.','Limelight  ·  AprilTag'),
      group('actions',action('new','Свои замеры',()=>proceed(begin),'btn primary','folder'),
        action('demo','Открыть пример',()=>proceed(example)),
        action('template','Пример CSV',sheetDownload,'btn outline','save'),
        action('download','Скачать отчёт',download,'btn outline','save'),
        e('a',{class:'link',href:'#optics'},'Журнал Limelight',icon('east')),e('strong',{id:'mt-state'})),
      editor(),e('p',{id:'mt-error',class:'error',hidden:true,role:'alert'}),fit);
    direction(1);example();
    new ResizeObserver(draw).observe(plot);
    window.addEventListener('beforeunload',ev=>{if(dirty){ev.preventDefault();ev.returnValue='';}});
  },show:draw};
})();
