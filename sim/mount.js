/* Offline rigid registration of a stationary sticker relative to the robot.
 * No interface to hardware or configuration. See docs/CAMERA_MOUNT.md.
 */
(() => {
  'use strict';
  const T=window.Temi,{trace,survey}=T;
  const header='run,source,split,station,from_ms,until_ms,target,forward_cm,left_cm,up_cm';
  const maxBytes=65536,maxPoints=100;
  const need=(test,text)=>{if(!test) throw new Error(text);};
  const sum=a=>a.reduce((x,y)=>x+y,0);
  const dot=(a,b)=>sum(a.map((x,i)=>x*b[i]));
  const add=(a,b)=>a.map((x,i)=>x+b[i]), sub=(a,b)=>a.map((x,i)=>x-b[i]);
  const mv=(m,x)=>m.map(row=>dot(row,x));
  const norm=a=>Math.hypot(...a);
  const dev=(a,b)=>norm(sub(a,b));
  const cols=rows=>rows[0].map((_,i)=>rows.map(r=>r[i]));
  const mean=rows=>cols(rows).map(a=>sum(a)/a.length);
  const rms=seq=>Math.sqrt(dot(seq,seq)/seq.length);
  const deg=180/Math.PI;
  const opticalToBody=([right,down,forward])=>[forward,-right,-down];
  const project=(model,camera)=>add(model.translation_cm,mv(model.rotation,opticalToBody(camera)));
  const det=([[a,b,c],[d,e,f],[g,h,i]])=>a*(e*i-f*h)-b*(d*i-f*g)+c*(d*h-e*g);

  // Jacobi rotations for real symmetric matrices of size 3 or 4.
  function eigen(matrix) {
    const a=matrix.map(row=>row.slice()),n=a.length;
    const v=a.map((row,i)=>row.map((_,j)=>+(i===j)));
    const tol=Math.max(1,...a.flat().map(Math.abs))*1e-14;
    for(let step=0;step<100;step++) {
      let p=0,q=1;
      for(let i=0;i<n;i++) for(let j=i+1;j<n;j++) if(Math.abs(a[i][j])>Math.abs(a[p][q])) {p=i;q=j;}
      if(Math.abs(a[p][q])<=tol) {
        return cols(v).map((vector,i)=>({value:a[i][i],vector})).sort((x,y)=>y.value-x.value);
      }
      const u=a[p][p],b=a[p][q],w=a[q][q];
      const phi=.5*Math.atan2(2*b,w-u);
      const c=Math.cos(phi),s=Math.sin(phi);
      for(let i=0;i<n;i++) {
        const x=v[i][p],y=v[i][q];
        v[i][p]=c*x-s*y;v[i][q]=s*x+c*y;
        if(i===p || i===q) continue;
        const j=a[i][p],k=a[i][q];
        a[i][p]=a[p][i]=c*j-s*k;
        a[i][q]=a[q][i]=s*j+c*k;
      }
      a[p][p]=u*c*c-2*b*s*c+w*s*s;
      a[q][q]=w*c*c+2*b*s*c+u*s*s;
      a[p][q]=a[q][p]=0;
    }
    throw new Error('Вычисление поворота не сошлось.');
  }

  const moments=(a,b)=>cols(a).map(x=>cols(b).map(y=>dot(x,y)/a.length));
  function spread(centered) {
    return eigen(moments(centered,centered)).map(t=>Math.sqrt(Math.max(0,t.value)));
  }
  // Horn, JOSA A 4 (1987), unit quaternion, scale fixed at one. The largest
  // algebraic eigenvalue is needed, including for half-turns.
  function solve(points) {
    need(points.length>=4,'Нужны разные положения мишени.');
    const left=points.map(p=>opticalToBody(p.camera_cm)),right=points.map(p=>p.body_cm);
    const a=mean(left),b=mean(right);
    const p=left.map(row=>sub(row,a)),q=right.map(row=>sub(row,b));
    const from=spread(p),to=spread(q);
    const S=moments(p,q);
    need(from[1]>1e-4 && to[1]>1e-4,'Мишени лежат на одной прямой.');
    const [[xx,xy,xz],[yx,yy,yz],[zx,zy,zz]]=S;
    const eig=eigen([
      [xx+yy+zz,yz-zy,zx-xz,xy-yx],
      [yz-zy,xx-yy-zz,xy+yx,zx+xz],
      [zx-xz,xy+yx,yy-xx-zz,yz+zy],
      [xy-yx,zx+xz,yz+zy,zz-xx-yy]
    ]);
    need(eig[0].value-eig[1].value>1e-6,'Неоднозначный поворот. Измените расположение мишеней.');
    const [w,x,y,z]=eig[0].vector;
    const R=[
      [1-2*(y*y+z*z),2*(x*y-w*z),2*(x*z+w*y)],
      [2*(x*y+w*z),1-2*(x*x+z*z),2*(y*z-w*x)],
      [2*(x*z-w*y),2*(y*z+w*x),1-2*(x*x+y*y)]
    ];
    const t=sub(b,mv(R,a));
    need(Math.abs(det(R)-1)<1e-9 && t.every(Number.isFinite),'Неверная матрица поворота.');
    const angles=[Math.atan2(R[1][0],R[0][0]),Math.atan2(-R[2][0],Math.hypot(R[0][0],R[1][0])),
      Math.atan2(R[2][1],R[2][2])].map(r=>r*deg);
    return {translation_cm:t,angles_deg:angles,rotation:R,spread_camera_cm:from,spread_body_cm:to,
      scale_ratio:norm(to)/norm(from),reflected:det(S)<0};
  }

  function read(logs,text) {
    need(typeof text==='string' && text.length<=maxBytes && !/[^\x20-\x7e\r\n\ufeff]/.test(text),
      'Нужна ведомость CSV до 64 КиБ.');
    const [names,...lines]=text.replace(/^\ufeff/,'').trimEnd().split(/\r?\n/);
    need(names===header && lines.length>=12 && lines.length<=maxPoints,
      'Проверьте заголовок CSV для крепления и число точек (от 12 до 100).');
    const ids=new Set(),ends={tune:0,test:0};
    const integer=s=>/^(?:0|[1-9]\d{0,5})$/.test(s);
    const number=s=>/^-?(?:0|[1-9]\d{0,2})(?:\.\d{1,4})?$/.test(s) && Math.abs(+s)<=800;
    const result={tune:[],test:[]};
    for(let i=0;i<lines.length;i++) {
      const check=(test,msg)=>need(test,`Строка ${i+2}. ${msg}`);
      const v=lines[i].split(',');
      const [run,source,split,station,a,b,target,...xyz]=v;
      check(v.length===10 && ['tune','test'].includes(split),'Нужны 10 полей с серией tune или test.');
      const log=logs[split];
      check(log.h.run===run && log.h.source===source,'Код или источник не совпадает с выбранным журналом.');
      check(/^[A-Za-z][A-Za-z0-9_-]{0,31}$/.test(station) && !ids.has(station),
        'Укажите уникальное имя точки с латинской буквы, до 32 символов.');
      ids.add(station);
      check(integer(a) && integer(b) && +a>=ends[split] && +b-+a>=500 && +b<=log.end.ms,
        'Нужны минимум 500 мс внутри записи. Проверьте порядок интервалов и наложения.');
      ends[split]=+b;
      check(['C30','C34','C38','C42'].includes(target),'Укажите C30, C34, C38 или C42.');
      check(xyz.every(number) && +xyz[2]>0,
        'Введите координаты от оси робота в см с десятичной точкой и положительной высотой.');
      result[split].push({station,from_ms:+a,until_ms:+b,target,body_cm:xyz.map(Number)});
    }
    need(result.tune.length>=8 && result.test.length>=4,'Нужны минимум 8 точек tune и 4 отдельных точки test.');
    return result;
  }

  // All four centers are present. Their mean must be the reported sticker midpoint.
  // Recompute the line slope to reject bad depth units and distorted constellations.
  function center(row,c) {
    const points=[];
    for(const t of row.tags) if(t[0]>=c[0] && t[0]<c[0]+4) points[t[0]-c[0]]=t.slice(6,9);
    const offsets=[-16.51,-6.985,6.985,16.51],mid=mean(points);
    const axis=cols(points).map(xs=>dot(xs,offsets)/dot(offsets,offsets));
    const error=Math.max(...points.map((p,i)=>norm(sub(sub(p,mid),axis.map(x=>x*offsets[i])))));
    need(dev(mid,c.slice(3,6))<=.0001 && Math.abs(error-c[7])<=.0001,
      `Момент ${row.ms} мс. Координаты меток расходятся со сводкой центра.`);
    return error<=2 && Math.abs(norm(axis)-1)<=.1?mid:null;
  }
  function collect(log,stations) {
    let index=0;
    return stations.map(station=>{
      const {from_ms:from,until_ms:to,target}=station;
      const samples=[],counts={boundary:0,missing:0,partial:0,unstable:0,geometry:0,usable:0};
      const check=(test,msg)=>need(test,station.station+'. '+msg);
      let covered=0,gap=0,end=from,t=-Infinity;
      for(;index<log.rows.length;index++) {
        const row=log.rows[index];
        if(row.ms>=to) break;
        if(row.ms<from || !row.time) continue;
        const capture=row.ms-row.time[0];
        if(capture<from) { counts.boundary++;continue; }
        check(capture>t,'Время съёмки вернулось назад.');
        t=capture;
        const group=row.clusters.find(c=>'C'+c[0]===target);
        if(!group) {counts.missing++;continue;}
        if(group[1]!==15) {counts.partial++;continue;}
        if(group[2]!=='STABLE') {counts.unstable++;continue;}
        const sample=center(row,group);
        if(!sample) {counts.geometry++;continue;}
        samples.push(sample);
        counts.usable++;
        gap=Math.max(gap,row.ms-end);
        end=Math.min(trace.holdUntil(log,index),to);
        covered+=end-row.ms;
      }
      gap=Math.max(gap,to-end);
      const coverage=covered/(to-from);
      check(samples.length>=8 && coverage>=.6 && gap<=350,
        `Полных устойчивых кадров — ${samples.length}, покрытие — ${Math.round(coverage*100)}%, пауза — ${gap} мс. Проверьте неподвижность, ID и время.`);
      const mid=cols(samples).map(v=>survey.stats(v).median);
      const motion=survey.stats(samples.map(p=>dev(p,mid)));
      check(motion.p95Abs<=2.5 && motion.maxAbs<=6,'Слишком большой разброс центра. Повторите замер при неподвижной мишени.');
      return {...station,counts,camera_cm:mid,coverage,max_gap_ms:gap,
        jitter_p95_cm:motion.p95Abs,jitter_max_cm:motion.maxAbs};
    });
  }
  function quality(fit,points) {
    const rows=points.map(r=>{
      const predicted_cm=project(fit,r.camera_cm);
      const delta_cm=sub(predicted_cm,r.body_cm);
      return {...r,predicted_cm,delta_cm,error_cm:norm(delta_cm)};
    });
    const residuals=rows.map(r=>r.error_cm),errors=survey.stats(residuals);
    return {n:points.length,rms_cm:rms(residuals),bias_cm:mean(rows.map(r=>r.delta_cm)),median_cm:errors.median,
      p95_cm:errors.p95Abs,max_cm:errors.maxAbs,stations:rows};
  }
  function sensitivity(fit,points) {
    // Omit one station at a time. The held-out run is never used in a fit.
    return points.map((p,i)=>{
      const other=solve(points.filter((_,j)=>j!==i));
      const chord=dev(fit.rotation.flat(),other.rotation.flat())/Math.sqrt(8);
      return {omitted:p.station,translation_change_cm:dev(fit.translation_cm,other.translation_cm),
        rotation_change_deg:2*Math.asin(Math.min(1,chord))*deg,left_out_error_cm:dev(project(other,p.camera_cm),p.body_cm)};
    });
  }
  function assess(tune,test) {
    const all=tune.concat(test);
    for(let i=0;i<all.length;i++) for(let j=0;j<i;j++) {
      const a=all[i],b=all[j];
      need(dev(a.body_cm,b.body_cm)>=5 && dev(a.camera_cm,b.camera_cm)>=5,
        a.station+' и '+b.station+'. Точки повторяются или расположены ближе 5 см.');
    }
    const model=solve(tune);
    for(const sigma of [model.spread_body_cm,model.spread_camera_cm]) {
      need(sigma[0]>=25 && sigma[1]>=10 && sigma[2]>=3,
        'Слишком мало разброса. Измените расстояние, сторону и высоту точек tune.');
    }
    need(!model.reflected,'Зеркальные координаты. Проверьте знаки «влево» и «вверх».');
    need(Math.abs(model.scale_ratio-1)<=.05,'Масштаб отличается более чем на 5%. Проверьте см и размер AprilTag.');
    const [x,y,z]=model.translation_cm;
    need(Math.abs(x)<100 && Math.abs(y)<100 && z>0 && z<100,'Получено невозможное крепление. Проверьте начало координат.');
    need(Math.abs(model.angles_deg[1])<85,'Камера близка к вертикали. Не удаётся надёжно разделить поворот и крен.');
    const testXYZ=test.map(r=>r.body_cm),mid=mean(testXYZ);
    const sigma=spread(testXYZ.map(p=>sub(p,mid)));
    need(sigma[0]>=20 && sigma[1]>=8 && sigma[2]>=2,
      'Контрольные точки должны проверять разные расстояния, стороны и высоты.');
    const fit=quality(model,tune),validation=quality(model,test);
    const influence=sensitivity(model,tune);
    const warnings=[];
    if(fit.rms_cm>2 || fit.max_cm>4) warnings.push('В первой серии есть большие ошибки. Перепроверьте исходные замеры.');
    if(validation.rms_cm>3 || validation.max_cm>5 || norm(validation.bias_cm)>2)
      warnings.push('Ошибка на независимой серии выше допуска этой проверки. Не используйте результат.');
    if(influence.some(t=>t.translation_change_cm>2 || t.rotation_change_deg>1 || t.left_out_error_cm>5))
      warnings.push('Одна из точек сильно меняет решение. Нужны дополнительные положения.');
    return {model,tune:fit,test:validation,influence,warnings};
  }

  function estimate(tuneText,testText,sheet) {
    const logs={tune:trace.parse(tuneText),test:trace.parse(testText)};
    for(const [key,log] of Object.entries(logs)) {
      need(log.h.mode==='APRILTAG' && !log.warnings.length,
        key+'. Нужен полностью записанный TagCheck с END без ошибок и потерь.');
    }
    const a=logs.tune.h,b=logs.test.h;
    need(a.run!==b.run,'Нужны два независимых запуска с разными кодами.');
    need(a.source===b.source && a.slot===b.slot && a.hz===b.hz && a.ttl===b.ttl,
      'Источник, слот и настройки чтения должны совпадать.');
    const stations=read(logs,sheet);
    const training=collect(logs.tune,stations.tune);
    const testing=collect(logs.test,stations.test);
    const fit=assess(training,testing);
    return {version:1,kind:'OFFLINE_STICKER_CHECK',source:a.source,tune_run:a.run,test_run:b.run,slot:a.slot,
      axes:{camera_cm:['right','down','forward'],body_cm:['forward','left','up'],
        angles_deg:['yaw_left','pitch_down','roll_forward']},...fit,
      status:fit.warnings.length?'REPEAT':a.source==='SYNTHETIC'?'EXAMPLE_ONLY':'REVIEW_WITH_MENTOR'};
  }
  T.mount={estimate,header,maxBytes,read,solve,assess,project};
})();
