/* Inspect a local lens report. No import into the robot or into the Limelight. */
(() => {
  'use strict';
  const T=window.Temi,{e,btn,paper,icon,message,viewIntro,num,pct,option,lens:L}=T;
  const id=k=>T.$('ls-'+k);
  const box=(c,...nodes)=>e('div',{class:c},...nodes);
  const note=text=>e('p',{class:'note'},text);
  const block=(heading,...nodes)=>e('section',{class:'block'},e('h3',null,heading),...nodes);
  const control=(k,v,fn,style='btn outline',glyph)=>{
    const b=btn(v,fn,style,glyph);b.id='ls-'+k;return b;
  };
  const fmt=(v,suffix,places=3)=>v==null?'—':num(v,places)+suffix;
  const px=v=>fmt(v,' px');
  const angle=v=>fmt(v,'°');
  const mark=(name,value)=>box('ls-mark',e('span',null,name),e('strong',null,value));
  const status={EXAMPLE_ONLY:'Учебная модель',REPEAT:'Повторить измерения',REVIEW_WITH_MENTOR:'Обсудить с наставником'};
  let generation=0;
  function coverage(data) {
    const cells=box('ls-cells');
    const mode=e('select',{id:'ls-set','aria-label':'Какие снимки показать'},option('test','Контроль'),option('tune','Подбор'));
    const total=e('p',{id:'ls-coverage',class:'note'});
    const show=()=>{
      const group=data[mode.value+'Coverage'],min=mode.value==='test'?3:8;
      const maximum=Math.max(1,...group.cells);
      cells.replaceChildren(...group.cells.map((v,i)=>{
        const alert=v<min,cell=box('ls-cell'+(alert?' missing':''),e('b',null,v),
          e('span',null,alert?'мало':''));
        cell.title='Ряд '+(Math.floor(i/4)+1)+', столбец '+(i%4+1);
        if(!alert) cell.style.backgroundColor='rgba(7,103,84,'+(.045+.32*Math.sqrt(v/maximum))+')';
        return cell;
      }));
      total.textContent='Оболочка всех точек занимает '+pct(group.fraction)+' площади кадра. Отмечены области, где меньше '+min+' углов.';
    };
    mode.onchange=show;show();
    return block('Распределение углов',box('row flow',mode,
      e('span',{class:'note'},'4 × 3 области кадра')),cells,total,
      note('В каждой ячейке показано суммарное число найденных углов ChArUco на всей серии. Доска должна попадать и к краям кадра.'));
  }
  function errorRows(d) {
    const graph=box('ls-bars'),info=e('p',{class:'note',id:'ls-error-note'});
    const field=e('select',{id:'ls-metric','aria-label':'Вид остаточной ошибки'},option('pixels','Проекция, px'),option('rayDeg','Луч, °'));
    const comparison=!!d.candidateTest;
    const key=box('ls-key',e('span',null,'Справочная модель'),comparison&&e('span',null,'Новая оценка'));
    function show() {
      const k=field.value;
      const ref=d.referenceTest.views,other=d.candidateTest?.views;
      const draws=ref.map((row,i)=>[row[k].p95,other?.[i]?.[k]?.p95]);
      const max=Math.max(...draws.flat().filter(Number.isFinite),.00001);
      graph.replaceChildren(...draws.map(([a,b],i)=>{
        const bars=box('ls-pair');
        for(const value of [a,b]) {
          if(value==null) continue;
          const bar=e('i',{'aria-hidden':'true'});
          bar.style.width=value*100/max+'%';bars.append(bar);
        }
        return box('ls-bar',e('span',null,ref[i].view),bars,
          e('b',null,num(a,3)),comparison&&e('b',null,num(b,3)));
      }));
      info.textContent=k==='pixels'?'В каждом кадре половина углов задаёт позу. На остальных измеряется расхождение в пикселях. Затем половины меняются ролями.':
        'Остаток между измеренным лучом и направлением на точку при оценённой позе доски. Абсолютную ошибку наведения по этой величине установить нельзя.';
    }
    field.onchange=show;show();
    return block('Контрольные кадры · p95',box('row flow',field,key),graph,info);
  }
  function shifts(d) {
    const [w,h]=d.size;
    const out=e('output',{id:'ls-sample',for:'ls-x ls-y'});
    const boxPlot=box('ls-grid'),cross=e('span',{class:'ls-cross','aria-hidden':'true'});
    const pointer=e('button',{type:'button',class:'ls-map',id:'ls-map',
      'aria-label':'Выбрать ближайшую точку по изображению. Для точного выбора используйте ползунки.'},boxPlot,cross);
    const noteX=e('span'),noteY=e('span');
    const select=(label,k,max,value,display)=>{
      const range=e('input',{id:'ls-'+k,type:'range',min:0,max,value,step:1,'aria-label':label});
      range.oninput=show;
      return {field:range,row:e('label',{class:'ls-ctrl'},label,range,display)};
    };
    const x=select('Столбец','x',8,4,noteX),y=select('Строка','y',6,3,noteY);
    const maximum=Math.max(d.shift.normDeg.worst,.00001);
    for(const [left,up] of d.shift.samples) {
      const cell=e('span',{class:'ls-cell-shift','aria-hidden':'true'});
      const line=e('i');
      line.style.transform='rotate('+Math.atan2(-up,-left)+'rad) scale('+(.22+.72*Math.hypot(left,up)/maximum)+')';
      if(Math.hypot(left,up)>.0001) cell.append(line);
      boxPlot.append(cell);
    }
    function show() {
      const u=+x.field.value,v=+y.field.value;
      const [left,up]=d.shift.samples[u+9*v];
      const at=num((w-1)*u/8,1)+' × '+num((h-1)*v/6,1);
      noteX.textContent=u+1;noteY.textContent=v+1;
      cross.style.left=(u+.5)*100/9+'%';
      cross.style.top=(v+.5)*100/7+'%';
      out.textContent=at+' px · влево '+angle(left)+' · вверх '+angle(up);
    }
    pointer.onclick=ev=>{
      if(ev.detail===0) { x.field.value=4;y.field.value=3; }
      else {
        const rect=pointer.getBoundingClientRect();
        x.field.value=Math.floor(9*(ev.clientX-rect.left)/rect.width);
        y.field.value=Math.floor(7*(ev.clientY-rect.top)/rect.height);
      }
      show();
    };
    show();
    return block('Разница углов',note('Новая оценка минус справочная модель на 63 лучах. Стрелки увеличены для сравнения. Выберите точку.'),
      pointer,box('ls-controls',x.row,y.row),out,
      note('p95 разницы '+angle(d.shift.normDeg.p95)+'. Это изменение вычисленного угла при замене модели. Оно само по себе не говорит о повышении точности.'));
  }
  function params(d) {
    const labels=['fx','fy','cx','cy','k1','k2','p1','p2','k3'];
    return e('details',{class:'block ls-params'},e('summary',null,'Параметры и устойчивость'),
      note('fx, fy, cx и cy указаны в px при данном разрешении. Пять последних параметров описывают искажения.'),
      box('ls-values',e('b',null,'Поле'),e('b',null,'Справка'),e('b',null,'Расчёт'),
        ...labels.flatMap((k,i)=>[e('b',null,k),...[d.reference,d.candidate].map(v=>e('span',null,num(v[i+2],i<4?3:6)))])),
      note('Границы модели и обратный расчёт — '+(d.inverse.valid?'пройдены':'нужна проверка')+
        '. Проверено точек '+d.inverse.points+', недоступно '+d.inverse.failed+'.'),
      d.foldP95Deg && note('Изменения p95 при четырёх пересчётах без части кадров подбора — '+d.foldP95Deg.map(angle).join(' / ')+'.'),
      note('Ориентация крепления учитывается в отдельной проверке. Передавать числа в робот автоматически нельзя.'));
  }

  function render(data) {
    id('source').textContent=status[data.verdict];
    const warning=data.source==='DEMO'?
      'Виртуальный объектив специально отличается от справочного. Ошибки примера не измерялись на вашей камере.':
      'Проверьте исходную серию, руководство Limelight и решение с наставником. Из этого отчёта параметры в камеру или робота не передаются.';
    const quality=box('ls-quality',mark('Размер',data.size.join(' × ')),mark('Подбор / контроль',data.tuneViews+' / '+data.testViews),
      mark('Справка · p95',px(data.referenceTest.pixels.p95)),mark('Оценка · p95',px(data.candidateTest?.pixels.p95)));
    const tips=data.reasons.map(k=>e('li',null,L.notes[k]));
    if(data.rejected.length) tips.push(e('li',null,'Пропущены снимки '+data.rejected.join(', ')+'.'));
    const board=box('ls-board',box('stack',coverage(data),data.shift && shifts(data)),
      box('stack',errorRows(data),params(data)));
    id('body').replaceChildren(note(warning),quality,...(tips.length?[e('ul',{class:'ls-warning'},...tips)]:[]),board);
  }
  function load(raw) {
    message(id('error'));
    try { render(L.validate(raw)); }
    catch(err) {
      id('body').replaceChildren();
      id('source').textContent='Файл не принят';
      message(id('error'),err.message);
    }
  }
  async function read(file) {
    if(!file) return;
    const sequence=++generation;
    id('body').replaceChildren();
    id('source').textContent='Чтение файла';
    if(file.size>L.MAX || !file.size) return load('');
    try {
      const raw=await file.text();
      if(sequence===generation) load(raw);
    } catch {
      if(sequence===generation) load('');
    }
  }
  function demo() { generation++;load(window.TEMIROBOT_DEMO.lens); }
  T.modules.intrinsics={init(){
    const input=e('input',{type:'file',id:'ls-input',accept:'.json',hidden:true});
    input.onchange=()=>{const file=input.files[0];input.value='';read(file);};
    T.$('intrinsics').append(viewIntro('Объектив Limelight',
      'Сравните оценку на отдельных контрольных снимках с моделью из кода. Настройки не изменятся.','ChArUco · 11 × 7'),
      box('actions',input,control('open','Открыть JSON',()=>input.click(),'btn primary','folder'),
        control('demo','Пример',demo),paper(true,'ls-paper'),e('a',{href:'#optics',class:'link'},'К журналу камеры',icon('east')),
        e('strong',{id:'ls-source',role:'status'})),
      e('details',{class:'ls-help'},e('summary',null,'Как получить отчёт со своей камеры'),
        e('ol',null,e('li',null,'Распечатайте мишень A4 при 100%. Измерьте ширину и высоту сетки и сторону отдельного маркера в миллиметрах.'),
          e('li',null,'С наставником снимите разные положения и наклоны. Сохраните минимум 16 кадров для подбора в tune и ещё 6 для проверки в test. Нужен один размер 4:3, без обрезки и разметки поверх изображения.'),
          e('li',null,'Запустите tools/vision/lens_lab.py по инструкции docs/LENS.md. Загрузите сюда полученный JSON. Данные останутся на ноутбуке.'))),
      e('p',{id:'ls-error',class:'error',role:'alert',hidden:true}),
      e('div',{id:'ls-body',class:'stack'}));
    demo();
  }};
})();
