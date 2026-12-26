/* Paired simulation results, official-score snapshot and independent navigation study. */
(() => {
  'use strict';
  const T=window.Temi;
  const { $, e, btn, pair, option, fill, name, num, pct, time, clamp, fit, modal, close, viewIntro }=T;
  const group=(style,...items)=>e('div',{class:style},...items);
  const subtitle=(title,tag)=>group('row block-title',e('h3',null,title),tag && e('span',{class:'note'},tag));
  const note=text=>e('p',{class:'note'},text);
  const block=(...parts)=>e('section',{class:'block'},...parts);
  const stats=(values)=>e('dl',{class:'key-values'},...values.map(a=>pair(...a)));
  const info=values=>e('dl',{class:'info-grid'},...values.map(a=>pair(...a)));
  const printPct=x=>Number.isFinite(x)?num(x,1)+'%':'—';
  const signed=x=>Number.isFinite(x)?(x>0?'+':'')+num(x,2):'—';
  const picker=(id,title,values,change)=>{
    const select=e('select',{id,onchange:change});
    fill(select,values);
    return e('label',null,title,select);
  };
  const table=(titles,rows,label)=>{
    const headers=e('thead',null,e('tr',null,...titles.map(t=>e('th',{scope:'col'},t))));
    const body=e('tbody',null,...rows.map(r=>e('tr',null,...r.map((c,i)=>e(i?'td':'th',i?null:{scope:'row'},c)))));
    return e('div',{class:'table-scroll',tabindex:0,role:'region','aria-label':label},
      e('table',{class:'table','aria-label':label},headers,body));
  };
  function pairs(...values) { return values.map(v=>v===null?'—':v).join(' / '); }
  function bar(width,color) {
    const fill=e('i');
    fill.style.width=clamp(width*100,0,100)+'%';
    if(color) fill.style.backgroundColor=color;
    return fill;
  }
  const study=window.TEMIROBOT_STUDY;
  const modes={base:'Основные',variant:'Другие условия',fault:'Отказы и отмена'};
  const buckets={
    base:{BASE:'Все базовые старты',RED:'Красный альянс',BLUE:'Синий альянс',QUALIFICATION:'Квалификация',PLAYOFF:'Плей-офф'},
    variant:Object.fromEntries(Object.entries(name.variant).slice(1)),
    fault:Object.fromEntries(Object.entries(name.fault).slice(1))
  };
  const groupKey=()=>$('run-bucket').value;
  function replayKey(profile) {
    const key=groupKey(), demo=['BLUE','PLAYOFF'].includes(key);
    return [study.firstSeed+(demo?3:0),demo?'BLUE':'RED',demo?'PLAYOFF':'QUALIFICATION',profile,
      Object.hasOwn(name.variant,key)?key:'BASE',Object.hasOwn(name.fault,key)?key:'NONE'];
  }
  function play(profile) {
    const key=replayKey(profile);
    const when=({DRIVER:90800,ENTRY:62000,SCALE:500,BLOCKED:900,ENCODER:800,SLIP:8000,ACK:5100,CANCEL:1500})[key[5]]??3600;
    close(); T.match.openScenario(key,when);
  }
  function detail(row) {
    const c=row.count,m=row.mean,d=row.versusPark,n=row.n;
    const label=x=>name.reason[x] || x;
    const events=[...Object.entries(row.end).map(([k,v])=>[label(k),v]),
      ...Object.entries(row.fallback).filter(([k])=>k!=='NONE').map(([k,v])=>['Возврат · '+label(k),v])];
    const which=groupKey();
    const title=buckets[$('run-mode').value][which];
    const go=btn('Открыть старт № '+replayKey(row.profile)[0],()=>play(row.profile),'btn primary','play');
    modal(name.profile[row.profile]+' · '+title,
      e('p',null,num(n)+' матчей. Сравнение с профилем «Парковка» на тех же стартах.'),
      info([['Итог альянса, p5 / p50 / p95',pairs(...row.p.score)],
        ['Средняя разница',signed(d.delta)],['Стандартная ошибка',num(d.se,3)],
        ['Лучше / равно / хуже',pairs(...[d.better,n-d.better-d.worse,d.worse].map(x=>num(x)))],
        ['Разница в AUTO',signed(d.auto)],['Разница в RP',signed(d.rp)]]),
      e('h3',null,'Маршрут Temirobot'),
      info([['Завершён и есть PARK',pct(c.verified,n)],['Без смены плана',pct(c.nominal,n)],
        ['Завершён вне зоны',num(c.unconfirmed)],['Стоп, p95 времени',num(row.p.stopMs[2]/1000,1)+' с'],
        ['Ошибка в конце, средняя',c.measured?num(m.errorMm/10,1)+' см':'Нет позы'],
        ['Пик ошибки, p95',c.measured?num(row.p.maxErrorMm[2]/10,1)+' см':'Нет позы'],
        ...events.map(([k,v])=>[k,num(v)])]),
      e('p',{class:'note'},'Возврат может закончиться успешной парковкой и входит в число завершённых маршрутов.'),
      e('h3',null,'Элементы и обзор'),
      info([['Попыток сбора в среднем',num(m.tries,2)],['Подтверждено',num(m.picks,2)],['На пересчёт',num(m.review,2)],
        ['Передач в CELL или FLOWER',num(m.plays,2)],['Попаданий в CELL',num(m.hits,2)],['В FLOWER',num(m.flowers,2)],
        ['Кадров / пропусков',pairs(num(m.seen,1),num(m.drop,1))],['Стабильных групп',num(m.stable,1)],
        ['Остановки в TeleOp',num(c.forced)]]),
      e('p',{class:'note'},'Внутренние события виртуальной модели. Оценивать реальную частоту и качество распознавания по ним нельзя.'),
      group('actions',go));
  }
  function displayRuns() {
    const k=groupKey(), rows=study.groups[k];
    const series=$('run-metric').value;
    const virtual=rows[0].n;
    const max=Math.max(1,...rows.map(r=>r.p.score[2]),...rows.map(r=>r.mean.score));
    const span=series==='score'?Math.ceil(max/20)*20:series==='auto'?Math.ceil(Math.max(...rows.map(r=>r.mean.auto))/5)*5:
      series==='time'?30:series==='error'?Math.max(1,...rows.map(r=>Math.ceil(r.p.maxErrorMm[2]/100)*10)):100;
    const chart=group('bar-list'), legend=e('div',{class:'key-legend'});
    const metricLabel=$('run-metric').selectedOptions[0].textContent;
    const which=buckets[$('run-mode').value][k];
    for (const row of rows) {
      const n=row.n,c=row.count,m=row.mean;
      const end=series==='time'?row.p.stopMs[2]/1000:series==='score'?m.score:series==='auto'?m.auto:
        series==='error'?(c.measured?row.p.maxErrorMm[2]/10:null):100*c[series]/n;
      const value=series==='time'?num(end,1)+' с':series==='error'?(c.measured?num(end,1)+' см':'—'):
        ['score','auto'].includes(series)?num(end,1):printPct(end);
      const track=group('measure');
      if(end!=null) {
        if(series==='score') {
          track.append(bar(m.auto/span,'#20766a'),bar(m.tele/span,'#edb930'));
          const range=group('interval');
          range.style.left=row.p.score[0]/span*100+'%';
          range.style.width=(row.p.score[2]-row.p.score[0])/span*100+'%';
          track.append(range);
        } else track.append(bar(end/Math.max(span,1),series==='error'?'#ba4453':'#20766a'));
      }
      const link=e('button',{class:'bar-profile',onclick:()=>detail(row),
        'aria-label':name.profile[row.profile]+', '+metricLabel+' '+value+'. Подробнее'},
        e('span',null,name.profile[row.profile]), track, e('b',null,value));
      chart.append(link);
    }
    if(series==='score') {
      for(const [color,label] of [['#20766a','AUTO'],['#edb930','TeleOp'],['#202e32','От p5 до p95']]) {
        const mark=e('b'); mark.style.background=color;
        legend.append(e('span',null,mark,label));
      }
    } else legend.append('Шкала от 0 до '+num(span)+(['time','error'].includes(series)?series==='time'?' с':' см':series==='auto'?' очков':'%'));
    $('run-amount').textContent=num(virtual)+' стартов на профиль';
    $('run-plots').replaceChildren(
      block(subtitle(metricLabel,which),chart,legend,note('Нажмите на строку профиля для разбора причин остановки, замеров и повтора.')),
      block(subtitle('Парное сравнение','с «Парковкой»'),
        info(rows.slice(0,3).map(r=>[name.profile[r.profile],signed(r.versusPark.delta)+' очк.'])),
        e('p',{class:'callout'},'Разница итоговых очков альянса при одинаковых стартах. В расчёте есть партнёр, соперники и упрощённая физика. Силу команды на турнире эти числа не предсказывают.')));
    $('run-summary').replaceChildren(subtitle('Результат маршрута и матча',which),
      table(['Профиль','Завершён','С PARK','Без смены','PARK TeleOp','AUTO','TeleOp','RP','Повтор'],
        rows.map(r=>[btn(name.profile[r.profile],()=>detail(r),'link'),pct(r.count.done,r.n),pct(r.count.verified,r.n),
          pct(r.count.nominal,r.n),pct(r.count.telePark,r.n),num(r.mean.auto,2),num(r.mean.tele,2),num(r.mean.rp,2),
          btn('Открыть',()=>play(r.profile),'btn quiet','play')]),'Результаты профилей'),
      note('Первые четыре доли относятся к нашему роботу. «С PARK» требует и завершения, и парковки в AUTO. «Без смены» также исключает запасной план. Очки указаны в среднем на альянс. RP рассчитаны только для квалификаций.'),
      note('Кнопка повтора открывает один конкретный старт выбранной серии. В версии без Java доступны только встроенные примеры.'));
  }
  function compareModel() {
    const valid=window.TEMIROBOT_VALIDITY, source=$('ref-source').value, phase=$('ref-kind').value;
    const mode=$('ref-mode').value, selected=$('ref-auto').value;
    const groupData=valid.groups[phase], real=groupData.archive[source], sim=groupData[mode][selected];
    const means=[
      ['Очки без штрафов','net'],['AUTO','auto'],['TeleOp','tele'],['LEAVE','walk'],['PARK в AUTO','autoPark'],
      ['PARK в TeleOp','telePark'],['TIP','tip'],['Остаток CELL','cell'],['GARDEN','garden'],['FLOWER','flower']
    ];
    const rates=[['Парковка обоих в AUTO','bothAuto'],['Парковка обоих в TeleOp','bothTele'],
      ['Есть очки FLOWER','anyFlower'],['Подвижность ≥ 16','swarm'],['Четыре TIP или больше','four'],['Семь TIP или больше','seven']];
    const observed=real.count.anyFlower, expected=sim.count.anyFlower;
    const explain=mode==='HIVE_ONLY'?'Оба виртуальных партнёра отказались от заполнения FLOWER.':
      mode==='DRIVE_ONLY'?'Temirobot стоит в AUTO и только паркуется в TeleOp. Второй робот по-прежнему играет.':
      'Оба виртуальных партнёра могут работать с FLOWER и видят точное положение доступных мячей.';
    const result=(values,header)=>table(['Показатель','Протоколы','Модель','Разница'],values,header);
    const points=result(means.map(([label,k])=>[label,num(real.mean[k],2),num(sim.mean[k],2),
      signed(sim.mean[k]-real.mean[k])]),'Средние очки альянсов');
    const fractions=result(rates.map(([label,k])=>[label,pct(real.count[k],real.n,2),pct(sim.count[k],sim.n,2),
      signed(100*(sim.count[k]/sim.n-real.count[k]/real.n))+' п. п.']),'Частоты результатов альянсов');
    $('ref-results').replaceChildren(
      e('p',{class:'callout',role:'status'},'Очки FLOWER есть в '+num(observed)+' из '+num(real.n)+
        ' результатов альянсов в протоколах и в '+num(expected)+' из '+num(sim.n)+' прогонов модели. '+explain),
      group('ref-table',group('stack',e('h4',null,'Средние очки альянса'),points),
        group('stack',e('h4',null,'Доля результатов'),fractions,
        info([['Расстояние между распределениями очков',num(sim.distance[source],2)+' очк.']]),
        note('Площадь между накопленными распределениями очков без штрафов. Ноль означает полное совпадение распределений. Близость средних сама по себе этого не гарантирует.'))),
      note('Пороги сравниваются в обоих форматах игры. В плей-офф они не дают RP. Слева весь выбранный срез протоколов, справа только виртуальный альянс Temirobot. Разница равна модели минус протоколы.'));
  }
  function reference() {
    const field=picker('ref-source','Протоколы',{all:'Основная выборка',KZ:'Казахстан'},compareModel);
    const phase=picker('ref-kind','Вид игры',name.kind,compareModel);
    const plan=picker('ref-auto','Профиль модели',name.profile,compareModel);
    plan.querySelector('select').value='BALANCED';
    const mode=picker('ref-mode','Возможности модели',{BASE:'Базовые',HIVE_ONLY:'Без FLOWER',DRIVE_ONLY:'Только шасси'},compareModel);
    return block(subtitle('Где модель расходится с полем','Данные на 26.12.2026'),
      note('Сравните одни и те же 600 виртуальных стартов каждого вида игры с фактическими протоколами. Команды и соперники в этих двух выборках разные. Это проверка допущений, прогноз по ней строить нельзя.'),
      group('fields',field,phase,plan,mode),e('div',{class:'stack',id:'ref-results'}));
  }
  T.modules.runs={init(){
    function selectGroup() { fill($('run-bucket'),buckets[$('run-mode').value]); displayRuns(); }
    const mode=picker('run-mode','Набор',modes,selectGroup);
    const subset=picker('run-bucket','Серия',buckets.base,displayRuns);
    const metric=picker('run-metric','Показатель',{score:'Очки альянса',auto:'Средние очки AUTO',verified:'Завершение с PARK',
      nominal:'Без смены плана',autoPark:'PARK в AUTO',telePark:'PARK в TeleOp',time:'Время остановки AUTO, p95',
      error:'Пик ошибки позиции, p95'},displayRuns);
    const example=(id,text,t)=>{
      const r=study.examples[id];
      return btn(text,()=>T.match.openScenario(T.match.makeKey(r),t),'btn outline','play');
    };
    $('runs').append(viewIntro('Сравнение профилей','Четыре плана AUTO проверены на одинаковых стартах в симуляторе.',
        num(study.games)+' виртуальных матчей'),
      group('fields',mode,subset,metric,e('strong',{id:'run-amount',class:'note'})),
      e('div',{class:'two-wide',id:'run-plots'}),
      e('section',{class:'block',id:'run-summary'}),
      block(subtitle('Разберите с командой','Повторы из серии'),
        group('actions',example('late','Поздний возврат',154600),example('fallback','Смена CELL',8400),
          example('stale','Зависший кадр',4300)),
        note('Модель упрощает приём и передачу, не разыгрывает судейские решения и завышает доступность FLOWER. Измеренные на поле задержки потребуются отдельно.')),
      reference());
    displayRuns();compareModel();
  }};

  /* Score distributions include credits from the opposing side. RP denominator is alliance results. */
  const category={all:'Основная выборка',KZ:'Казахстан',KZAKQ1:'Актобе · KZAKQ1',KZSEQ1:'KZSEQ1',UZ:'Узбекистан'};
  const components={leave:'LEAVE',autoPark:'PARK · AUTO',autoHive:'TIP · AUTO',teleHive:'TIP · TeleOp',
    cell:'CELL',garden:'GARDEN',flower:'FLOWER',park:'PARK · TeleOp'};
  function histogram(data) {
    const series=data.histogram, high=Math.max(...series);
    const hist=group('histogram');
    const info=e('output',{class:'hist-readout'});
    const tags=series.map((count,i)=>i===12?'300 и выше':i*25+'–'+(i*25+24));
    function show(i) {
      info.textContent=tags[i]+' очков  ·  '+num(series[i])+' из '+num(data.alliances)+'  ·  '+pct(series[i],data.alliances,2);
      for (let j=0;j<series.length;j++) hist.children[j].classList.toggle('selected',j===i);
    }
    for(const [i,n] of series.entries()) {
      const column=e('i');
      column.style.setProperty('--amount',(n?Math.max(.8,100*n/high):0)+'%');
      hist.append(e('button',{'aria-label':tags[i]+' очков, результатов '+num(n),onclick:()=>show(i),
        onpointerenter:()=>show(i),onfocus:()=>show(i)},group('hist-col',column),e('span',null,i===12?'300+':i*25),
        e('small',{class:'hist-band'},tags[i]),e('b',{class:'hist-count'},num(n))));
    }
    show(series.indexOf(high));
    return [hist,info];
  }
  function seasonDetail(s,part) {
    const d=s[part];
    modal('Распределение очков альянсов',
      e('p',null,'Слева указана метрика. p50 — медиана, p90 — граница верхней десятой части.'),
      table(['Показатель','p10','p50','p90','Среднее'],[['total','Итог'],['net','Свои очки'],['auto','AUTO'],
        ['tele','TeleOp'],['tips','Число TIP']].map(([k,label])=>[label,...['p10','p50','p90','mean'].map(x=>num(d[k][x],2))]),
        'Процентили протоколов'),
      s[part+'CI'] && e('p',{class:'callout'},'95 % оценок средних собственных очков при повторном отборе событий попали между '+
        s[part+'CI'].map(v=>num(v,2)).join(' и ')+'.'),
      e('h3',null,'Сопоставимые исходы'),
      e('p',null,num(d.clean)+' матчей без флагов отсутствия и дисквалификации. Здесь исход определяется разницей итоговых очков.'),
      info([['Лидер AUTO выиграл',printPct(d.autoLead)+' из '+num(d.leads)],
        ['Разница не более 5',num(d.within5)],['Равный итог',num(d.tied)],
        ['Исход меняется без штрафов',num(d.resultWithNoFouls)],
        ['Без финальной парковки',num(d.resultWithNoFinalPark)]]),
      e('p',{class:'note'},'Смена знака включает ничью. При вычитании очков остальные события считаются неизменными. Протокол не объясняет причины результата.'));
  }
  function seasonView() {
    const key=$('season-list').value, part=$('season-stage').value;
    const s=window.TEMIROBOT_SEASON[key],d=s[part],qual=part==='qual',rp=d.rp;
    const chart=histogram(d),rows=group('breakdown');
    for(const [k,label] of Object.entries(components)) {
      const a=d.components[k],auto=['leave','autoPark','autoHive'].includes(k);
      rows.append(group('component',e('span',null,label),group('measure',bar(a/d.net.mean,auto?'#20766a':'#eeba31')),e('b',null,num(a,2))));
    }
    const change='Доли собственных очков • AUTO '+printPct(d.autoShare)+' · TeleOp '+printPct(d.teleShare);
    const park=table(['Роботов в PARK','Результатов','Свои очки',...(qual?['SWARM']:[])],
      d.parked.map(r=>[r.parked,num(r.n),num(r.net,2),...(qual?[printPct(r.swarm)]:[])]),'Парковка в конце TeleOp');
    const bonus=qual?block(subtitle('Ranking Points',num(rp.mean,2)+' в среднем'),
      info([['SWARM',printPct(rp.swarm)],['От 4 TIP',printPct(rp.first)],['От 7 TIP',printPct(rp.second)]]),
      e('p',{class:'callout'},'Без очков последней парковки '+num(rp.parkEssential)+' из '+num(d.alliances)+
        ' результатов потеряли бы SWARM. При одном дополнительном PARK ещё '+num(rp.parkExtra)+' достигли бы порога.'),
      btn('Распределение RP',()=>modal('Ranking Points',
        table(['RP','Результаты альянсов','Доля'],rp.counts.map((n,i)=>[i,num(n),pct(n,d.alliances)]),'Число RP'),
        note('До применения индивидуальных исключений. Оба бонуса за TIP могут начисляться вместе.')),'link','compare')):
      block(subtitle('Стабильность в плей-офф'),
        table(['По квалификации','Пар','Медиана','Размах'],
          [s.pairStability.top,s.pairStability.other].map((v,i)=>[i?'Остальные':'Верхние 25%',num(v.three),num(v.sampleMedian,2),num(v.sampleRange,1)]),
          'Медианы внутри пар'),
        note('Допущены пары с тремя полными играми или больше. Показаны медианы их типичного результата без штрафов и размаха. Высокое место в квалификации не гарантирует малого разброса.'),
        e('p',{class:'callout'},'В плей-офф нет RP. При равенстве итогов учитывайте возможность повторной игры.'));
    $('season-size').textContent='Событий '+num(d.events)+' · матчей '+num(d.matches);
    $('season-out').replaceChildren(
      stats([['Медиана итога',num(d.total.p50,1)],['90-й процентиль',num(d.total.p90,1)],
        ['В среднем за AUTO',num(d.auto.mean,2)],['За TeleOp',num(d.tele.mean,2)],['Оба в PARK TeleOp',printPct(d.parkBoth)]]),
      group('two-wide',block(subtitle('Итоговые очки',num(d.alliances)+' результатов альянсов'),
        ...chart,group('row flow',note('Выберите интервал в 25 очков для подробностей.'),
          btn('Все процентили',()=>seasonDetail(s,part),'link','compare'))),
        block(subtitle('Вклад действий','В среднем'),rows,note(change))),
      group('two-wide',block(subtitle('Парковка в TeleOp',category[key]),park,
        note('«Свои очки» — среднее без начислений за нарушения соперника. Более сильные пары могут чаще успевать в зону и зарабатывать больше на остальных действиях.')),bonus),
      block(subtitle('Нарушения и близкие исходы'),
        stats([['Было нарушение',printPct(d.hadFoul)],['MINOR',num(d.minor)],['MAJOR',num(d.major)],['Разница до 5 включительно',num(d.within5)]]),
        note('Первый показатель дан по результатам альянсов, MINOR и MAJOR — число нарушений. Последняя колонка учитывает '+num(d.clean)+
          ' игр без отсутствия и DQ. Причины нарушений в этих данных не указаны.')),
      note('Источник — FIRST FTC Events через FTCScout. Данные для некоммерческого использования. В основной выборке нет событий NonAdvancement. Источники, условия и методика приведены в docs/SEASON.md.'));
  }
  T.modules.season={init(){
    const when=window.TEMIROBOT_SEASON.through.split('-').reverse().join('.');
    $('season').append(viewIntro('Результаты сезона','Протоколы BIOBUZZ. В каждом матче два результата альянсов.','Срез на '+when),
      group('fields',picker('season-list','Выборка',category,seasonView),
        picker('season-stage','Этап',{qual:'Квалификация',playoff:'Плей-офф'},seasonView),
        e('a',{href:'#score',id:'to-score',class:'btn outline'},T.icon('score'),'Пересчитать очки'),
        e('a',{href:'#scout',id:'to-scout',class:'btn outline'},T.icon('duo'),'Команды и матчи'),
        e('strong',{id:'season-size',class:'note'})),e('div',{id:'season-out',class:'stack'}));
    seasonView();
  }};

  const nav=window.TEMIROBOT_NAV;
  let navIdx=207, timer=0, mark=0, active=false;
  const visible=new Set([0,2,4]);
  const error=(row,i)=>Math.hypot(row[4+2*i]-row[1],row[5+2*i]-row[2]);
  function renderPath() {
    if(!active || $('navigation').hidden) return;
    const {ctx:g,w,h}=fit($('nav-plot'));
    if(w<10 || h<10) return;
    const row=nav.track[navIdx];
    const unit=Math.min((w-73)/185,(h-56)/185), left=(w-unit*185)/2+9, bottom=(h+unit*185)/2;
    const x=v=>left+(v-72)*unit,y=v=>bottom-(v-62)*unit;
    g.fillStyle='#152b30';g.fillRect(0,0,w,h);
    g.lineWidth=1;g.textAlign='center';g.font='12px ui-monospace, monospace';g.fillStyle='#bfd2d2';
    for(let j=80;j<=250;j+=20) {
      g.strokeStyle='#2d4449'; g.beginPath();
      g.moveTo(x(j),y(62));g.lineTo(x(j),y(247));g.moveTo(x(72),y(j));g.lineTo(x(257),y(j));g.stroke();
      if(w>380 || !(j%40)) { g.fillText(j,x(j),bottom+18);g.fillText(j,left-21,y(j)+4); }
    }
    g.fillText('X',x(257)+10,bottom+18);g.fillText('Y',left-21,y(247)-9);
    function path(offset,through,color,weight,dashed=false,endpoint=true) {
      g.beginPath();g.lineJoin='round'; g.lineCap='round'; g.strokeStyle=color;g.lineWidth=weight;
      g.setLineDash(dashed?[4,5]:[]);
      for(let j=0;j<=through;j++) {
        const a=nav.track[j];g.lineTo(x(a[offset]),y(a[offset+1]));
      }
      g.stroke();g.setLineDash([]);
      if(endpoint) {
        g.beginPath();g.fillStyle=color;g.arc(x(row[offset]),y(row[offset+1]),3.9,0,Math.PI*2);g.fill();
        g.strokeStyle='#152b30';g.lineWidth=1;g.stroke();
      }
    }
    path(1,nav.track.length-1,'#637b7e',1.8,true,false);
    path(1,navIdx,'#fff',3,false,false);
    nav.results.forEach((m,i)=>{
      const diff=error(row,i);
      $('nav-diff-'+i).textContent=num(diff,2)+' см';
      if(!visible.has(i)) return;
      path(4+i*2,navIdx,m.color,2,i===3);
      if(diff*unit>10) {
        g.strokeStyle=m.color; g.setLineDash([3,4]);g.lineWidth=1.2;g.beginPath();
        g.moveTo(x(row[1]),y(row[2]));g.lineTo(x(row[4+i*2]),y(row[5+i*2]));g.stroke();g.setLineDash([]);
      }
    });
    g.save();g.translate(x(row[1]),y(row[2]));g.rotate(-row[3]);g.beginPath();g.moveTo(11,0);
    g.lineTo(-7,-6);g.lineTo(-4,0);g.lineTo(-7,6);g.closePath();g.fillStyle='white';g.strokeStyle='#18272a';g.lineWidth=1.7;g.stroke();g.fill();g.restore();
    $('nav-time').textContent=time(row[0]);
    $('nav-slider').value=navIdx;
    $('nav-slider').setAttribute('aria-valuetext',time(row[0]));
    $('nav-pose').textContent='X '+num(row[1],1)+' · Y '+num(row[2],1)+' см · '+num(row[3]*180/Math.PI,1)+'°';
  }
  function pauseNav() {
    clearInterval(timer);timer=0;
    $('nav-play').replaceChildren(T.icon('play'),'Пуск');
  }
  function toggleNav() {
    if(timer) { pauseNav();return; }
    if(navIdx===nav.track.length-1) navIdx=0;
    mark=performance.now()-nav.track[navIdx][0];
    $('nav-play').replaceChildren(T.icon('pause'),'Пауза');
    timer=setInterval(()=>{
      navIdx=clamp(Math.floor((performance.now()-mark)/100),0,nav.track.length-1);
      renderPath();
      if(navIdx===nav.track.length-1) pauseNav();
    },100);
    renderPath();
  }
  function floorExperiment() {
    const trial=window.TEMIROBOT_FLOOR;
    const variants={
      d0:'0 мс · без задержки',d40:'40 мс',d90:'90 мс',d130:'130 мс',d140:'140 мс',
      d179:'179 мс',d180:'180 мс',d220:'220 мс',early20:'90 мс · оценка 70 мс',
      late20:'90 мс · оценка 110 мс',slip:'90 мс · буксование',pitchPlus:'90 мс · наклон +2°',
      pitchMinus:'90 мс · наклон −2°',uncalibrated:'90 мс · нет крепления в профиле'
    };
    const box=e('div',{id:'floor-result',class:'two-wide','aria-live':'polite'});
    const field=picker('floor-test','Возраст кадра при получении',variants,show);
    const select=field.querySelector('select');
    select.value='d90';
    function show() {
      const d=trial.runs[select.value],old=d.uncompensatedCm,now=d.compensatedCm;
      const text=!d.measured ?
        d.mounted===false ? 'Положение камеры на роботе неизвестно. На вашем шасси по умолчанию действует это ограничение.' :
        d.stale ? 'Кадр достиг предельного возраста. Устаревшие координаты отклонены.' :
        'Между кадрами проходит 40 мс. К приходу следующего кадра предыдущему уже 180 мс или больше. Для устойчивого потока нужны два свежих кадра подряд.' :
        d.pitch ? 'Ошибка наклона смещает точку пересечения луча с полом. Уточните крепление перед проверкой дальности.' :
        d.bias ? 'При неверном возрасте программа использует положение шасси в другой момент. Повтор пакета может прервать поток.' :
        d.slip ? 'В модели путь слева завышен на 4 %, справа занижен на 2 %. Доступен точный курс.' :
        d.age ? 'В каждом сравнении использованы одни и те же изображения. Схема применима к неподвижному мячу на известной плоскости.' :
        'При мгновенной доставке пересчёт не меняет координаты. Ошибка остаётся из-за изображения и округления центра.';
      const plot=group('bar-list');
      if(now) {
        const top=Math.max(1,old.rms,now.rms,now.p95);
        const line=(label,value,color)=>group('component',e('span',null,label),
          group('measure',bar(value/top,color)),e('b',null,num(value,2)));
        plot.append(note('Ошибка положения мяча, см. Сравниваем с точной позицией при получении кадра.'),
          line('До · RMSE',old.rms,'#647989'),line('После · RMSE',now.rms,'#17796a'),
          line('После · p95',now.p95,'#a2641c'),
          note('Направление, p95 после пересчёта '+num(d.bearingDeg.p95,2)+'°. '+num(d.improved)+' из '+num(d.matched)+' оценок стали точнее.'));
      } else plot.append(e('strong',null,'Нет координат для сравнения'));
      plot.append(e('p',{class:'callout'},text));
      box.replaceChildren(plot,info([
        ['Измерений',num(d.measured)],['Прогрев потока',num(d.warming)],
        ['Повтор / зависание',num(d.duplicate)+' / '+num(d.frozen)],
        ['Нет связи / устарели',num(d.offline)+' / '+num(d.stale)],
        ['Попытки сбора',num(d.attempted)],['Импульс входа',num(d.collected)],
        ['Без подтверждения',num(d.unknown)]]));
    }
    show();
    const panel=block(subtitle('Где мяч к моменту получения кадра','Синтетика · FTC SDK 12'),
      group('fields',field,e('strong',null,num(trial.tracks)+' проездов · '+num(trial.images)+' кадров')),
      box,note('Статистика опыта с виртуальной камерой. Шасси может ехать и поворачивать. Для учёта захвата нужен отдельный сигнал датчика. Исчезновение мяча не меняет счётчик.'),
      e('a',{class:'link',href:'#mount'},'Проверить крепление по замерам'));
    panel.id='floor-lab';
    return panel;
  }
  T.modules.navigation={init(){
    const legend=group('nav-options');
    nav.results.forEach((m,i)=>{
      const check=e('input',{type:'checkbox',checked:visible.has(i),onchange:ev=>{
        if(ev.target.checked) visible.add(i); else visible.delete(i);
        renderPath();
      }});
      const swatch=e('i');swatch.style.backgroundColor=m.color;
      legend.append(e('label',null,check,swatch,e('span',null,m.label),e('b',{id:'nav-diff-'+i})));
    });
    const slider=e('input',{id:'nav-slider',type:'range',min:0,max:nav.track.length-1,step:1,'aria-label':'Время на трассе',
      oninput:ev=>{ pauseNav();navIdx=Number(ev.target.value);renderPath(); }});
    const play=btn('Пуск',toggleNav,'btn primary','play');play.id='nav-play';
    $('navigation').append(viewIntro('Ошибка навигации',
      'Один и тот же путь для пяти способов оценки положения. Включайте линии и сравнивайте с белой траекторией.',
      'Стендовая модель'),
      group('actions',e('a',{href:'#wheels',id:'to-wheels',class:'btn outline'},T.icon('route'),'Проверить энкодеры'),
        btn('Задержка камеры',()=>{pauseNav();$('floor-test').focus({preventScroll:true});
          $('floor-lab').scrollIntoView({block:'center'});},'btn outline','focus')),
      group('nav-grid',
        group('nav-route',group('nav-strip',e('span',null,'Точная поза'),e('strong',{id:'nav-pose'})),
          e('canvas',{id:'nav-plot',width:640,height:480,role:'img','aria-label':'Трасса и ошибки разных методов в сантиметрах'}),
          group('nav-scrub',play,slider,e('output',{id:'nav-time',for:'nav-slider'}))),
        group('stack',block(subtitle('Ошибка на этом шаге'),legend,
          note('Цветная точка показывает оценку центра. Белая стрелка отмечает фактическую позу в симуляции. Сетка через 20 см.')),
          block(subtitle('Что измеряет стенд'),
            e('p',null,'Первый из 144 маршрутов. У колёс есть разброс и проскальзывание, у IMU — дрейф, у камеры — задержка 120–200 мс.'),
            e('p',{class:'callout'},'Для двух последних методов задан независимый неподвижный ориентир. Подвижные метки HIVE для этого не подходят. Трасса не учитывает полевые препятствия.')))),
      block(subtitle('Итог по 144 маршрутам','215 856 шагов на метод'),
        table(['Метод','RMSE, см','p95, см','CPU на шаг, нс'],nav.results.map(m=>[m.label,num(m.rms,2),num(m.p95,2),num(m.cpu,1)]),
          'Сравнение пяти оценивателей'),
        note('Только расчёт позы на Mac, без USB и обработки изображений. RMSE — среднеквадратическая ошибка, в 95 % измерений ошибка не превышает p95. Данные заложены в эксперимент и не подтверждают датчики на роботе.')));
    $('navigation').append(floorExperiment());
    new ResizeObserver(renderPath).observe($('nav-plot'));
    addEventListener('temi:pause',pauseNav);
    document.addEventListener('visibilitychange',()=>{if(document.hidden) pauseNav();});
  },show(){active=true;renderPath();},hide(){active=false;pauseNav();}};

  T.layout={group,subtitle,note,block,stats,info,picker,table};
})();
