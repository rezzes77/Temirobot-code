/* Post-practice score editor. Only derived values are shown. Never writes to a replay or RC. */
(() => {
  'use strict';
  const T=window.Temi, S=T.scoring;
  const {$,e,btn,icon,modal,close,notify,viewIntro,view,num,save,message}=T;
  const {group,block,subtitle,note,picker}=T.layout;
  const names=['Красные','Синие'],namesByBall={P:'POLLEN',R:'Красный NECTAR',B:'Синий NECTAR'};
  const titles=['LEAVE','PARK в AUTO','PARK в TeleOp','TIP до TeleOp','TIP в TeleOp','Верхняя CELL','GARDEN','Нарушения MINOR','Нарушения MAJOR'];
  const units=['3 × робот','5 × робот','5 × робот','20 × TIP','20 × TIP','2 × мяч','1 × мяч','+5 сопернику','+20 сопернику'];
  const zones=['Верхняя','Левая','Нижняя','Правая'];
  const defaults=['SWARM','POLLINATOR 1','POLLINATOR 2'];
  const id=k=>'sc-'+k,el=k=>$(id(k));
  const action=(key,label,handle,cls='btn outline',symbol)=>{
    const button=btn(label,handle,cls,symbol);button.id=id(key);return button;
  };
  const jump=(href,label,glyph)=>e('a',{class:'link',href},icon(glyph),label);
  const getField=(k,i)=>el(k+'-'+i);
  const side=(i,text)=>e('span',{class:i?'sc-b':'sc-r'},text);
  const signed=n=>(n>0?'+':'')+num(n);
  const unsaved=e=>{e.preventDefault();e.returnValue='';};
  let state=S.example(),origin='Учебный пример',dirty=false,pending=false,revision=0;
  function mark(value) {
    dirty=value;
    if(value) window.addEventListener('beforeunload',unsaved);
    else window.removeEventListener('beforeunload',unsaved);
    el('status').textContent=origin+(value?' · есть изменения':'');
  }
  function ask(title,reason,yes,action) {
    modal(title,e('p',null,reason),group('actions',
      btn('Отмена',close),btn(yes,()=>{close(); action();},'btn primary')));
  }
  function replace(next,source) {
    const proceed=()=>{
      state=next;
      origin=source;
      close();
      if(T.modules.score.ready) populate();
      view('score');
    };
    if(dirty)ask('Заменить расчёт?','В расчёте есть несохранённые изменения. Текущая база и вариант будут заменены.','Заменить',proceed);
    else proceed();
  }
  function invalid(field,bad) {
    if(bad) field.setAttribute('aria-invalid','true');else field.removeAttribute('aria-invalid');
  }
  function numeric(field,width,lo,hi,why) {
    const s=field.value.trim();
    const n=/^\d+$/.test(s) && s.length<=width?Number(s):NaN;
    const bad=!(n>=lo&&n<=hi);
    invalid(field,bad);
    if(bad)throw new Error(why+' · введите целое число от '+lo+' до '+hi+'.');
    return n;
  }
  function read() {
    const v=S.copy(state);
    v.kind=el('kind').value;
    for(const x of $('score').querySelectorAll('[aria-invalid=true]'))invalid(x,false);
    v.trial.sides.forEach((a,i)=>S.columns.forEach((k,j)=>{
      const field=getField(k,i);
      a[k]=numeric(field,2,0,S.caps[j],names[i]+' · '+titles[j]);
    }));
    v.trial.flowers=zones.map((z,i)=>{
      const field=getField('balls',i);
      const s=field.value.toUpperCase().replaceAll(' ','');
      if(/[^PRB]/.test(s) || s.length>56) {
        invalid(field,true);
        throw new Error(z+' FLOWER. Введите латинские P, R, B снизу вверх.');
      }
      return s;
    });
    if(v.kind==='QUALIFICATION') {
      v.limits=defaults.map((k,i)=>numeric(getField('limit',i),2,1,99,k));
      if(v.limits[2]<v.limits[1]) {
        invalid(getField('limit',2),true);
        throw new Error('Второй порог TIP не может быть ниже первого.');
      }
    } else v.limits.forEach((x,i)=>getField('limit',i).value=x);
    return v;
  }
  function populate() {
    revision++;
    el('kind').value=state.kind;
    state.trial.sides.forEach((a,i)=>S.columns.forEach(k=>getField(k,i).value=a[k]));
    state.trial.flowers.forEach((s,i)=>getField('balls',i).value=s);
    state.limits.forEach((x,i)=>getField('limit',i).value=x);
    mark(false); message(el('file-error'));
    render();
  }
  function lookup(f,key,i) {
    return f.rows[i][key];
  }
  function compare(pair) {
    const {base,trial}=pair;
    const qual=state.kind==='QUALIFICATION';
    const table=e('table',{class:'table score-table','aria-label':'Разбивка очков и разница с базой'});
    const tr=(title,values,cls)=>e('tr',{class:cls},e('th',{scope:'row'},title),...values.map(v=>e('td',null,v)));
    const head=e('tr',null,e('th',{scope:'col'},'Очки'),...[0,1].map(i=>e('th',{scope:'col'},side(i,names[i]))));
    const body=e('tbody');
    for(const [key,title] of [['auto','AUTO'],['telePark','PARK в TeleOp'],['teleHive','TIP в TeleOp'],
        ['cell','Верхняя CELL'],['garden','GARDEN'],['bottom','Нижний NECTAR'],['owned','Владение FLOWER'],
        ['tele','TeleOp'],['credit','Нарушения соперника'],['total','Итог']]) {
      body.append(tr(title,[0,1].map(i=>{
        const x=lookup(trial,key,i),delta=x-lookup(base,key,i);
        return e('span',null,delta!==0&&e('small',{class:'sc-diff'},signed(delta)),num(x));
      }),['auto','tele','total'].includes(key)?'subtotal':''));
    }
    if(qual) {
      body.append(tr('RP за исход',trial.rows.map(r=>r.win)));
      defaults.forEach((label,i)=>{
        body.append(tr(label,trial.rows.map(r=>e('span',{class:r.bonus[i]?'sc-reached':''},
          r.progress[i]+' / '+state.limits[i],r.bonus[i]===1&&e('b',null,' +1')))));
      });
      body.append(tr('Итог RP',trial.rows.map(r=>r.rp),'subtotal'));
    }
    table.append(e('thead',null,head),body);
    return table;
  }
  function scoreboard(data) {
    const {base,trial}=data,qual=state.kind==='QUALIFICATION';
    const card=(r,i)=>{
      const ref=base.rows[i],delta=r.total-ref.total;
      return group('sc-total',side(i,names[i]),e('strong',{id:id('total-'+i)},num(r.total)),
        qual&&e('b',{id:id('rp-'+i)},r.rp+' RP'),
        e('small',null,'База ',num(ref.total),qual?' · '+ref.rp+' RP':'',delta?'  ('+signed(delta)+')':''));
    };
    const message=trial.lead===0?(qual?'Ничья':'Нужен дополнительный матч'):
      (trial.lead>0?'Красные':'Синие')+' впереди на '+Math.abs(trial.lead);
    el('review').replaceChildren(group('sc-pair',trial.rows.map(card)),
      e('div',{id:id('lead'),class:'sc-result'},message),compare(data),
      note(qual?'Бонусы доступны обеим сторонам. Учтены достижения альянса до индивидуальных исключений.':
        'В плей-офф нет RP. Сравнение приведено для матча без дисквалификаций.'));
    el('review').hidden=false;
    el('brief').textContent=trial.rows.map((r,i)=>names[i]+' '+r.total+(qual?' · '+r.rp+' RP':'')).join('    ');
  }
  function drawFlowers(result) {
    for(let i=0;i<4;i++) {
      const balls=getField('glyphs',i),s=state.trial.flowers[i],stack=result.stacks[i];
      balls.replaceChildren(...[...s].map(c=>e('span',{class:'sc-ball sc-'+c,title:namesByBall[c]},c)));
      if(!s)balls.append(e('span',{class:'note'},'Пусто'));
      getField('owner',i).replaceChildren(...(stack.low<0?['Нет NECTAR']:
        [side(stack.low,names[stack.low]+' +5 за нижний'),side(stack.high,names[stack.high]+' +'+stack.points+' за владение')]));
    }
    const {n,count}=result.inventory;
    el('counts').textContent='В зачётных объёмах '+n+' из 56. В четырёх FLOWER · P '+count.P+' · R '+count.R+' · B '+count.B+'.';
  }
  function render() {
    const qual=el('kind').value==='QUALIFICATION';
    el('rules').hidden=!qual;
    try {
      const next=read(),result=S.evaluate(next);
      state=next;
      message(el('error'));
      el('save').disabled=el('set-base').disabled=false;
      scoreboard(result);
      drawFlowers(result.trial);
    } catch(err) {
      el('review').hidden=true;
      el('brief').textContent=err.message;
      message(el('error'),err.message);
      el('save').disabled=el('set-base').disabled=true;
      el('counts').textContent='';
      for(let i=0;i<4;i++) {
        getField('glyphs',i).replaceChildren();
        getField('owner',i).textContent='';
      }
      return;
    }
  }
  function edit() { revision++; mark(true);render(); }
  function entry(key,value,extra) {
    return e('input',{type:'text',id:id(key),inputmode:'numeric','aria-label':value,autocomplete:'off',
      maxlength:2,oninput:edit,...extra});
  }
  function step(key,index,j) {
    const title=names[index]+' · '+titles[j],k=key+'-'+index;
    const field=entry(k,title);
    const change=by=>{
      const now=Number(field.value);
      field.value=T.clamp((Number.isInteger(now)?now:0)+by,0,S.caps[j]);
      edit();
    };
    const control=(by,label)=>e('button',{type:'button',id:id(k+(by>0?'-plus':'-minus')),
      'aria-label':label+' · '+title,onclick:()=>change(by)},by>0?'+':'−');
    return group('sc-step',control(-1,'Уменьшить'),field,control(1,'Увеличить'));
  }
  function actions() {
    return block(subtitle('Действия альянсов','Вводите количество'),
      group('sc-rows',group('sc-row sc-head',e('strong',null,'Факт'),side(0,names[0]),side(1,names[1])),
        S.columns.map((k,j)=>group('sc-row',e('span',null,titles[j],e('small',null,units[j])),step(k,0,j),step(k,1,j)))),
      note('PARK и LEAVE отмечайте после оценки роботов. TIP до начала TeleOp входит в AUTO. Нарушение запишите тому, кто его совершил.'));
  }
  function flowers() {
    const row=(label,i)=>{
      const field=entry('balls-'+i,label+' FLOWER · снизу вверх',{inputmode:'text',maxlength:112,placeholder:'P R B',spellcheck:'false'});
      const insert=letter=>{
        field.value=letter?field.value+letter:field.value.trimEnd().slice(0,-1);
        edit();
      };
      const chip=c=>e('button',{id:id('add-'+c+'-'+i),class:'sc-add sc-'+c,type:'button',onclick:()=>insert(c),
          title:'Добавить '+namesByBall[c],'aria-label':label+' FLOWER · добавить '+namesByBall[c]},c);
      const undo=btn('',()=>insert(''),'icon','undo');
      undo.setAttribute('aria-label',label+' FLOWER · убрать последний');undo.id=id('pop-'+i);
      return group('sc-flower',e('label',{for:field.id},label+' FLOWER'),
        group('sc-input',field,chip('P'),chip('R'),chip('B'),undo),
        e('div',{class:'sc-glyphs',id:id('glyphs-'+i),'aria-hidden':true}),
        e('div',{class:'sc-owners',id:id('owner-'+i)}));
    };
    return block(subtitle('FLOWER','Снизу вверх'),
      note('Учитывайте только мячи, которые хотя бы частично попали в объём между средним и верхним кольцами. Латинские P — POLLEN, R и B — красный и синий NECTAR.'),
      group('sc-flowers',zones.map(row)),e('p',{class:'note',id:id('counts')}));
  }
  function thresholds() {
    const reset=()=>{
      S.standard.forEach((x,i)=>getField('limit',i).value=x);
      edit();
    };
    return e('details',{class:'sc-rules block',id:id('rules')},
      e('summary',null,'Пороги RP для двух вариантов'),
      group('sc-limits',defaults.map((label,i)=>e('label',null,label,entry('limit-'+i,label)))),
      note('Стандартные пороги TU15. Изменяйте их только по подтверждённым данным конкретного события. Пороги и этап общие для базы и варианта.'),
      action('standard','Вернуть 16 / 4 / 7',reset,'link','undo'));
  }
  function pin() {
    ask('Запомнить новый ориентир?','Текущий вариант станет базой. Первоначальные числа можно будет восстановить из сохранённого файла или повторным открытием примера.','Запомнить',()=>{
      state.base=S.copy(state.trial);
      state.seed=null;
      origin='Своя база';
      edit();
      notify('База обновлена');
    });
  }
  function undo() {
    ask('Вернуть базовые значения?','Текущие количества и порядок мячей будут заменены. Пороги и этап сохранятся.','Вернуть',()=>{
      const changed=dirty || JSON.stringify(state.base)!==JSON.stringify(state.trial);
      state.trial=S.copy(state.base);
      populate(); mark(changed);
    });
  }
  async function readFile(input) {
    const file=input.files?.[0];
    if(!file || pending)return;
    pending=true;
    const token=revision;
    el('load').disabled=true;
    input.value='';
    try {
      if(file.size>S.maxBytes)throw new Error('Файл расчёта до 16 КиБ.');
      const next=S.load(await file.text());
      if(revision!==token)throw new Error('Данные изменились во время чтения. Повторите открытие.');
      message(el('file-error'));
      replace(next,next.seed===null?'Расчёт из файла':'Из файла · старт '+next.seed);
    } catch(err) {
      message(el('file-error'),err.message);
    } finally {pending=false;el('load').disabled=false;}
  }
  function download() {
    save('Temirobot-score.json',S.serialize(state));
    mark(false);
    notify('Создан файл с базой и вариантом');
  }
  function init() {
    const file=e('input',{type:'file',id:id('file'),accept:'.json,application/json',hidden:true,onchange:ev=>readFile(ev.target)});
    const toolbar=group('row flow',group('actions',jump('#season','К сезону','cup'),jump('#match','К матчу','field')),
      group('actions',action('example','Пример',()=>replace(S.example(),'Учебный пример'),'btn outline','library'),
        action('clear','С нуля',()=>replace(S.sheet(),'Новый расчёт'),'btn outline','erase'),
        action('load','Открыть',()=>file.click(),'btn outline','folder'),
        action('save','Сохранить',download,'btn primary','save'),file));
    const result=e('aside',{class:'sc-side','aria-label':'Сравнение с базой'},
      e('div',{id:id('error'),class:'error',role:'alert',hidden:true}),
      e('div',{id:id('review'),class:'sc-review block'}));
    $('score').append(toolbar,
      viewIntro('Пересчёт очков','Измените итог тренировки и сравните с базой. Исходный матч останется прежним.','BIOBUZZ · TU15'),
      e('div',{id:id('file-error'),class:'error',role:'alert',hidden:true}),
      group('sc-options',picker(id('kind'),'Этап',T.name.kind,edit),
        e('div',{id:id('status'),class:'note'}),
        group('actions',action('set-base','Запомнить как базу',pin,'btn outline','check'),
          action('restore','Вернуть базу',undo,'btn outline','undo'))),
      e('output',{id:id('brief'),'aria-live':'polite','aria-atomic':true}),
      group('sc-grid',group('stack',actions(),flowers(),thresholds()),result),
      note('Расчёт для разбора после тренировки. Нет связи с полем. Складываются подтверждённые достижения двух роботов на каждой стороне. Дисквалификации и индивидуальные исключения не учитываются. Количество предметов в зонах проверяется суммарно. Положение проверяет наблюдатель.'));
    populate();
  }
  T.modules.score={init};
  T.score={archive(match) {
    const next=S.sheet(match.state,match.kind);
    S.evaluate(next);
    replace(next,'Копия · '+match.code+' '+match.label+(match.clean?'':' · особые отметки'));
  },open(game) {
    try {
      const next=S.transfer(game);
      replace(next,'Копия повтора · старт '+next.seed);
    } catch(err) {close(); notify(err.message);}
  }};
})();
