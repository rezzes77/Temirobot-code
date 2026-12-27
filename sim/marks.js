/* Label and review contracts mirror tools/vision/field_eval.py. Decode at most one bitmap at once. */
(() => {
  'use strict';
  const kinds={POLLEN:'POLLEN',RED_NECTAR:'Красный NECTAR',BLUE_NECTAR:'Синий NECTAR',BLACK:'Чёрный мяч'};
  const palette={POLLEN:'#ffdc26',RED_NECTAR:'#ff6069',BLUE_NECTAR:'#53b7ff',BLACK:'#d0c4f6'};
  const separate='Соберите два отдельных набора для чёрных и цветных мячей.';
  const splits={tune:'Настройка',test:'Проверка',example:'Пример'};
  const header='image,scenario,split,width,height,class,cx,cy,radius';
  const fileName=/^[\p{L}\p{N}_][\p{L}\p{N}_ ().-]{0,115}\.(png|jpe?g)$/iu;
  const seriesName=/^[\p{L}\p{N}_][\p{L}\p{N}_-]{0,47}$/u;
  const require=(ok,why)=>{if(!ok) throw new Error(why);};
  const positive=v=>Number.isFinite(v) && v>0;
  const validImage=name=>fileName.test(name);
  const validSet=(series,split)=>seriesName.test(series) && Object.hasOwn(splits,split);
  function dimensions(w,h) {
    require(Number.isInteger(w) && Number.isInteger(h) && w>=80 && h>=60 && w<=4096 && h<=4096 && w*h<=8500000,
      'Размеры кадра от 80 × 60 до 4096 по каждой оси, максимум 8,5 Мп.');
  }
  function validatePoint(item,p) {
    const [key,x,y,r]=p;
    require(Object.hasOwn(kinds,key) && Number.isFinite(x) && Number.isFinite(y) && positive(r) &&
      x>=0 && y>=0 && x<item.w && y<item.h && r<=Math.max(item.w,item.h),'Проверьте класс, центр и радиус.');
    require(item.points.length<56,'В одном кадре до 56 мячей.');
    require(item.points.every(p=>(p[0]==='BLACK')===(key==='BLACK')),separate);
    for(const [,a,b,c] of item.points)
      require(Math.hypot(x-a,y-b)>=.4*Math.min(r,c),'Здесь уже есть центр. Удалите старую отметку или уточните положение.');
  }
  function add(item,point) {
    validatePoint(item,point);item.none=false;item.points.push(point);
  }
  const ready=item=>!!item && (item.none || item.points.length>0);
  function sameSeries(items) {
    const set=new Map();
    const colors=new Set();
    for(const r of items) {
      for(const p of r.points||[])colors.add(p[0]==='BLACK');
      require(colors.size<=1,separate);
      require(validSet(r.series,r.split),'В коде серии допустимы буквы, цифры, _ и дефис. Начните с буквы, цифры или _.');
      require(!set.has(r.series)||set.get(r.series)===r.split,'Серия «'+r.series+'» попала в разные выборки. Для проверки снимите отдельную серию.');
      set.set(r.series,r.split);
    }
  }
  function csv(items) {
    sameSeries(items);
    const output=[header];
    for(const r of items) {
      require(validImage(r.name) && ready(r),'Для '+r.name+' нужны мячи или явная отметка «Нет мячей».');
      const common=[r.name,r.series,r.split,r.w,r.h];
      if(r.none) output.push([...common,'NONE','','',''].join(','));
      else for(const p of r.points) output.push([...common,...p].join(','));
    }
    require(output.length>1 && output.length<=5001,'Разделите набор на части по 5000 строк или меньше.');
    return output.join('\n')+'\n';
  }
  function parseCSV(text,items) {
    const lines=text.replace(/^\ufeff/,'').trimEnd().split(/\r?\n/,5002);
    require(lines.length>=2 && lines.length<=5001 && lines[0]===header,'Ожидается labels.csv с 9 столбцами и данными до 5000 строк.');
    const byName=new Map(items.map(r=>[r.name,r])), replacements=new Map();
    const value=s=>/^(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?$/.test(s)?Number(s):NaN;
    for(let n=1;n<lines.length;n++) {
      const row=lines[n].split(','),[name,series,split,w,h,kind,x,y,r]=row;
      const src=byName.get(name);
      require(src,'Сначала выберите все снимки из CSV. Не хватает файла «'+name+'».');
      require(row.length===9 && +w===src.w && +h===src.h && validSet(series,split),'Размер или серия в строке '+(n+1)+'.');
      if(!replacements.has(name)) replacements.set(name,{...src,points:[],none:false,series,split,history:[]});
      const dest=replacements.get(name);
      require(dest.series===series && dest.split===split && !dest.none,'Несовместимые метки в строке '+(n+1)+'.');
      if(kind==='NONE') {
        require(!x && !y && !r && !dest.points.length,'Кадр NONE не должен содержать мячи.');dest.none=true;
      } else add(dest,[kind,value(x),value(y),value(r)]);
    }
    const result=items.map(r=>replacements.get(r.name)||r);
    sameSeries(result);
    return result;
  }
  async function fileHash(file) {
    require(globalThis.crypto?.subtle,'Для сравнения файлов запустите панель через Java в современном браузере.');
    const hash=await crypto.subtle.digest('SHA-256',await file.arrayBuffer());
    return Array.from(new Uint8Array(hash),v=>v.toString(16).padStart(2,'0')).join('');
  }
  async function review(json,items) {
    const data=JSON.parse(json);
    require(data?.format==='Temirobot field-eval 1' && Array.isArray(data.details) && data.details.length===items.length &&
      /^[a-f0-9]{64}$/.test(data.source),'Нужен новый отчёт field_eval.py ровно по открытым кадрам.');
    const byName=new Map(items.map(r=>[r.name,r])),result=new Map(),before=new Map();
    const model=data.model??'BB26.3', mode=data.mode??'stills';
    const black=['BB9.5','BB9.6D-LAB'].includes(model), ordered=mode==='ordered',capacity=black?8:4;
    require((black || model==='BB26.3') && ['stills','ordered'].includes(mode),'Неизвестный режим анализа.');
    for(const row of data.details) {
      const item=byName.get(row.image);
      require(item && ready(item) && !result.has(item.name) && item.series===row.scenario && item.split===row.split &&
        item.w===row.width && item.h===row.height && JSON.stringify(row.truth)===JSON.stringify(item.points),
        'Разметка и отчёт различаются. Откройте исходные снимки и соответствующий labels.csv.');
      const bad='Повреждённая строка отчёта для '+item.name+'.';
      require(row.truth.every(p=>(p[0]==='BLACK')===black) &&
        Number.isInteger(row.flags) && row.flags>=0 && row.flags<=(black?0:7) &&
        Number.isInteger(row.count) && row.count>=0 && row.count<=(black?8:12) && Array.isArray(row.missed) &&
        row.missed.length+row.correct===item.points.length && new Set(row.missed).size===row.missed.length &&
        row.missed.every(i=>Number.isInteger(i) && i>=0 && i<item.points.length) && Array.isArray(row.predictions) &&
        row.predictions.length===((row.flags&3)?0:Math.min(capacity,row.count)) &&
        row.predictions.filter(p=>p.matched===true).length===row.correct,bad);
      for(const p of row.predictions) {
        require(typeof p.matched==='boolean' && Object.hasOwn(kinds,p.label) && Number.isFinite(p.cx) && Number.isFinite(p.cy) &&
          p.cx>=-.5 && p.cy>=-.5 && p.cx<item.w && p.cy<item.h && positive(p.r) && p.r<=item.w &&
          (p.label==='BLACK')===black &&
          (black?p.confidence===null:Number.isFinite(p.confidence) && p.confidence>=0 && p.confidence<=1),bad);
      }
      if(ordered) {
        const prior=before.get(row.scenario),prev=prior?.index;
        const parts=/^(.*?)([0-9]{1,10})\.(?:jpe?g|png)$/i.exec(item.name);
        require(parts && !/\d$/.test(parts[1]) && +parts[2]===row.index &&
          (!prior || (row.index>prev && parts[1]===prior.prefix && item.w===prior.w && item.h===prior.h)),bad);
        require(row.phase===(!prior?'FIRST':prev+1===row.index?'NEXT':'GAP'),bad);
        before.set(row.scenario,{index:row.index,prefix:parts[1],w:item.w,h:item.h});
        const a=row.isolated;
        const indices=ids=>Array.isArray(ids) && ids.length===new Set(ids).size &&
          ids.every(n=>Number.isInteger(n)&&n>=0&&n<row.truth.length);
        require(a && [a.tp,a.fp,a.fn].every(v=>Number.isInteger(v)&&v>=0) &&
          a.tp+a.fp<=capacity && a.tp+a.fn===row.truth.length &&
          indices(row.gained) && indices(row.lost) && a.tp+row.gained.length-row.lost.length===row.correct &&
          row.gained.every(n=>!row.missed.includes(n)) && row.lost.every(n=>row.missed.includes(n)),bad);
        if(row.phase!=='NEXT')require(!row.gained.length && !row.lost.length && a.tp+a.fp===row.predictions.length,bad);
      }
      require(await fileHash(item.file)===row.file_sha256,'Изображение изменилось после расчёта отчёта. Проверьте '+item.name+'.');
      result.set(item.name,row);
    }
    result.version=data.source;
    result.ordered=ordered;
    result.model=model;
    require(!ordered||Array.from(result.values()).some(r=>r.phase==='NEXT'),'В отчёте нет соседних кадров.');
    return result;
  }
  // Reports are both checked against the same images and labels before joining.
  // Compare individual labels even if two runs produced equal aggregate counts.
  function pair(first,second) {
    const [a,b]=first.model==='BB9.5'?[first,second]:[second,first];
    const expected=window.Temi.blackLesson.reports;
    require(a.model==='BB9.5' && b.model==='BB9.6D-LAB','Выберите отчёт BB9.5 и отчёт BB9.6D-LAB.');
    require(a.version===expected[0].source && b.version===expected[1].source,
      'Версии скриптов отличаются от проверенных в этой сборке. Каждый отчёт можно открыть отдельно.');
    require(a.ordered===b.ordered && a.size===b.size,'Оба отчёта должны иметь одинаковый режим и число кадров.');
    const diffs=new Map(),totals=new Map();
    for(const [key,left] of a) {
      const right=b.get(key);
      require(right && left.file_sha256===right.file_sha256 && left.phase===right.phase &&
        left.index===right.index,'Не совпадают кадры или границы серии.');
      const name=left.split;
      if(!totals.has(name))totals.set(name,{n:0,a:{tp:0,fp:0,fn:0},b:{tp:0,fp:0,fn:0},gained:0,lost:0});
      const split=totals.get(name);
      split.n++;
      for(const [metric,row] of [[split.a,left],[split.b,right]]) {
        metric.tp+=row.correct;
        metric.fp+=row.predictions.length-row.correct;
        metric.fn+=row.missed.length;
      }
      const gained=left.missed.filter(i=>!right.missed.includes(i));
      const lost=right.missed.filter(i=>!left.missed.includes(i));
      const from=left.predictions.length-left.correct,to=right.predictions.length-right.correct;
      if(gained.length || lost.length || from!==to)diffs.set(key,{gained,lost,from,to});
      split.gained+=gained.length;split.lost+=lost.length;
    }
    return {a,b,diffs,totals};
  }

  /* Check dimensions before decoding and ignore rotation metadata, as does IMREAD_IGNORE_ORIENTATION. */
  async function imageFile(file,decode=false) {
    require(validImage(file.name),'Нужно простое имя PNG или JPEG. Используйте буквы, цифры, пробелы, _ и дефис.');
    require(file.size>=24 && file.size<=16*1024*1024,'Нужен снимок размером до 16 МиБ.');
    const v=new DataView(await file.arrayBuffer());
    let w=0,h=0,skip=[],pos=0;
    const png=/\.png$/i.test(file.name);
    if(png) {
      require(v.getUint32(0)===0x89504e47 && v.getUint32(4)===0x0d0a1a0a && v.getUint32(8)===13 &&
        v.getUint32(12)===0x49484452,'Неверный заголовок PNG.');
      w=v.getUint32(16); h=v.getUint32(20);pos=8;
      while(pos+12<=file.size) {
        const len=v.getUint32(pos)+12,type=v.getUint32(pos+4);
        require(pos+len<=file.size && type!==0x6163544c,'Нужен один неповреждённый кадр PNG без анимации.');
        if(type===0x65584966) skip.push([pos,pos+len]);
        pos+=len;
        if(type===0x49454e44) break;
      }
    } else {
      require(v.getUint16(0)===0xffd8,'Неверный заголовок JPEG.');
      pos=2;
      while(pos+4<=file.size) {
        const start=pos;
        require(v.getUint8(pos)===0xff,'Повреждённый JPEG.');
        while(pos<file.size && v.getUint8(pos)===0xff) pos++;
        require(pos+3<=file.size,'Потерян заголовок JPEG.');
        const type=v.getUint8(pos++),len=v.getUint16(pos);
        if(type===0xda || type===0xd9) break;
        require(len>=2 && pos+len<=file.size,'Повреждённые метаданные JPEG.');
        if(type===0xe1) skip.push([start,pos+len]);
        if([0xc0,0xc1,0xc2].includes(type) && len>=8) {
          require(!w,'Повтор размера JPEG.');
          w=v.getUint16(pos+5);h=v.getUint16(pos+3);
        }
        pos+=len;
      }
    }
    dimensions(w,h);
    require(skip.length<=20,'Слишком много блоков метаданных.');
    if(!decode) return {w,h};
    const parts=[];
    let prev=0;
    for(const [a,b] of skip) { parts.push(file.slice(prev,a));prev=b; }
    parts.push(file.slice(prev));
    const bitmap=await createImageBitmap(new Blob(parts,{type:png?'image/png':'image/jpeg'}),{colorSpaceConversion:'none'});
    if(bitmap.width!==w || bitmap.height!==h) { bitmap.close();throw new Error('Размер после декодирования отличается.'); }
    return bitmap;
  }
  window.Temi.marks={kinds,palette,splits,validSet,validatePoint,add,ready,sameSeries,csv,parseCSV,review,imageFile,pair};
})();
