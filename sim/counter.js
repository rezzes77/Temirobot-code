/* Recording + reference editor for passive WheelCheck. Never writes to a Hub profile. */
(() => {
  'use strict';
  const T=window.Temi,{e,btn,icon,option,fill,pair,viewIntro,save,modal,close,message,num,pct,wheels:W}=T;
  const id=s=>T.$('wh-'+s);
  const act=(key,label,fn,style='btn outline',symbol)=>{
    const b=btn(label,fn,style,symbol);b.id='wh-'+key;return b;
  };
  const group=(style,...content)=>e('div',{class:style},...content);
  const note=text=>e('p',{class:'note'},text);
  const lengths=x=>x==null?'—':num(x,2)+' см';
  const angle=x=>x==null?'—':num(x,2)+'°';
  const series={tune:'Расчёт',test:'Контроль'};
  const summary={EXAMPLE_ONLY:'Учебный пример',REVIEW_WITH_MENTOR:'Проверить с наставником',
    REPEAT:'Нужен повтор',MORE_DATA:'Нужны ещё измерения'};
  let files=new Map(),selected='',which=0,report=null,revision=0;
  const active=()=>files.get(selected);
  const alert=(s='')=>message(id('alert'),s);
  const hasDraft=()=>[...files.values()].some(f=>f.edited);
  function confirm(action) {
    if(!hasDraft()) return action();
    modal('Оставить введённые замеры?',e('p',null,'Сохраните ведомости с правками в CSV, если хотите вернуться к ним позже.'),
      group('actions',btn('Назад',close),btn('Заменить без сохранения',()=>{close();action();},'btn primary')));
  }
  function changed() {
    revision++;
    report=null;id('summary').hidden=true;id('json').disabled=true;
    const n=[...files.values()].filter(r=>r.edited).length;
    id('dirty').textContent=n?'Ведомостей с правками — '+n+'. Сохраните каждую.':'';
    alert();
  }
  function examine() {
    changed();
    try {
      report=W.examine([...files.values()].map(r=>({journal:r.journal,sheet:W.sheet(r.log,r.split,r.worksheet)})));
    } catch(error) {alert(error.message);return;}
    const m=report.model;
    id('summary').hidden=false;id('json').disabled=false;
    id('verdict').textContent=summary[report.status];
    id('result').replaceChildren(pair('Тики / см',m.shared_ticks_cm?num(m.shared_ticks_cm,3):'—'),
      pair('RMS прямых',lengths(m.control_line?.shared_error_cm.rms)),pair('Макс. на прямой',lengths(m.control_line?.shared_error_cm.maxAbs)),
      pair('Эфф. колея',lengths(m.track_cm)),pair('RMS поворотов',angle(m.control_turn?.error_deg.rms)));
    const reasons=m.warnings.concat(m.needed);
    id('notes').className=m.warnings.length?'error':'callout';
    id('notes').replaceChildren(...reasons.map(s=>e('p',null,s)));
    if(!reasons.length) id('notes').append('Ошибки рассчитаны по отдельной записи. Сравните прямой и обратный ход каждого колеса. ');
    id('notes').append(report.source==='SYNTHETIC'?'Все показания в этом наборе синтетические.':'Коэффициенты требуют независимой проверки.');
    const body=e('tbody');
    const warningRows=[];
    for(const r of report.rows) {
      const jump=()=>{switchFile(r.run,r.seq-1);id('detail').scrollIntoView({block:'nearest'});};
      if(r.issues.length) warningRows.push(btn(r.run+' · '+r.seq+' — '+r.issues.join('. '),jump,'link'));
      if(!['LINE','TURN'].includes(r.kind)) continue;
      const line=r.kind==='LINE';
      const unit=line?lengths:angle;
      const err=line?r.distance_error_cm:r.heading_error_deg;
      body.append(e('tr',null,e('th',{scope:'row'},btn(r.run+' · '+r.seq,jump,'link')),
        e('td',null,series[r.split]),e('td',null,unit(r.reference)),
        e('td',null,unit(line?r.shared_cm:r.heading_deg)),e('td',null,unit(err)),
        e('td',null,lengths(line?r.shared_range_cm:r.drift_cm))));
    }
    id('issues').replaceChildren(...warningRows);
    id('issues').hidden=!warningRows.length;
    id('checks').replaceChildren(body);
    id('checks').hidden=!body.childElementCount;
    id('checks').prepend(e('thead',null,e('tr',null,...['Проба','Серия','Замер','Расчёт','Ошибка','Разбег / снос']
      .map(s=>e('th',{scope:'col'},s)))));
    id('individual').replaceChildren(...W.wheels.map((w,i)=>pair(w+' · тик/см',
      m.per_wheel_ticks_cm?num(m.per_wheel_ticks_cm[i],3):'—')));
    id('slip').textContent=m.forward_reverse_difference?'Разница хода вперёд и назад по колёсам от FL до BR — '+
      m.forward_reverse_difference.map(v=>pct(v)).join('  /  ')+'.':'Масштаб появится после проверки прямых.';
  }
  function switchFile(run,index=0) {
    selected=run;which=index;
    const r=active();
    fill(id('file'),Object.fromEntries([...files.values()].map(x=>[x.log.run,x.log.run+(x.edited?' *':'')])));
    id('file').value=run;
    id('series').value=r.split;
    id('source').textContent=r.log.source==='SYNTHETIC'?'Пример · синтетика':'Журнал WheelCheck';
    id('series').onchange=ev=>{r.split=ev.target.value;r.edited=true;changed();switchFile(selected,which);};
    id('rows').replaceChildren(...r.worksheet.map((item,i)=>{
      const label='Проба '+(i+1);
      const props=s=>({'aria-label':label+', '+s});
      const name=btn(String(i+1),()=>details(i),'wh-pick');name.id='wh-pick'+i;
      const kind=e('select',{id:'wh-kind'+i,...props('вид измерения')},option('','Выберите'),
        ...Object.entries(W.kinds).map(([key,value])=>option(key,value)));
      const field=e('input',{id:'wh-val'+i,...props('расстояние или угол'),type:'text',maxlength:9,inputmode:'decimal',
        autocomplete:'off',value:item.reference});
      kind.value=item.kind;
      const unit=e('span',{class:'wh-unit'});
      const sync=()=>{
        field.disabled=item.kind!=='LINE' && item.kind!=='TURN';
        unit.textContent=field.disabled?'':item.kind==='LINE'?'см':'°';
      };
      const edit=()=>{
        item.kind=kind.value;item.reference=field.value.trim().replace(',','.');
        r.edited=true;changed();
        id('file').selectedOptions[0].textContent=run+' *';
        details(i);
      };
      kind.onchange=()=>{field.value=['LINE','TURN',''].includes(kind.value)?'':'0';edit();sync();};
      field.oninput=edit;
      sync();
      return group('wh-entry',name,kind,field,unit);
    }));
    details(index);
    reveal();
  }
  function details(i) {
    which=i;
    const file=active(),r=file.log.samples[i],ref=file.worksheet[i];
    const range=Math.max(1,...r.total);
    id('n').textContent=`Проба ${r.seq} из ${file.log.samples.length}`;
    for(let j=0;j<file.worksheet.length;j++) id('pick'+j).setAttribute('aria-pressed',String(i===j));
    id('span').textContent=`${num(r.start_ms)} – ${num(r.stop_ms)} мс · ${num(r.readings)} отсчётов`;
    id('ticks').replaceChildren(...W.wheels.map((w,k)=>{
      const n=r.delta[k];
      const part=(v,side)=>e('meter',{class:side,min:0,max:range,value:Math.abs(v),'aria-label':w+', '+(side==='neg'?'назад':'вперёд')});
      return group('wh-bar',e('b',null,w),group('wh-meter',part(Math.min(0,n),'neg'),part(Math.max(0,n),'pos')),
        e('strong',null,(n>0?'+':'')+num(n)),e('span',null,num(r.total[k])));
    }));
    let row=null;
    if(ref.kind && ref.reference!=='') {
      try {
        const one={...file.log,samples:[{...r,seq:1}]};
        W.sheet(one,file.split,[ref]);
        row=W.evaluate(r,{kind:ref.kind,reference:+ref.reference});
      } catch { /* Invalid or incomplete measurements are never marked as consistent. */ }
    }
    const msg=id('quality');
    msg.className=row?.issues.length?'error':'callout';
    msg.textContent=row?(row.issues.length?row.issues.join('. '):'Знаки и изменение тиков согласуются с указанной пробой.'):
      'Укажите тип пробы и независимый замер для сверки.';
    id('stats').textContent=`Наибольшая пауза ${r.gap_ms} мс. Самый долгий опрос ${r.span_ms} мс.`;
    id('raw').replaceChildren(...W.wheels.map((w,k)=>e('tr',null,e('th',{scope:'row'},w),
      e('td',null,String(r.start[k])),e('td',null,String(r.end[k])),e('td',null,r.dir[k]>0?'F':'R'),
      e('td',null,r.sign[k]>0?'F':'R'))));
  }

  function newFile(journal) {
    const log=W.parse(journal);
    return {journal,log,edited:false,split:'tune',worksheet:log.samples.map(()=>({kind:'',reference:''}))};
  }
  function withSheet(r,sheet) {
    const items=W.readSheet(sheet,r.log);
    return {...r,edited:false,split:items[0].split,worksheet:items.map(x=>({kind:x.kind,reference:String(x.reference)}))};
  }
  function load(values) {
    files=new Map(values.map(r=>[r.log.run,r]));changed();switchFile(values[0].log.run);
    if(values.every(r=>r.worksheet.every(x=>x.kind))) examine();
  }
  function demo() {
    const d=window.TEMIROBOT_DEMO;
    load(['tune','test'].map(s=>withSheet(newFile(d['wheels_'+s]),d['wheels_'+s+'-reference'])));
    details(13);
    reveal();
  }
  function reveal() {
    const rows=id('rows'),pick=id('pick'+which);
    const shift=pick.getBoundingClientRect().top-rows.getBoundingClientRect().top;
    if(shift<0 || shift>rows.clientHeight-pick.clientHeight) rows.scrollTop+=shift-rows.clientHeight/2;
  }
  async function upload(input,replace) {
    const items=[...input.files];input.value='';
    if(!items.length) return;
    const token=++revision;
    try {
      if(items.length>2*W.maxRuns || items.some(f=>f.size>W.maxBytes))
        throw new Error('До 12 пар файлов, каждый до 32 КиБ.');
      const texts=await Promise.all(items.map(f=>f.text()));
      if(token!==revision) return;
      const logs=replace?new Map():new Map(files),sheets=new Map();
      for(const text of texts) {
        const [h,first]=text.replace(/^\ufeff/,'').split(/\r?\n/,2);
        if(h===W.reference && first) {
          const run=first.split(',')[0];
          if(sheets.has(run)) throw new Error('Две ведомости к одному запуску.');
          sheets.set(run,text);
        } else {
          const data=newFile(text);
          if(logs.has(data.log.run)) throw new Error('Журнал с таким кодом уже открыт.');
          logs.set(data.log.run,data);
        }
      }
      if(!logs.size || logs.size>W.maxRuns || new Set([...logs.values()].map(r=>r.log.source)).size>1)
        throw new Error('Нужны 1–12 журналов одного источника. Ведомость добавляйте к своему журналу.');
      for(const [run,sheet] of sheets) {
        if(!logs.has(run)) throw new Error('Ведомость не соответствует выбранным записям.');
        if(!replace && logs.get(run).edited) throw new Error('Сначала сохраните изменённую ведомость.');
        logs.set(run,withSheet(logs.get(run),sheet));
      }
      const apply=()=>{
        const all=[...logs.values()];
        load(all);
        if(!replace) switchFile(all.at(-1).log.run);
      };
      if(replace) confirm(apply);else apply();
    } catch(error) { if(token===revision) alert(error.message+' Открытый набор сохранён на экране.'); }
  }
  function currentSheet() {
    const f=active();
    try {
      save(f.log.run+'-reference.csv',W.sheet(f.log,f.split,f.worksheet),'text/csv;charset=utf-8');
      f.edited=false;switchFile(selected,which);
      const n=[...files.values()].filter(f=>f.edited).length;
      id('dirty').textContent=n?'Ведомостей с правками — '+n+'. Сохраните каждую.':'';
      alert();
    } catch(error) {alert(error.message);}
  }

  T.modules.wheels={init(){
    const picker=(name,replace)=>e('input',{id:'wh-'+name,type:'file',accept:'.csv',hidden:true,multiple:true,
      onchange:ev=>upload(ev.target,replace)});
    const head=(...cols)=>e('thead',null,e('tr',null,...cols.map(x=>e('th',{scope:'col'},x))));
    const entry=e('section',{class:'block'},
      group('wh-files',e('label',null,'Журнал',e('select',{id:'wh-file',onchange:ev=>switchFile(ev.target.value)})),
        e('label',null,'Серия',e('select',{id:'wh-series'},...Object.entries(series).map(([k,v])=>option(k,v))))),
      note('Отметьте каждую пробу. Прямая вперёд и поворот влево положительны. Назад и вправо указывайте со знаком минус.'),
      group('wh-entry wh-names',e('span',null,'№'),e('span',null,'Проба'),e('span',null,'Замер')),
      e('div',{id:'wh-rows'}),
      group('actions',act('csv','Скачать ведомость',currentSheet,'btn outline','save'),
        act('apply','Рассчитать',()=>{examine(); if(report) id('summary').scrollIntoView({block:'start'});},'btn primary','compare')),
      e('p',{class:'note',id:'wh-dirty',role:'status'}));
    const detailsPanel=e('section',{class:'block',id:'wh-detail'},
      group('row flow',e('h3',{id:'wh-n'}),e('span',{id:'wh-span',class:'note'})),
      group('wh-bar wh-names',e('span',null,''),e('span',null,'Назад  /  Вперёд'),e('span',null,'Итог'),e('span',null,'Путь')),
      e('div',{id:'wh-ticks'}),
      note('Итог учитывает направление из Drive. Путь суммирует изменения счётчика по модулю. Оба числа в тиках.'),
      e('p',{id:'wh-quality'}),e('p',{class:'note',id:'wh-stats'}),
      e('details',null,e('summary',null,'Сырые показания и направления'),group('table-scroll',
        e('table',{class:'table'},head('Канал','Старт','Конец','SDK','Drive'),e('tbody',{id:'wh-raw'}))),
        note('F означает FORWARD, R означает REVERSE. Режим ничего не переключает.')));
    const summaryBox=group('stack',e('h2',{id:'wh-verdict'}),e('dl',{class:'key-values',id:'wh-result'}),
      e('div',{id:'wh-notes'}),e('div',{id:'wh-issues'}),
      e('section',{class:'block'},e('h3',null,'Разница по колёсам'),
        e('dl',{class:'key-values',id:'wh-individual'}),e('p',{id:'wh-slip',class:'note'})),
      e('section',{class:'block'},e('h3',null,'По каждой пробе'),
        note('При прямом движении показана разница между крайними оценками пути четырёх колёс. Для поворотов показано смещение центра по расчёту.'),
        group('table-scroll',e('table',{id:'wh-checks',class:'table'}))));
    summaryBox.id='wh-summary';
    T.$('wheels').append(viewIntro('Энкодеры колёс',
      'Сверьте счётчики с замерами рулеткой и угольником. Рабочие настройки робота не изменяются.','WheelCheck  ·  CSV'),
      group('actions',picker('new-files',true),picker('more-files',false),
        act('new','Открыть набор',()=>id('new-files').click(),'btn primary','folder'),
        act('add','Добавить файлы',()=>id('more-files').click()),
        act('demo','Пример',()=>confirm(demo)),act('json','Отчёт JSON',()=>{
          if(report) save('wheel-report-'+report.runs[0]+'.json',T.survey.serialize(report));
        },'btn outline','save'),e('a',{href:'#navigation',class:'link'},'Навигация',icon('east')),
        e('strong',{id:'wh-source'})),
      e('p',{class:'error',hidden:true,role:'alert',id:'wh-alert'}),
      note('Откройте один или несколько CSV из WheelCheck. Можно добавить к ним свои ведомости. Нажмите номер строки, чтобы посмотреть тики. Весь расчёт идёт локально.'),
      group('two-wide wh-grid',entry,detailsPanel),summaryBox,
      note('Для расчёта нужны от двух прямых в каждом направлении и отдельный контроль. Диапазон прямой от 35 до 400 см. Для дополнительной оценки поворота нужны дуги от 45° до 180° на месте. Условия согласуйте с наставником.'));
    demo();
    window.addEventListener('beforeunload',ev=>{if(hasDraft()){ev.preventDefault();ev.returnValue='';}});
  },show:reveal};
})();
