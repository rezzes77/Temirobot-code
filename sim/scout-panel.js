/* One event at a time. A score card opened from this panel is always a copy. */
(() => {
  'use strict';
  const T=window.Temi,F=T.scout;
  const {$,e,btn,option,fill,num,pct,save,message,icon,viewIntro}=T;
  const {group,note,block,subtitle,table,picker}=T.layout;
  const id=k=>$('ro-'+k);
  const eid=(k,tag='div',style='')=>e(tag,{id:'ro-'+k,class:style});
  const menu=(k,label,values,fn)=>picker('ro-'+k,label,values,fn);
  const title=(k,v)=>{id(k).textContent=v;};
  const filters={all:'Все матчи',a:'С первой командой',b:'Со второй командой',pair:'В одной паре',
    versus:'Друг против друга',flagged:'Особые отметки'};
  const stages={Q:'Квалификация',P:'Плей-офф'};
  const tags=['Красные','Синие'];
  const pretty=s=>s.split('-').reverse().join('.');
  const number=v=>'№ '+v;
  let data,selected,fixture,revision=0,loading=false,firstNum=null;
  const stage=()=>id('stage').value;
  const members=()=>[Number(id('a').value),Number(id('b').value)];
  function sideName(i,label) {return e('span',{class:i?'ro-blue':'ro-red'},label);}
  function changePair(a,b) {
    id('a').value=String(a);id('b').value=String(b);id('filter').value='pair';
    update();
    id('a').focus({preventScroll:true});
    id('pairs').scrollIntoView({block:'start'});
  }
  function showMatch(m) {
    fixture=m;
    const host=id('detail');
    if(!m) {
      host.replaceChildren(note('По выбранным условиям нет матчей. Измените фильтр или этап.'));
      return;
    }
    const title=m.level==='Finals'?'Финал':stages[m.stage];
    const sides=group('ro-sides',...m.sides.map((s,i)=>{
      const calc=m.result.rows[i];
      const score=group('row ro-sum',e('h4',null,sideName(i,tags[i])),
        e('strong',null,num(s.total)),e('span',null,calc.rp==null?'':num(calc.rp)+' RP*'));
      const slots=s.station.map(p=>group('ro-person',e('b',null,number(p.number)),e('span',null,F.slot(p)),
        F.reasons(p)?e('small',null,F.reasons(p)):null));
      const button=btn('Сравнить эту пару',()=>changePair(...s.team),'link','compare');
      return group('ro-team',score,...slots,button);
    }));
    const rows=[
      ['AUTO',...m.sides.map(s=>num(s.auto))],
      ['TELEOP',...m.sides.map(s=>num(s.tele))],
      ['За нарушения соперника',...m.sides.map(s=>num(s.credit))],
      ['TIP · авто + вручную',...m.sides.map(s=>s.input.autoTips+' + '+s.input.teleTips)],
      ['Очки FLOWER',...m.sides.map(s=>num(s.flower))],
      ['MINOR / MAJOR',...m.sides.map(s=>s.input.minor+' / '+s.input.major)]
    ];
    if(m.stage==='Q')rows.push(['SWARM · порог '+T.scoring.standard[0],...m.result.rows.map(s=>num(s.mobility))]);
    const trial=btn('Скопировать для пересчёта',()=>T.score.archive(m),'btn primary','score');
    trial.id='ro-copy';
    host.replaceChildren(subtitle(m.code+' · '+m.label,title),sides);
    if(!m.clean)host.append(e('p',{class:'callout'},'Особые отметки у участника. Матч исключён из сравнения обеих сторон.'));
    host.append(table(['Статья',...tags],rows,'Очки и действия матча'),
      group('actions',trial,e('a',{href:m.url,target:'_blank',rel:'noreferrer noopener',class:'link'},'FTC Events ↗')),
      note(m.stage==='Q'?'* Базовый расчёт RP альянса. Исключения для отдельных команд не применены. На матче действуют решения судей.':
        'В плей-офф очки ранжирования не начисляются.'));
  }
  function list(keep) {
    if(!selected)return;
    const [a,b]=members(),mode=id('filter').value;
    const matches=F.select(selected.matches,stage(),a,b,mode);
    title('shown','Показано · '+num(matches.length));
    const next=keep&&matches.includes(fixture)?fixture:matches[0];
    const host=id('list');
    host.replaceChildren();
    if(matches.length) {
      const header=group('ro-match ro-head',e('span',null,'Матч'),sideName(0,'Красные'),
        e('span',null,'Счёт'),sideName(1,'Синие'));
      host.append(header);
      for(const m of matches) {
        const pair=i=>group('ro-duet',...m.sides[i].team.map(n=>e('span',{class:n===a||n===b?'ro-highlight':''},n)));
        const row=e('button',{type:'button',class:'ro-match','aria-pressed':m===next?'true':'false',
          'aria-label':m.label+' · '+m.sides.map((s,i)=>tags[i]+' '+s.team.join(' и ')+', '+s.total).join('. ')+
            (m.clean?'':'. Особые отметки'),onclick:()=>{
            for(const prev of host.querySelectorAll('button'))prev.setAttribute('aria-pressed',prev===row?'true':'false');
            showMatch(m);
            if(matchMedia('(max-width:900px)').matches)id('detail').scrollIntoView({block:'start'});
          }},e('span',null,m.label+(m.clean?'':' *')),pair(0),
          e('strong',null,m.sides[0].total+' : '+m.sides[1].total),pair(1));
        host.append(row);
      }
    }
    host.scrollTop=0;
    showMatch(next);
    if(next!==matches[0]) {
      const chosen=host.querySelector('[aria-pressed="true"]');
      if(chosen)host.scrollTop=chosen.offsetTop-host.offsetTop-40;
    }
  }
  function summary() {
    const [a,b]=members(),stageKey=stage();
    const pair=[a,b].map(n=>F.profile(selected.matches,n,stageKey));
    const render=(title,fn)=>[title,...pair.map(fn)];
    const count=k=>p=>p.used?num(p[k])+' / '+num(p.used):'—';
    const value=k=>p=>p.used?num(p[k],Number.isInteger(p[k])?0:1):'—';
    const rate=k=>p=>!p.used?'—':pct(p[k],p.used,0)+' · '+count(k)(p);
    const names=[number(a),number(b)];
    const fields=[
      render('Учтено / записано',p=>p.used+' / '+p.all),
      render('Разных партнёров',value('partners')),
      render('LEAVE',rate('leave')),
      render('AUTO PARK',rate('autoPark')),
      render('Финальный PARK',rate('telePark'))];
    if(stageKey==='Q')fields.push(render('PARK повлиял на SWARM*',count('pivotal')));
    const results=[render('Без штрафных очков',value('net')),render('AUTO',value('auto')),
      render('TELEOP',value('tele')),render('TIP',value('tips')),
      render('Матчи с нарушениями',count('penalties'))];
    if(stageKey==='Q')results.push(render('Получен SWARM',count('swarm')));
    id('stats').replaceChildren(
      block(subtitle('Отметки по станции'),table(['Показатель',...names],fields,'Действия по номерам станции'),
        note(stageKey==='Q'?'* Если вычесть пять очков PARK только этой станции, сумма для SWARM опустится ниже 16. Остальные действия считаем неизменными.':
          'Прочерк означает отсутствие наблюдений после фильтрации.')),
      block(subtitle('Результаты альянсов'),table(['Показатель',...names],results,'Обе команды в альянсе'),
        note('В первых четырёх строках приведены медианы. Баллы, TIP и нарушения относятся к паре целиком. Медианы AUTO и TELEOP могут не складываться в медиану за матч.')));
    const together=F.select(selected.matches,stageKey,a,b,'pair').length;
    const opposed=F.select(selected.matches,stageKey,a,b,'versus').length;
    const all=selected.matches.filter(m=>m.stage===stageKey),omitted=all.filter(m=>!m.clean).length;
    title('links','В паре '+together+' · соперники '+opposed+' · на этапе '+all.length);
    title('warning',(omitted?'В '+omitted+' из '+all.length+' матчей есть особые отметки. Такие матчи видны в списке и исключены из сравнения. ':'')+
      (pair.some(p=>!p.used)?'Для одной из команд нет наблюдений на этом этапе.':
        pair.some(p=>p.used<5)?'Менее пяти наблюдений у одной из команд. Используйте таблицу для вопросов партнёру.':
          'Состав партнёров меняется. Не используйте эти числа как прогноз личных очков.'));
  }
  function update(keep=false) {
    if(!selected)return;
    summary();list(keep===true);
  }
  function pairChanged(ev) {
    const [a,b]=members();
    if(a===b)id(ev.target===id('a')?'b':'a').value=selected.roster.find(n=>n!==a);
    update();
  }
  async function eventChanged() {
    const rev=++revision,code=id('event').value;
    const prior=selected,old=members();
    selected=fixture=null;id('display').hidden=true;
    message(id('error'));
    if(!code)return;
    title('found','Распаковываем '+code+'…');
    try {
      const meta=data[code];
      const raw=await T.replay.bundled(meta[5]).json();
      if(rev!==revision)return;
      selected=F.make(code,meta,raw);
      const list=selected.roster,candidates=selected.matches;
      for(const key of ['a','b'])id(key).replaceChildren(...list.map(n=>option(n,number(n))));
      const a=list.includes(firstNum)?firstNum:prior&&list.includes(old[0])?old[0]:candidates[0].numbers[0];
      let stageKey=stage();
      const available=new Set(candidates.map(m=>m.stage));
      if(!candidates.some(m=>m.stage===stageKey&&m.numbers.includes(a)))
        stageKey=candidates.find(m=>m.numbers.includes(a)).stage;
      id('stage').value=stageKey;
      for(const item of id('stage').options)item.disabled=!available.has(item.value);
      const main=candidates.find(m=>m.stage===stageKey&&m.numbers.includes(a));
      const b=prior&&list.includes(old[1])&&old[1]!==a?old[1]:main.numbers[main.numbers.indexOf(a)^1];
      id('a').value=a;id('b').value=b;
      id('filter').value=firstNum?'a':'all';
      title('found','Найдено · '+num(id('event').options.length));
      title('identity',code+' · '+pretty(selected.day)+' · Команд '+list.length+' · Матчей '+candidates.length);
      id('display').hidden=false;
      update();
    } catch(err) {
      if(rev===revision) {
        selected=fixture=null;message(id('error'),err.message);title('found','Ошибка чтения');
      }
    }
  }
  function search(preferred) {
    if(!data)return;
    const extra=id('set').value==='extra',q=id('query').value.trim();
    const found=F.find(data,extra,q);
    firstNum=/^#?[0-9]+$/.test(q)?Number(q.replace('#','')):null;
    const menu=id('event'),previous=menu.value;
    menu.replaceChildren(...found.map(code=>option(code,code+' · '+pretty(data[code][1]))));
    if(!found.length) {
      revision++;
      title('found','Совпадений нет');
      id('display').hidden=true;selected=fixture=null;
      message(id('error'),'Проверьте номер команды или код турнира. События без отбора находятся в отдельной выборке.');
      return;
    }
    menu.value=found.includes(preferred)?preferred:found.includes(previous)?previous:found[0];
    eventChanged();
  }
  function exportPlan() {
    if(!selected)return;
    const [a,b]=members();
    save(selected.code+'-'+stage()+'-'+a+'-'+b+'.txt',F.notes(selected,stage(),a,b,fixture),'text/plain;charset=utf-8');
  }
  function setup() {
    data=window.TEMIROBOT_SCOUT;loading=false;
    if(!data||!data.KZAKQ1) {message(id('error'),'Нет локального указателя. Проверьте файл scout-data.js.');return;}
    id('find').disabled=false;id('set').disabled=false;id('query').disabled=false;
    search('KZAKQ1');
  }
  function load() {
    if(data||loading)return;
    if(window.TEMIROBOT_SCOUT) {setup();return;}
    loading=true;
    const s=e('script',{src:'scout-data.js',onload:setup,onerror:()=>{
      loading=false;s.remove();
      message(id('error'),'Не удалось загрузить локальный файл scout-data.js. Откройте раздел после восстановления папки sim.');
    }});
    document.head.append(s);
  }
  function init() {
    const query=e('input',{id:'ro-query',maxlength:30,type:'search',placeholder:'Например, 23088 или KZ',autocomplete:'off'});
    const submit=e('button',{class:'btn primary',id:'ro-find',type:'submit'},icon('focus'),'Найти');
    const form=e('form',{class:'ro-search',onsubmit:ev=>{ev.preventDefault();search();}},
      menu('set','События',{main:'Основная выборка',extra:'Без отбора'},()=>search()),
      e('label',null,'Команда или код',query),submit,menu('event','Турнир',{},eventChanged),
      eid('found','span','note'));
    const saveBtn=btn('План разбора',exportPlan,'btn outline','library');
    saveBtn.id='ro-export';
    const controls=e('div',{id:'ro-pairs',class:'fields'},menu('stage','Этап',stages,()=>update()),
      menu('a','Первая команда',{},pairChanged),menu('b','Вторая команда',{},pairChanged),
      saveBtn,eid('links','strong','note'));
    const scroll=eid('list');scroll.setAttribute('role','region');scroll.setAttribute('aria-label','Матчи этапа');
    const left=block(subtitle('Протоколы'),group('fields',menu('filter','Показать',filters,()=>list(false)),
      eid('shown','strong','note')),scroll,
      note('Звёздочкой отмечен матч с DQ, неявкой, дополнительной игрой либо отметкой об отсутствии на поле у одного из четырёх участников. Число совместных игр включает эти строки.'));
    const container=eid('display','div','stack');container.hidden=true;
    container.append(eid('identity','h3'),controls,eid('stats','div','ro-split'),eid('warning','p','callout'),
      group('ro-draw',left,eid('detail','section','block')));
    const intro=viewIntro('Команды и матчи','Выберите турнир и два номера. Сравните станции и откройте любую игру для пересчёта.',null);
    intro.append(e('a',{href:'#season',class:'link'},'К сводке сезона'));
    $('scout').append(intro,form,e('p',{id:'ro-error',class:'error',hidden:true,role:'alert'}),container,
      note('Срез 26.12.2026 · FIRST FTC Events через FTCScout. Только для некоммерческого использования. Номера на первом экране взяты из первой квалификации KZAKQ1. Ссылка FTC Events открывает сайт при наличии сети. Методы и ограничения описаны в docs/SCOUT.md.'));
    submit.disabled=id('set').disabled=query.disabled=true;
    title('found','Загрузка указателя…');
  }
  T.modules.scout={init,show:load};
})();
