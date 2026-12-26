/* Training only. Sheet and compact RC summaries stay in this tab until explicit export. */
(() => {
  'use strict';
  const T=window.Temi,{ $,e,btn,icon,option,reader,observers:O,num,viewIntro,message,modal,close,notify,save }=T;
  const {group,block,note,stats,subtitle,table}=T.layout;
  const captions={
    run:'Код запуска RC',variant:'Вариант',session:'Сессия',pair:'Пара',driver:'Водитель',side:'Альянс',
    position:'Позиция',battery_band:'Заряд',hive_nectar:'NECTAR в CELL',hive_pollen:'POLLEN в CELL',
    window_ms:'Наблюдали, мс',pickup_attempts:'Попытки подбора',pickups_ok:'Входы',feed_attempts:'Попытки подачи',
    single_feeds:'Одиночные подачи',exits:'Выходы',hits:'Попадания',full_cycles:'Полные циклы',
    interventions:'Вмешательства',jams:'Застревания',false_permits:'Ложные разрешения',
    repeat_feeds:'Лишние подачи',leave:'LEAVE в AUTO',park:'PARK',alliance_tips:'TIP альянса',
    critical:'Критический отказ',durations_ms:'Длительности циклов, мс',park_ms:'Парковка, мс'
  };
  const tips={run:'T… из Log',driver:'D01',session:'S1',pair:'P01',position:'H1',battery_band:'B1',
    durations_ms:'8900|11200',window_ms:'до 120000'};
  const options={variant:[['A','A'],['B','B']],side:[['RED','Красный'],['BLUE','Синий']]};
  const initial=O.fields.slice(0,9).filter(k=>k!=='source');
  let rows=new Map(), logs=new Map(), source='FIELD', editId='', draft=false, dirty=false, busy=false;
  const field=k=>$('obs-'+k);
  const action=(key,title,callback,style,glyph)=>{const b=btn(title,callback,style,glyph);b.id='obs-'+key;return b;};
  const failure=err=>message(field('error'),err?.message||'');
  function unsaved(ev) { if(draft || dirty) {ev.preventDefault();ev.returnValue='';} }
  function status() {
    field('download').disabled=busy || !rows.size || draft;
    field('store').disabled=busy;
    field('status').textContent=draft?'Черновик ещё не добавлен':dirty?'Скачайте изменённый лист':'Вкладка без автосохранения';
    field('status').classList.toggle('changed',draft||dirty);
    field('editor').disabled=busy;
    for(const name of ['blank','demo','import','sync','discard','detach']) field(name).disabled=busy;
    field('detach').hidden=logs.size===0;
    field('discard').hidden=!draft && !editId;
    if(draft||dirty) window.addEventListener('beforeunload',unsaved);
    else window.removeEventListener('beforeunload',unsaved);
  }
  function change() {
    draft=true; status(); failure();
    const hit=logs.get(field('run').value.trim());
    field('hint').textContent=hit?hit.phase+' · '+hit.profile:'Без ФИО и серийных номеров';
    const danger=O.fields.slice(20,23).concat('critical').some(k=>Number(field(k).value)>0);
    message(field('alarm'),danger?'Остановите испытание. Сообщите наставнику и разберите причину до следующей попытки.':'');
  }
  function input(key) {
    const list=options[key] || (O.binary.includes(key)?[['0','Нет · 0'],['1','Да · 1']]:null);
    const required=initial.includes(key);
    const attrs={id:'obs-'+key,autocomplete:'off',oninput:change,spellcheck:'false','aria-required':String(required)};
    const current=list?e('select',attrs,option('',required?'Выбрать':'—'),...list.map(v=>option(...v))):
        e('input',{...attrs,type:'text',maxlength:key==='durations_ms'?1024:required?80:8,
          inputmode:required||key==='durations_ms'?'text':'numeric',placeholder:tips[key]||'—'});
    return e('label',{class:'obs-control obs-'+key},captions[key],current);
  }
  const inputs=(...keys)=>group('obs-grid',...keys.map(input));
  function clearEditor(row) {
    editId=row?.run||'';
    for(const k of Object.keys(captions)) field(k).value=row?.[k]??'';
    field('run').readOnly=!!editId;
    field('heading').textContent=editId?'Правка '+editId:'Новый запуск';
    field('store').textContent=editId?'Сохранить в лист':'Добавить в лист';
    field('hint').textContent=editId && logs.has(editId)?logs.get(editId).phase+' · '+logs.get(editId).profile:
      'Без ФИО и серийных номеров';
    message(field('alarm')); failure(); draft=false; status();
  }
  function ask(title,explanation,confirm,work) {
    modal(title,e('p',null,explanation),group('actions',action('confirm',confirm,()=>{close();work();},'btn primary'),
        btn('Отмена',close)));
  }
  function discard(work) {
    if(busy) return;
    if(draft) ask('Сбросить черновик?','Введённые изменения ещё не добавлены в лист.','Сбросить',work);
    else work();
  }
  function replace(work) {
    if(busy) return;
    if(dirty||draft) ask('Заменить текущий лист?','В нём остались несохранённые данные. Для сохранения отмените замену, добавьте черновик в лист и скачайте CSV.','Заменить',work);
    else work();
  }
  function onEdit(row) {
    discard(()=>{clearEditor(row);field('heading').scrollIntoView({block:'start'});field('variant').focus({preventScroll:true});});
  }
  function onRemove(id) {
    if(busy || draft) {notify('Сначала добавьте черновик или отмените изменения.');return;}
    ask('Убрать запись '+id+'?','Изменится только этот лист. Исходные файлы останутся на диске.','Убрать',()=>{
      rows.delete(id);dirty=true;clearEditor();render();
    });
  }
  function store() {
    if(busy) return;
    try {
      const candidate=O.validate({source,...Object.fromEntries(Object.keys(captions).map(k=>[k,field(k).value.trim()]))});
      if(rows.has(candidate.run) && candidate.run!==editId) throw Object.assign(new Error('Такой код уже есть в листе.'),{key:'run'});
      const updated=new Map(rows);updated.set(candidate.run,candidate);
      const fresh=O.records(updated.values());
      O.evaluate(fresh,logs);
      rows=fresh;dirty=true;
      const label=editId?'Обновлено':'Добавлено';
      clearEditor();render();
      notify(label+' · '+candidate.run+'. Скачайте CSV перед закрытием.');
      field('heading').scrollIntoView({block:'start'});
    } catch(err) {
      const item=err.key?field(err.key):null;
      const detail=Object.keys(captions).reduce((s,k)=>s.replace(' '+k+'.',' «'+captions[k]+'».'),err.message);
      message(field('error'),(captions[err.key]?captions[err.key]+' · ':'')+detail);
      if(item) item.focus({preventScroll:true});
      field('error').scrollIntoView({block:'center'});
    }
  }
  function reset(newRows=new Map(),rc=new Map()) {
    O.evaluate(newRows,rc);
    rows=newRows;logs=rc;source=rows.values().next().value?.source||'FIELD';dirty=false;
    clearEditor();render();
  }
  function example() {
    const data=window.TEMIROBOT_DEMO;
    reset(O.parse(data.observer),new Map([...reader.parse(data.robot)].map(([k,r])=>[k,O.snapshot(r)])));
  }
  async function read(files,rc) {
    if(!files.length || busy) return;
    busy=true;status();failure();
    try {
      if(rc) {
        if(files.length>100 || files.reduce((s,f)=>s+f.size,0)>64*1024*1024)
          throw new Error('За один раз выберите до 100 журналов общим размером до 64 МиБ.');
        const batch=new Map(logs);
        for(const f of files) {
          if(f.size>reader.limit) throw new Error('Слишком большой файл RC. Предел на один CSV составляет 8 МиБ.');
          for(const [id,r] of reader.parse(await f.text())) {
            if(batch.has(id)) throw new Error('Код '+id+' уже есть в RC. Для замены уберите привязку и выберите всю серию заново.');
            if(batch.size>=O.maxRows) throw new Error('В наборе уже есть 500 журналов.');
            const summary=O.snapshot(r);
            if(summary.simulated && source==='FIELD') throw new Error('Полевой лист не принимает журнал симулятора.');
            batch.set(id,summary);
          }
        }
        O.evaluate(rows,batch);logs=batch;render();
        notify('Сопоставление по коду запуска выполнено.');
      } else {
        if(files[0].size>O.limit) throw new Error('Нужен файл наблюдений до 2 МиБ.');
        const fresh=O.parse(await files[0].text());
        busy=false;
        replace(()=>reset(fresh));
      }
    } catch(err) {failure(err);}
    finally { busy=false;status(); }
  }
  function download() {
    if(!rows.size || draft || busy) return;
    save(source==='FIELD'?'observer.csv':'observer-synthetic.csv',O.encode(rows.values()),'text/csv;charset=utf-8');
    dirty=false;status();
    notify('Проверьте сохранённый CSV в загрузках. Журналы RC храните отдельно.');
  }
  function comparison(list) {
    if(!list.length) return note('После выгрузки RC добавьте журналы с теми же кодами. Для сравнения нужны A и B при одинаковых условиях.');
    const show=e('div',{id:'obs-results',class:'stack'});
    const select=e('select',{id:'obs-group','aria-label':'Сопоставимые группы',onchange:refresh},
      ...list.map((g,i)=>option(i,[g.phase,g.window?num(g.window)+' мс':'окно неизвестно',g.profile].join(' · '))));
    function refresh() {
      const g=list[select.selectedIndex];
      const lines=g.results.map(r=>[r.label,r.count,r.count?r.a+'/'+r.ad:'—',r.count?r.b+'/'+r.bd:'—',
        r.count?(r.delta>0?'+':'')+num(r.delta,1):'—']);
      show.replaceChildren(note('Запусков в группе '+g.n+'. Пар с одинаковыми условиями '+g.pairs.length+'.'),
        table(['Показатель','Пар','A','B','B−A, п. п.'],lines,'Доли успешных попыток по парам'),
        note('У каждого показателя своя выборка. Оба результата должны быть известны и оба числа попыток больше нуля.'));
    }
    refresh();
    return group('stack',select,show);
  }
  function render() {
    const {details,groups,unmatched}=O.evaluate(rows,logs);
    field('source').textContent=source==='FIELD'?'Полевой лист · FIELD':'Учебный лист · SYNTHETIC';
    field('source').classList.toggle('synthetic',source==='SYNTHETIC');
    const entries=[...rows.values()].reverse(),blocked=entries.filter(r=>details.get(r.run).urgent.length);
    const pairTotal=groups.reduce((n,g)=>n+g.pairs.length,0);
    field('overview').replaceChildren(stats([['Запусков',rows.size],['Есть RC',logs.size-unmatched.length],
      ['Пар A/B',pairTotal],['Отказы',blocked.length]]));
    message(field('danger'),blocked.length?'Приостановите испытания. Разберите с наставником '+blocked.map(r=>r.run).slice(0,5).join(', ')+
      (blocked.length>5?' и ещё '+(blocked.length-5):'')+'.':'');
    const list=field('list');
    list.replaceChildren(...entries.map(r=>{
      const s=logs.get(r.run),d=details.get(r.run),problem=d.urgent.length>0;
      const values=[...d.urgent,...d.review];
      const edit=btn('Изменить',()=>onEdit(r),'link');edit.setAttribute('aria-label','Изменить '+r.run);
      const remove=btn('Убрать',()=>onRemove(r.run),'link');remove.setAttribute('aria-label','Убрать '+r.run);
      return group('obs-record',group('row flow',e('strong',null,r.run+' · '+r.variant),
        e('span',{class:'tag'},r.pair+(d.paired?' · A/B':''))),
        note([r.driver,r.side,r.position,s?.phase||'Этап неизвестен',r.window_ms?num(r.window_ms)+' мс':'Без времени'].join(' · ')),
        e('p',{class:problem?'obs-urgent':'note'},values.length?values.join(' · '):'Показания счётчиков совпали'),
        group('actions',edit,remove));
    }));
    if(!entries.length) list.append(note('Лист пуст. Один запуск соответствует одной строке CSV.'));
    field('rc').textContent=logs.size?'Выбрано '+logs.size+'. Без наблюдения '+unmatched.length+
      (unmatched.length?' · '+unmatched.slice(0,5).join(', ')+(unmatched.length>5?'…':''):''):'Журналы RC не выбраны.';
    field('comparison').replaceChildren(comparison(groups));
    status();
  }
  const upload=(id,rc)=>e('input',{type:'file',id:'obs-'+id,accept:'.csv,text/csv',multiple:rc,hidden:true,
    onchange:ev=>{const input=ev.target,items=[...input.files];input.value='';read(items,rc);}});
  const warning=id=>e('p',{class:'error',role:'alert',hidden:true,id:'obs-'+id});
  const box=id=>e('div',{id:'obs-'+id});
  function init() {
    const editor=e('fieldset',{class:'stack',id:'obs-editor'},
      block(group('row block-title',e('h3',{id:'obs-heading'},'Новый запуск'),e('span',{id:'obs-hint',class:'note'})),
        note('Укажите все восемь кодов. Внутри пары меняйте только вариант. Условия отмечайте по факту.'),
        inputs(...initial),inputs('hive_nectar','hive_pollen','window_ms'),
        note('Мячи в верхней CELL на старте. Полное окно AUTO длится 30 000 мс, TeleOp длится 120 000 мс.')),
      block(subtitle('Что произошло','Только наблюдаемые события'),
        note('Пустое поле означает «не измеряли». Вводите 0 только после проверки. Потеря цели камерой не подтверждает вход.'),
        inputs('pickup_attempts','pickups_ok','interventions','feed_attempts','single_feeds','exits','hits','full_cycles'),
        inputs('durations_ms','park','park_ms','leave','alliance_tips'),
        note('Цикл длится от подбора до восстановления готовности. Разделяйте времена символом |. Отдельно укажите длительность PARK.')),
      block(subtitle('Проверка с наставником'),inputs('jams','false_permits','repeat_feeds','critical'),warning('alarm'),
        group('actions',action('store','Добавить в лист',store,'btn primary'),action('discard','Отменить правку',()=>discard(()=>clearEditor())))));
    const management=block(subtitle('Лист наблюдений'),box('overview'),warning('danger'),
      group('actions',action('download','Скачать CSV',download,'btn primary','save'),
        e('span',{id:'obs-status',class:'note',role:'status'})),
      e('div',{id:'obs-list'}));
    const results=block(subtitle('Сравнение A/B'),
      note('Приложите файлы Recorder после тренировки. Сверка по коду не меняет записи наблюдателя.'),
      group('actions',action('sync','Добавить RC',()=>field('robot').click(),'btn outline','folder'),
        action('detach','Убрать RC',()=>{logs=new Map();failure();render();},'link')),
      e('p',{id:'obs-rc',class:'note'}),box('comparison'),
      note('Журналы с отказами остаются в выборке. Проценты не дают разрешения на запуск.'));
    $('practice').append(viewIntro('Наблюдатель A/B','Запишите то, что видели на тренировке. Перед закрытием вкладки скачайте лист.'),
      group('actions',e('span',{class:'tag',id:'obs-source'}),upload('robot',true),upload('csv',false),
        action('import','Открыть лист',()=>field('csv').click(),'btn outline','folder'),
        action('demo','8 учебных запусков',()=>replace(example)),
        action('blank','Новый полевой лист',()=>replace(()=>reset())),
        e('a',{class:'btn outline',href:'#log'},icon('pulse'),'К журналу')),
      warning('error'),group('obs-layout',editor,group('stack',management,results)));
    reset();
  }
  T.modules.practice={init};
})();
