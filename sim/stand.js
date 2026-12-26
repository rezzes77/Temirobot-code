/* Local bench reference sheet. A stationary observer supplies the ground truth. */
(() => {
  'use strict';
  const T=window.Temi,{ $,e,btn,option,fill,save,survey:S,message,num,pct,pair,modal,close }=T;
  const group=(style,...nodes)=>e('div',{class:style},...nodes);
  const note=msg=>e('p',{class:'note'},msg);
  const act=(id,title,fn,style='btn outline',glyph)=>{
    const b=btn(title,fn,style,glyph); b.id='stand-'+id; return b;
  };
  const id=name=>$('stand-'+name);
  const labels={POLLEN:'Жёлтый POLLEN',RED_NECTAR:'Красный NECTAR',BLUE_NECTAR:'Синий NECTAR',
    C30:'30–33, центр ряда',C34:'34–37, центр ряда',C38:'38–41, центр ряда',C42:'42–45, центр ряда',NONE:'Пустая сцена'};
  const reasons={measured:'С геометрией',empty:'Подтверждён пустой кадр',unexpected:'Лишняя цель',missing:'Нет нужной цели',
    ambiguous:'Несколько подходящих',preview:'Ограниченный пакет',noGeometry:'Нет центра или углов',
    unstable:'Нет STABLE',boundary:'Захват до начала'};
  const fields=['split','station','from_ms','until_ms','target','right_cm','down_cm','forward_cm'];
  const errors={angular_deg:'Направление, °',left_deg:'Влево, °',up_deg:'Вверх, °',position_cm:'Центр 3D, см',
    right_cm:'Вправо, см',down_cm:'Вниз, см',forward_cm:'Вперёд, см'};
  let log,paper,selected=-1,dirty=false,modified=false,loading=0;
  const sheets=()=>paper?.stations.map(r=>r.point)||[];

  function alert(text) { message(id('error'),text); }
  function confirm(title,action) {
    modal(title,e('p',null,'Сохраните замеры в CSV перед сменой данных. Введённые с последней сверки значения в CSV не попадают.'),
      group('actions',btn('Вернуться',close),btn('Продолжить без сохранения',()=>{close();action();},'btn primary')));
  }
  function replace(action) {
    if(dirty || modified) confirm('Оставить замеры без сохранения?',action);
    else action();
  }
  function displayResults() {
    const list=paper?.stations||[],r=list[selected];
    const area=id('results');
    area.replaceChildren();
    id('save').disabled=id('report').disabled=!list.length || modified;
    id('new').disabled=selected<0 || list.length>=S.maxStations || modified;
    id('remove').disabled=selected<0;
    id('saved').textContent=modified?'Есть изменения. Нажмите «Сверить», чтобы пересчитать результат.':
      dirty?'Скачайте точки в CSV до закрытия вкладки.':list.length?'Точек в таблице — '+num(list.length):'';
    if(!r || modified) return;
    const c=r.counts, n=c.measured+c.empty;
    const useful=r.point.target==='NONE'?'Пустые кадры':'Замеры';
    const caption=r.point.station+'   ·   '+labels[r.point.target];
    const heading=group('row flow',e('h3',null,caption),note(num(r.point.from_ms)+' – '+num(r.point.until_ms)+' мс'));
    const values=e('dl',{class:'key-values'},pair(useful+' / новые',r.frames?n+' / '+num(r.frames):'Нет кадров'),
      pair('Покрытие времени',pct(r.coverage)),pair('Без замера, макс.',num(r.longest_gap_ms)+' мс'),
      pair('p95 угла',r.errors.angular_deg?num(r.errors.angular_deg.p95Abs,2)+'°':'—'),
      pair('p95 центра',r.errors.position_cm?num(r.errors.position_cm.p95Abs,2)+' см':'—'));
    area.append(heading,values);
    const row=Object.entries(c).filter(([,v])=>v).map(([k,v])=>e('span',null,reasons[k]+'  '+num(v)));
    if(row.length) area.append(group('stand-issues',...row));
    if(!r.frames) area.append(note('За выбранное время не пришло ни одного нового кадра. Проверьте опрос и интервал.'));
    else if(r.point.target==='NONE') area.append(note('В пустой сцене каждая видимая цель учитывается как лишняя, даже при неполном результате.'));
    else {
      area.append(note('Ожидаемые углы от камеры по рулетке   ·   влево '+num(r.expected[0],2)+'°   ·   вверх '+num(r.expected[1],2)+'°.'));
      if(!n) area.append(note('Нет однозначного свежего результата с геометрией. Ошибка неизвестна.'));
      if(n>0) {
        const columns=['Ошибка','Среднее','Медиана','MAD','p95 |Δ|','Макс. |Δ|'];
        const rows=Object.entries(errors).filter(([key])=>r.errors[key]).map(([key,title])=>{
          const stat=r.errors[key];
          return e('tr',null,e('th',{scope:'row'},title),...['bias','median','mad','p95Abs','maxAbs'].map(k=>e('td',null,num(stat[k],3))));
        });
        area.append(e('div',{class:'table-scroll',tabindex:0,role:'region','aria-label':'Ошибка замеров'},
          e('table',{class:'table'},e('thead',null,e('tr',null,...columns.map(t=>e('th',{scope:'col'},t)))),e('tbody',null,...rows))),
          note('Разность по каждой оси равна наблюдению минус эталон. Направление и центр 3D — величины без знака. MAD показывает разброс вокруг медианы.'));
        if(n<20) area.append(note('Меньше 20 замеров. В этой точке p95 совпадает с максимальной ошибкой. Проверьте на более длинной серии.'));
      }
    }
  }

  function enableAxes() {
    const off=id('target').value==='NONE';
    for(const name of fields.slice(5)) id(name).disabled=off;
  }
  function select(index) {
    selected=index;modified=false;alert();
    const list=sheets(),h=log.h;
    id('pick').replaceChildren(...list.map((p,j)=>option(j,p.station+' · '+p.target)),
      option(-1,'Новый интервал'));
    id('pick').value=String(index);
    const next=list.length+1;
    let number=next;
    while(list.some(v=>v.station==='P'+number)) number++;
    const row=list[index]||{station:'P'+number,from_ms:list.at(-1)?.until_ms??0,until_ms:log.end.ms,
      split:list[0]?.split||(h.source==='SYNTHETIC'?'example':''),target:''};
    for(const name of fields) id(name).value=String(row[name]??'');
    id('split').disabled=h.source==='SYNTHETIC'||list.length>1 || (index<0 && list.length>0);
    enableAxes();displayResults();
  }
  function choose(index) {
    const current=selected;
    id('pick').value=String(current);
    if(modified) confirm('Отменить ввод в этой точке?',()=>select(index));
    else select(index);
  }
  function apply() {
    try {
      const record={...log.h};
      for(const name of fields) {
        const v=id(name).value.trim();
        record[name]=name.endsWith('_cm')?(id(name).disabled?'':v.replace(',','.')):v;
      }
      const list=sheets();
      if(selected>=0) list.splice(selected,1);
      list.push(record);
      list.sort((a,b)=>a.from_ms-b.from_ms);
      const proposal=S.estimate(log,S.csv(list));
      paper=proposal;dirty=true;loading++;
      select(list.indexOf(record));
    } catch(err) {alert(err.message);}
  }
  function remove() {
    if(selected<0) return;
    modal('Удалить точку '+sheets()[selected].station+'?',note('Исходный файл журнала останется на месте.'),
      group('actions',btn('Отмена',close),btn('Удалить из таблицы',()=>{
        close();loading++;
        const list=sheets();list.splice(selected,1);
        paper=list.length?S.estimate(log,S.csv(list)):null;
        dirty=list.length>0;select(Math.min(selected,list.length-1));
      },'btn primary')));
  }
  async function load(input) {
    const file=input.files[0];input.value='';
    if(!file) return;
    const token=++loading;
    try {
      if(file.size>S.maxBytes) throw new Error('Нужен CSV до 64 КиБ.');
      const data=await file.text();
      if(token!==loading) return;
      const incoming=S.estimate(log,data);
      replace(()=>{ if(token!==loading) return;paper=incoming;dirty=false;select(0); });
    } catch(err) {if(token===loading) alert(err.message+' Прежние точки сохранены в панели.');}
  }
  function show(logfile,example) {
    log=logfile;loading++;dirty=modified=false;paper=null;
    const h=log.h;
    id('run').textContent=h.run+'   ·   '+(h.source==='SYNTHETIC'?'Учебная запись':'Запись с площадки')+'   ·   0 – '+num(log.end.ms)+' мс';
    const usable=log.end.type==='END' && log.end.status==='OFF' && !log.end.full && !log.end.error && !log.end.lost && log.end.ms>0;
    id('work').hidden=id('actions').hidden=!usable;
    message(id('warning'),usable?'':'Для расчёта нужна завершённая запись без потерь строк и ошибок закрытия.');
    if(!usable) {id('results').replaceChildren();return;}
    fill(id('target'),{'':'Выберите цель',...Object.fromEntries(S.modes[h.mode].map(k=>[k,labels[k]]))});
    fill(id('split'),h.source==='SYNTHETIC'?{example:'Учебная'}:{'':'Выберите',tune:'Подбор',test:'Проверка'});
    if(example) paper=S.estimate(log,example);
    select(paper?0:-1);
  }
  function build() {
    const label=(name,text,kind='text')=>{
      const oninput=()=>{modified=true;loading++;alert();enableAxes();displayResults();};
      return e('label',null,text,kind==='select'?e('select',{id:'stand-'+name,oninput}):
        e('input',{type:'text',id:'stand-'+name,inputmode:kind,maxlength:name==='station'?32:14,autocomplete:'off',oninput}));
    };
    const input=e('input',{id:'stand-file',type:'file',accept:'.csv',hidden:true,onchange:ev=>load(ev.target)});
    const actions=group('actions',input,act('load','Загрузить точки',()=>input.click(),'btn outline','folder'),
      act('save','Точки CSV',()=>{save(log.h.run+'-stations.csv',S.csv(sheets()),'text/csv;charset=utf-8');dirty=false;displayResults();},'btn outline','save'),
      act('report','Отчёт JSON',()=>save(log.h.run+'-report.json',S.serialize(paper)),'btn outline','save'));
    actions.id='stand-actions';
    const top=group('row flow',e('strong',{id:'stand-run'}),actions);
    const pick=e('label',null,'Строка',e('select',{id:'stand-pick',onchange:ev=>choose(+ev.target.value)}));
    const control=group('actions',act('apply','Сверить',apply,'btn primary','compare'),act('new','Ещё точка',()=>choose(-1)),
      act('remove','Удалить точку',remove,'link'),e('span',{class:'note',id:'stand-saved'}));
    return e('details',{id:'stand',class:'block'},e('summary',null,'Сверка с замерами на стенде'),top,
      e('p',{class:'error',id:'stand-warning',hidden:true}),
      group('stack',e('p',null,'На неподвижном стенде оставьте одну цель выбранного класса. Измерьте её центр от объектива вдоль трёх осей. Для группы берите центр ряда меток. Для пустого фона выберите «Пустая сцена».'),
        note('Укажите время в мс от начала журнала. Правая граница не входит в интервал. Положительные значения идут вправо, вниз и вперёд от камеры. Введите ноль явно. Применение не меняет настроек камеры или робота.')),
      e('div',{id:'stand-work',class:'stack'},
        group('stand-inputs',pick,label('split','Выборка','select'),label('station','Имя точки'),label('from_ms','Начало, мс','numeric'),
          label('until_ms','Конец, мс','numeric')),
        group('stand-inputs coords',label('target','Цель','select'),label('right_cm','Вправо, см','decimal'),label('down_cm','Вниз, см','decimal'),
          label('forward_cm','Вперёд, см','decimal')),control,e('p',{id:'stand-error',role:'alert',class:'error',hidden:true}),
        e('div',{id:'stand-results',class:'stack','aria-live':'polite'})));
  }
  T.stand={build,show,replace};
})();
