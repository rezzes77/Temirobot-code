/* Ground truth is drawn on the unmodified frame. Predictions can only be viewed in a locked review. */
(() => {
  'use strict';
  const T=window.Temi,{ $, $$, e, btn, icon, option, fill, num, pct, clamp, fit, modal, close, notify, save, viewIntro, message }=T;
  const { group, subtitle, note, block, info }=T.layout;
  const M=T.marks;
  const current=()=>items[index];
  let items=[], index=0, version=0, busy=false, active=false, bitmap=null, drag=null, dirty=false, reviews=null, currentKind='POLLEN';
  let comparison=null;
  const short={POLLEN:'P',RED_NECTAR:'R',BLUE_NECTAR:'B',BLACK:'K'};
  const warn=text=>message($('mark-error'),text);
  function unsaved(ev) {
    if(!dirty) return;
    ev.preventDefault();ev.returnValue='';
  }
  function changeFlag(next) {
    if(dirty===next) return;
    dirty=next;
    if(dirty) addEventListener('beforeunload',unsaved);
    else removeEventListener('beforeunload',unsaved);
  }
  function confirm(title,body,text,next) {
    modal(title,e('p',null,body),group('actions',btn('Отмена',close),btn(text,()=>{close();next();},'btn primary')));
  }
  function circle(ctx,x,y,r,color,label,dashed=false,miss=false) {
    ctx.save();
    if(dashed) ctx.setLineDash([5,4]);
    ctx.lineWidth=4;ctx.strokeStyle='#0009';
    ctx.beginPath();ctx.arc(x,y,Math.max(1,r),0,Math.PI*2);ctx.stroke();
    ctx.lineWidth=2;ctx.strokeStyle=color;ctx.stroke();ctx.setLineDash([]);
    if(!dashed) {
      ctx.beginPath();ctx.moveTo(x-4,y);ctx.lineTo(x+4,y);ctx.moveTo(x,y-4);ctx.lineTo(x,y+4);
      ctx.strokeStyle='#000';ctx.lineWidth=2.5;ctx.stroke();ctx.strokeStyle=color;ctx.lineWidth=1.5;ctx.stroke();
    }
    ctx.font='bold 13px ui-monospace, monospace';
    const width=ctx.measureText(label).width+9;
    const xx=clamp(x-width/2,0,ctx.canvas.clientWidth-width),yy=clamp(dashed?y+r+2:y-r-20,0,ctx.canvas.clientHeight-19);
    ctx.fillStyle=miss?'#ffbebf':color;ctx.fillRect(xx,yy,width,18);
    ctx.fillStyle='#122327';ctx.fillText(label,xx+4,yy+13);ctx.restore();
  }
  function draw() {
    const item=current();
    if(!active || !item || !bitmap || $('labels').hidden) return;
    const {ctx:g,w,h}=fit($('mark-canvas'));
    if(w<1||h<1) return;
    g.fillStyle='#26383c';g.fillRect(0,0,w,h);
    g.imageSmoothingEnabled=w<item.w*2;
    g.drawImage(bitmap,0,0,w,h);
    const row=reviews?.get(item.name);
    function point([k,x,y,r],label,opts={}) {
      circle(g,(x+.5)*w/item.w,(y+.5)*h/item.h,r*w/item.w,opts.color||M.palette[k],label,opts.pred,opts.miss);
    }
    if(!$('mark-raw').checked) {
      item.points.forEach((p,i)=>{
        const missed=row?.missed.includes(i);
        point(p,(missed?'× ':'')+short[p[0]]+(i+1),{miss:missed});
      });
      if(row) for(const a of row.predictions) point([a.label,a.cx,a.cy,a.r],
        (a.matched?'✓ ':'+ ')+short[a.label]+(a.confidence==null?'':' '+pct(a.confidence,1,0)),{pred:true,color:a.matched?'#68ebba':'#ffb183'});
      if(drag) point(drag.point,short[drag.point[0]]+' · '+num(drag.point[3],1));
    }
    $('mark-canvas').setAttribute('aria-label',item.name+' · '+item.w+' × '+item.h+' · меток '+item.points.length);
  }
  function position(event) {
    const a=current(),rect=$('mark-canvas').getBoundingClientRect();
    const axis=(px,from,size,res)=>Math.round(clamp((px-from)*res/size-.5,0,res-1)*10)/10;
    return [axis(event.clientX,rect.left,rect.width,a.w),axis(event.clientY,rect.top,rect.height,a.h)];
  }
  function begin(ev) {
    if(busy || !bitmap || reviews || drag || ev.button!==0 || !ev.isPrimary || $('mark-raw').checked) return;
    ev.preventDefault();ev.currentTarget.setPointerCapture(ev.pointerId);
    drag={id:ev.pointerId,point:[currentKind,...position(ev),0]};
    warn('');draw();
  }
  function move(ev) {
    if(!bitmap || !current()) return;
    const [x,y]=position(ev);
    let s='X '+num(x,1)+' · Y '+num(y,1);
    if(drag && ev.pointerId===drag.id) {
      const p=drag.point;
      p[3]=Math.round(Math.hypot(x-p[1],y-p[2])*10)/10;s+=' · r '+num(p[3],1);draw();
    }
    $('mark-pointer').textContent=s;
  }
  function end(ev) {
    if(!drag||ev.pointerId!==drag.id) return;
    move(ev); const p=drag.point; drag=null;
    if(p[3]<.5) {
      $('mark-x').value=p[1];$('mark-y').value=p[2];
      notify('Центр выбран. Укажите радиус в пикселях или проведите от центра до края.');draw();
      return;
    }
    addPoint(p);draw();
  }
  function cancel() { drag=null;draw(); }
  function capture(item) {
    item.history.push({points:item.points.slice(),none:item.none});
    if(item.history.length>60) item.history.shift();
  }
  function afterChange() {
    changeFlag(true);warn('');refresh();draw();
  }
  function addPoint(p) {
    if(!bitmap || reviews || busy) return;
    const item=current();
    try {
      M.validatePoint(item,p);
      M.sameSeries([...items,{...item,points:[p]}]);
      capture(item);M.add(item,p);
      $('mark-raw').checked=false;
      for(const id of ['mark-x','mark-y','mark-radius']) $(id).value='';
      afterChange();
    } catch(err) {warn(err.message);}
  }
  function remove(i) {
    if(!bitmap || reviews || busy) return;
    const item=current();capture(item);item.points.splice(i,1);afterChange();
  }
  function undo() {
    if(!bitmap || reviews || busy) return;
    const item=current(),prev=item.history.pop();
    if(!prev) return;
    Object.assign(item,prev);afterChange();
  }
  function empty() {
    if(!bitmap || reviews || busy) return;
    const item=current(),set=()=>{capture(item);item.points=[];item.none=!item.none;afterChange();};
    if(item.points.length) confirm('Отметить пустой кадр?','Метки текущего кадра будут сняты. Кнопка «Отменить» их вернёт.','Нет мячей',set);
    else set();
  }
  function selectKind(key) {
    if(reviews || busy) return;
    currentKind=key;
    for(const b of $$('#mark-kinds button')) b.setAttribute('aria-pressed',String(key===b.dataset.kind));
  }
  function reviewNote(item) {
    const d=reviews.get(item.name);
    const predictions=d.predictions.map(a=>[M.kinds[a.label],(a.matched?'Верно':'Лишнее')+
      (a.confidence==null?'':' · '+pct(a.confidence))]);
    const notes=[];
    if(d.flags&3) notes.push('Пакет отклонён.');
    if(d.flags&4) notes.push('Синий фон может мешать.');
    if(reviews.model==='BB9.5'||reviews.model==='BB9.6D-LAB')notes.push('Скрипт не передаёт уверенность.');
    else if(d.count>4) notes.push('В координатах доступны только первые четыре из '+d.count+'.');
    if(reviews.ordered) {
      notes.push({FIRST:'Первый кадр серии.',NEXT:'Учтён предыдущий кадр.',GAP:'Разрыв нумерации. История сброшена.'}[d.phase]);
      if(d.gained.length)notes.push('Только в серии найдены метки '+d.gained.map(i=>i+1).join(', ')+'.');
      if(d.lost.length)notes.push('При отдельной проверке видны ещё метки '+d.lost.map(i=>i+1).join(', ')+'.');
    }
    if(comparison) {
      const d=comparison.diffs.get(item.name);
      if(!d)notes.push('Совпали найденные метки и число лишних целей.');
      else {
        if(d.gained.length)notes.push('Только в D видны метки '+d.gained.map(i=>i+1).join(', ')+'.');
        if(d.lost.length)notes.push('Только в BB9.5 видны метки '+d.lost.map(i=>i+1).join(', ')+'.');
        if(d.from!==d.to)notes.push('Лишние цели в BB9.5 и D соответственно '+d.from+' и '+d.to+'.');
      }
    }
    return group('stack',subtitle('Проверка модели',reviews.model),
      info([['Правильно',String(d.correct)],['Пропуски',String(d.missed.length)],['Лишние цели',String(d.predictions.length-d.correct)],...predictions]),
      note('Сплошные линии — разметка, пунктир — предсказания. × означает пропуск, + обозначает лишнюю цель. '+notes.join(' ')));
  }
  function pairedTotals(out) {
    const {a,b,diffs,totals}=comparison,rows=[],notes=[];
    for(const [key,s] of totals) {
      for(const [title,r] of [[a.model,s.a],[b.model,s.b]]) {
        rows.push([M.splits[key],title,s.n,r.tp,r.fp,r.fn,pct(r.tp,r.tp+r.fp),pct(r.tp,r.tp+r.fn)]);
      }
      notes.push(note(M.splits[key]+' · только BB9.5 нашёл '+s.lost+' · только D нашёл '+s.gained+'.'));
    }
    const switches=['a','b'].map(key=>button('mark-model-'+key,comparison[key].model,()=>{
      if(busy || !comparison)return;
      reviews=comparison[key];refresh();draw();
    }));
    const jump=button('mark-difference','К следующему отличию',()=>{
      if(busy || !comparison)return;
      for(let step=1;step<=items.length;step++) {
        const n=(step+index)%items.length;
        if(comparison.diffs.has(items[n].name)) {selectFile(n);return;}
      }
    },'btn quiet','next');
    out.replaceChildren(subtitle(comparison.demo?'Учебный пример · синтетика':'Сравнение на одних снимках',
      a.ordered?'Кадры по порядку':'Отдельные кадры'),
      T.layout.table(['Выборка','Скрипт','Кадры','TP','FP','FN','Точность','Полнота'],rows,'Сравнение скриптов'),
      ...notes,note('Различия в найденных метках или числе ложных целей на '+diffs.size+' из '+a.size+' кадров. Выберите версию для просмотра на снимке.'),
      group('actions',...switches,jump));
    if(comparison.demo)out.append(note('Поворот и винт показывают улучшение. Блик и мелкий мяч показывают ошибки D. Это подобранные примеры, по ним нельзя оценить дальность или FPS.'));
  }
  function totals() {
    const out=$('mark-score');out.hidden=!reviews;
    if(!reviews) {out.replaceChildren();return;}
    if(comparison){pairedTotals(out);return;}
    const split=new Map();
    for(const d of reviews.values()) {
      if(!split.has(d.split)) split.set(d.split,{n:0,tp:0,fp:0,fn:0,isolated:{tp:0,fp:0,fn:0},gaps:0,gained:0,lost:0});
      const row=split.get(d.split);
      row.n++;row.tp+=d.correct;row.fp+=d.predictions.length-d.correct;row.fn+=d.missed.length;
      if(reviews.ordered) {
        for(const key of ['tp','fp','fn'])row.isolated[key]+=d.isolated[key];
        row.gaps+=Number(d.phase==='GAP');row.gained+=d.gained.length;row.lost+=d.lost.length;
      }
    }
    const metrics=(name,n,a)=>[name,n,a.tp,a.fp,a.fn,pct(a.tp,a.tp+a.fp),pct(a.tp,a.tp+a.fn)];
    const rows=[];
    for(const [key,a] of split) {
      rows.push(metrics(M.splits[key]+(reviews.ordered?' · серия':''),a.n,a));
      if(reviews.ordered)rows.push(metrics(M.splits[key]+' · по одному',a.n,a.isolated));
    }
    out.replaceChildren(subtitle('Сверка с отчётом',reviews.model+' · '+reviews.version.slice(0,12)),
      T.layout.table(['Выборка','Кадры','TP','FP','FN','Точность','Полнота'],
        rows,'Метрики детектора'),
      note('Не подстраивайте пороги по контрольной выборке. После просмотра ошибок для нового решения соберите отдельную проверку.'));
    if(reviews.ordered) {
      for(const [key,a] of split)out.append(note(M.splits[key]+' · только в серии '+a.gained+
        ' · только по одному '+a.lost+' · разрывов нумерации '+a.gaps+'.'));
      out.append(note('В обеих строках одни и те же снимки. Первый кадр и кадр после разрыва всегда обрабатываются без истории.'));
    }
  }
  function refresh() {
    const activeItem=current(),locked=!!reviews,has=!!activeItem,ready=items.filter(M.ready).length;
    $('mark-lesson').hidden=has;
    $('mark-lesson').disabled=busy;
    if(comparison) {
      for(const key of ['a','b']) {
        const active=reviews===comparison[key],b=$('mark-model-'+key);
        b.disabled=busy;b.className=active?'btn primary':'btn outline';
        b.setAttribute('aria-pressed',String(active));
      }
      $('mark-difference').disabled=busy||!comparison.diffs.size;
    }
    $('mark-meter').textContent=has?'Размечено '+ready+' из '+items.length:'Кадры не открыты';
    $('mark-files').replaceChildren(...items.map((a,j)=>{
      const report=reviews?.get(a.name);
      const prefix=report&&(report.missed.length || report.predictions.length>report.correct)?'! ':M.ready(a)?'✓ ':'';
      return option(String(j),(comparison?.diffs.has(a.name)?'Δ ':'')+prefix+(j+1)+' · '+a.name);
    }));
    $('mark-files').value=String(index);
    $('mark-files').disabled=busy||!has;
    $('mark-prev').disabled=busy||!index;
    $('mark-next').disabled=busy||index+1>=items.length;
    $('mark-add').disabled=busy||locked;
    $('mark-import').disabled=busy||locked||!has;
    $('mark-export').disabled=busy||!ready||!!comparison?.demo;
    $('mark-results').disabled=busy||!has||ready!==items.length;
    $('mark-results').replaceChildren(icon(locked?'close':'compare'),locked?'Закрыть отчёт':'Сверить с JSON');
    $('mark-reset').disabled=busy||!has;
    $('mark-series').disabled=$('mark-split').disabled=busy||locked;
    $('mark-all').disabled=busy||locked||!has;
    $('mark-raw').disabled=busy||!bitmap;
    $('mark-toolbar').hidden=locked;
    $('mark-toolbar').disabled=busy||!bitmap;
    $('mark-undo').disabled=busy||locked||!activeItem?.history.length;
    $('mark-stage').hidden=!bitmap;
    $('mark-placeholder').hidden=!!bitmap;
    $('mark-size').textContent=has?activeItem.w+' × '+activeItem.h+' px':'';
    $('mark-pointer').textContent=busy?'Декодирование…':'';
    $('mark-canvas').classList.toggle('readonly',locked);
    const list=$('mark-list');list.replaceChildren();
    $('mark-help-list').hidden=has;
    if(!has) return;
    $('mark-series').value=activeItem.series;$('mark-split').value=activeItem.split;
    if(locked) list.append(reviewNote(activeItem));
    list.append(subtitle('На кадре',activeItem.none?'Нет мячей':activeItem.points.length+' / 56'));
    if(!locked) $('mark-none').replaceChildren(icon(activeItem.none?'undo':'check'),activeItem.none?'Снять отметку':'Нет мячей');
    if(!activeItem.points.length) {
      list.append(note(activeItem.none?'Явно размеченный фон. Такой кадр выявляет ложные цели.':'Отметьте все видимые мячи. Для проверенного пустого кадра нажмите «Нет мячей».'));
    }
    for(const [i,p] of activeItem.points.entries()) {
      const [key,x,y,r]=p;
      const dot=e('span',{class:'object-dot'},short[key]+(i+1));dot.style.backgroundColor=M.palette[key];
      const del=e('button',{class:'icon small','aria-label':'Удалить метку '+(i+1),onclick:()=>remove(i)},icon('erase'));
      list.append(group('mark-object',dot,e('div',null,e('b',null,M.kinds[key]),e('small',null,
        'x '+num(x,1)+' · y '+num(y,1)+' · r '+num(r,1))),!locked&&del));
    }
  }
  async function selectFile(n) {
    if(!items[n]) return;
    index=n;const item=items[n],seq=++version;
    drag=null;bitmap?.close();bitmap=null;busy=true;warn('');$('mark-raw').checked=false;
    for(const id of ['mark-x','mark-y','mark-radius']) $(id).value='';
    refresh();
    try {
      const next=await M.imageFile(item.file,true);
      if(seq!==version) {next.close();return;}
      bitmap=next;
      const style=$('mark-stage').style;
      style.aspectRatio=item.w+' / '+item.h;
      style.maxWidth='calc( min(63vh, 690px) * '+(item.w/item.h)+' )';
    } catch {warn('Не удалось открыть '+item.name+'. Используйте неповреждённый PNG или JPEG.');}
    finally {if(seq===version){busy=false;refresh();draw();}}
  }

  function getSeries() {
    const series=$('mark-series').value.trim(),split=$('mark-split').value;
    if(!M.validSet(series,split)) throw new Error('Код серии от 1 до 48 символов. Допустимы буквы, цифры, _ и дефис внутри.');
    return {series,split};
  }
  function applySeries(all) {
    if(!current() || busy || reviews) return;
    try {
      const selection=getSeries();
      const update=items.map((r,j)=>j===index||all?{...r,...selection}:r);
      M.sameSeries(update);
      items=update;afterChange();
    } catch(err) {warn(err.message);}
  }
  async function addFiles(files) {
    if(!files.length || busy || reviews) return;
    const before=items.length;
    try {
      const selection=getSeries();
      if(items.length+files.length>128) throw new Error('Один набор содержит до 128 снимков. Большую серию разделите на наборы.');
      const names=new Set(items.map(r=>r.name.toLowerCase())),newItems=[];
      busy=true;warn('');refresh();
      for(const file of files) {
        if(names.has(file.name.toLowerCase())) throw new Error('Два файла называются '+file.name+'. Нужны уникальные имена.');
        names.add(file.name.toLowerCase());
        const {w,h}=await M.imageFile(file);
        newItems.push({name:file.name,file,w,h,points:[],none:false,history:[],...selection});
      }
      const merged=[...items,...newItems];
      M.sameSeries(merged);items=merged;
    } catch(err) {warn(err.message);}
    finally { busy=false;refresh(); }
    if(items.length>before) await selectFile(before);
  }
  function exportMarks() {
    const ready=items.filter(M.ready);
    const perform=()=>{
      try {
        save('labels.csv',M.csv(ready),'text/csv;charset=utf-8');changeFlag(false);
        notify('Экспортировано кадров — '+ready.length+'. Положите labels.csv рядом со снимками.');
      } catch(err) {warn(err.message);}
    };
    if(ready.length<items.length) confirm('Сохранить часть набора?',
      'Будут сохранены только '+ready.length+' из '+items.length+' кадров. Остальные не попадут в CSV.','Сохранить часть',perform);
    else perform();
  }
  async function importMarks(file) {
    if(!file || reviews || busy) return;
    let replacement;
    try {
      if(file.size>2*1024*1024) throw new Error('Файл разметки слишком большой.');
      busy=true;warn('');refresh();
      replacement=M.parseCSV(await file.text(),items);
    } catch(err) {warn(err.message);}
    finally {busy=false;refresh();}
    if(!replacement) return;
    function apply() {
      const keep=items.some((item,i)=>item===replacement[i] && M.ready(item));
      items=replacement;
      changeFlag(dirty && keep);refresh();draw();notify('Открыты метки из '+file.name);
    }
    if(items.some(M.ready)) confirm('Загрузить метки?',
      'Для кадров из CSV будут заменены текущие отметки вместе с историей изменений.','Загрузить',apply);
    else apply();
  }
  async function loadReports(files,demo=false) {
    if(!files.length || busy || reviews || (demo && items.length))return;
    let open=false;
    try {
      if(files.length>2)throw new Error('Откройте один отчёт либо два для сравнения.');
      if(files.some(f=>f.size>4*1024*1024))throw new Error('Отчёт слишком большой.');
      busy=true;warn('');refresh();
      let sample=items;
      if(demo) {
        const entries=[];
        for(const [name,png] of Object.entries(T.blackLesson.files)) {
          const bytes=Uint8Array.from(atob(png),c=>c.charCodeAt(0));
          const file=new File([bytes],name,{type:'image/png'});
          const {w,h}=await M.imageFile(file);
          entries.push({name,file,w,h,points:[],none:false,history:[]});
        }
        sample=M.parseCSV(T.blackLesson.labels,entries);
      }
      const [first,second]=files;
      const left=await M.review(await first.text(),sample);
      const match=second?M.pair(left,await M.review(await second.text(),sample)):null;
      if(match)match.demo=demo;
      items=sample;comparison=match;reviews=match?.b||left;totals();
      if(demo)open=true;
      else notify('Проверка завершена. Разметка заблокирована на время просмотра.');
    } catch(err) {warn(err instanceof SyntaxError?'Файл не читается как JSON.':err.message);}
    finally {busy=false;refresh();draw();}
    if(open)await selectFile(Math.max(0,items.findIndex(i=>comparison.diffs.has(i.name))));
  }
  function clear() {
    version++;bitmap?.close();bitmap=null;index=0;items=[];reviews=null;comparison=null;drag=null;
    changeFlag(false);warn('');totals();refresh();
    const c=$('mark-canvas');c.width=c.height=1;
  }
  function button(id,title,fn,style='btn outline',glyph) {
    const b=btn(title,fn,style,glyph);b.id=id;return b;
  }
  function input(id,accept,fn,multiple=false) {
    const el=e('input',{id,type:'file',hidden:true,multiple,accept});
    el.onchange=()=>{const files=Array.from(el.files);el.value='';fn(multiple?files:files[0]);};
    return el;
  }
  function buildToolbar() {
    const kinds=e('div',{id:'mark-kinds',role:'group','aria-label':'Тип мяча'});
    for(const [key,label] of Object.entries(M.kinds)) {
      const dot=e('i',{class:'dot'});dot.style.backgroundColor=M.palette[key];
      kinds.append(e('button',{type:'button','data-kind':key,'aria-pressed':String(key===currentKind),
        onclick:()=>selectKind(key)},dot,label));
    }
    const fields=[['mark-x','Центр X'],['mark-y','Центр Y'],['mark-radius','Радиус']].map(([id,label])=>
      e('label',null,label,e('input',{type:'number',step:'any',min:0,max:4096,id,inputmode:'decimal',required:true})));
    const more=e('details',null,e('summary',null,'Ввести координаты вручную'),
      e('form',{onsubmit:ev=>{
        ev.preventDefault();
        addPoint([currentKind,...fields.map(f=>f.lastChild.valueAsNumber)]);
      }},group('manual-point',...fields),e('button',{type:'submit',class:'btn outline'},'Добавить метку')));
    return e('fieldset',{id:'mark-toolbar'},e('legend',null,'Тип мяча'),kinds,
      group('actions',button('mark-undo','Отменить',undo,'btn quiet','undo'),
        button('mark-none','Нет мячей',empty,'btn quiet','check')),more);
  }
  function keyboard(ev) {
    if(!active || !current() || busy || ev.altKey || ev.metaKey || ev.ctrlKey || $('dialog').open ||
      ev.target.closest('input,select,textarea,button,a,[contenteditable]')) return;
    if(ev.key==='Escape') cancel();
    else if(ev.key==='ArrowLeft' && index>0) selectFile(index-1);
    else if(ev.key==='ArrowRight' && index+1<items.length) selectFile(index+1);
    else if(['1','2','3','4'].includes(ev.key)) selectKind(Object.keys(M.kinds)[Number(ev.key)-1]);
    else if(ev.code==='KeyZ') undo();
    else return;
    ev.preventDefault();
  }
  function guide() {
    modal('Разметка и независимая проверка',
      e('p',null,'1. Выберите отдельный каталог снимков в исходной ориентации. Не используйте нарисованные детектором контуры как разметку. Работайте с PNG или JPEG до 16 МиБ.'),
      e('p',null,'2. Одну съёмку держите в одной выборке. Для контрольной проверки сделайте другую серию и не меняйте по ней настройки. Задайте код серии и примените его к кадрам.'),
      e('p',null,'3. Нажмите на центр и проведите к краю мяча. Для частичного перекрытия оцените полный радиус. Координаты идут от центра верхнего левого пикселя, X вправо, Y вниз. Повторите для каждого мяча. Для пустого кадра укажите «Нет мячей».'),
      e('p',null,'4. Сохраните labels.csv в папку со снимками. Для продолжения выберите те же снимки и откройте CSV. Для расчёта используйте новый путь отчёта.'),
      e('pre',{class:'example-cmd'},'.venv/bin/python -B tools/vision/field_eval.py снимки/labels.csv --out снимки/оценка.json'),
      e('p',null,'5. В той же вкладке нажмите «Сверить с JSON». Отчёт должен относиться ко всем открытым кадрам. Проверьте отдельно лишние цели и пропуски, включая фон без мячей.'),
      e('p',null,'Для BB9.5 выберите чёрный мяч и отдельный набор. Если в нём только пустые кадры, добавьте --black. Для кадров одной съёмки с именами floor_001.png, floor_002.png добавьте --ordered. Разрыв нумерации сбрасывает историю.'),
      e('p',null,'Для сравнения с экспериментальным BB9.6D-LAB повторите запуск на тех же снимках с --black-trial и новым именем JSON. Уберите --black. Нажмите «Сверить с JSON» и выберите оба отчёта одновременно. Кнопки с версиями меняют пунктир на снимке. Значок Δ отмечает расхождение.'),
      note('Вне полей ввода нажимайте 1, 2, 3 для сезонных цветов, 4 для чёрного, Z для отмены. Стрелки меняют кадр. Страница не сохраняет снимки после закрытия.'));
  }
  T.modules.labels={init(){
    const files=input('mark-input','.png,.jpg,.jpeg,image/png,image/jpeg',addFiles,true);
    const labels=input('mark-csv','.csv,text/csv',importMarks),report=input('mark-json','.json,application/json',loadReports,true);
    const series=e('label',null,'Серия',e('input',{id:'mark-series',type:'text',maxlength:48,value:'field01',autocomplete:'off'}));
    const split=e('select',{id:'mark-split'});fill(split,M.splits);
    const apply=button('mark-all','На все кадры',()=>{
      const perform=()=>applySeries(true);
      if(items.length>1) confirm('Указать общую серию?','Код и выборка будут назначены всем открытым снимкам. Координаты сохранятся.','Применить',perform);
      else perform();
    },'btn quiet');
    series.lastChild.onchange=()=>applySeries(false);
    split.onchange=()=>applySeries(false);
    const cv=e('canvas',{id:'mark-canvas',width:1,height:1,role:'img',tabindex:0,
      onpointerdown:begin,onpointermove:move,onpointerup:end,onpointercancel:cancel,
      onlostpointercapture:()=>{if(drag) cancel();}});
    const canvas=group('mark-box',e('div',{id:'mark-placeholder'},icon('image'),
      e('strong',null,'Откройте кадры с камеры'),e('span',null,'PNG или JPEG без подписей и контуров'),
      btn('Выбрать снимки',()=>files.click(),'btn primary','folder'),
      button('mark-lesson','Сравнить детекторы на примере',()=>{
        loadReports(T.blackLesson.reports.map(r=>new Blob([JSON.stringify(r)])),true);
      },'link','compare')),
      e('div',{id:'mark-stage',hidden:true},cv));
    const arrow=(id,title,glyph,move)=>e('button',{id,title,'aria-label':title,class:'icon outline',onclick:()=>selectFile(index+move)},icon(glyph));
    const nav=group('frame-nav',arrow('mark-prev','Предыдущий снимок','prev',-1),
      e('label',{for:'mark-files'},'Кадр'),
      e('select',{id:'mark-files',onchange:ev=>selectFile(Number(ev.target.value))}),
      arrow('mark-next','Следующий снимок','next',1));
    const stat=group('mark-coord',e('span',{id:'mark-size'}),e('span',{id:'mark-pointer'}),
      e('label',null,e('input',{id:'mark-raw',type:'checkbox',onchange:draw}),'Без разметки'));
    $('labels').append(viewIntro('Разметка снимков','Выберите тип мяча и проведите от центра до края. Кадры обрабатываются на этом компьютере.','Без отправки файлов'),
      files,labels,report,group('actions',button('mark-add','Добавить снимки',()=>files.click(),'btn primary','image'),
        button('mark-import','Открыть CSV',()=>labels.click(),'btn outline','folder'),
        button('mark-export','Сохранить CSV',exportMarks,'btn outline','save'),
        button('mark-results','Сверить с JSON',()=>{
          if(comparison?.demo)clear();
          else if(reviews) {comparison=null;reviews=null;totals();warn('');refresh();draw();} else report.click();
        },'btn outline','compare'),
        button('mark-reset','Новый набор',()=>confirm('Начать новый набор?','Закроются открытые снимки и разметка в текущей вкладке. Несохранённые отметки пропадут. Сами файлы останутся на диске.','Начать заново',clear),'btn outline'),
        btn('Как разметить',guide,'link','help')),
      e('p',{id:'mark-error',role:'alert',class:'error',hidden:true}),
      e('section',{id:'mark-score',class:'block',hidden:true}),
      group('mark-grid',group('stack',group('mark-area',nav,canvas,stat),
          note('Ориентация исходных пикселей без поворота EXIF. P, R, B обозначают POLLEN и два цвета NECTAR. K обозначает чёрный тренировочный мяч. Для BB9.5 используйте отдельный набор. Перед закрытием сохраните CSV.')),
        group('stack',block(subtitle('Набор',e('span',{id:'mark-meter'})),group('series-fields',series,e('label',null,'Выборка',split)),
          group('actions',apply,note('Задайте серию для выбранного кадра или всего набора.'))),
          block(buildToolbar(),e('div',{id:'mark-list'}),
            e('p',{id:'mark-help-list',class:'callout'},'Сначала разметьте снимки, включая фон без мячей. Для независимой проверки отложите целую серию, снятую отдельно.')))));
    new ResizeObserver(draw).observe(cv);
    document.addEventListener('keydown',keyboard);
    refresh();
  },show(){active=true;draw();},hide(){active=false;drag=null;}};
})();
