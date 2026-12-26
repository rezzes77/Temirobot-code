/* Offline validation of compact numeric reports from tools/vision/lens_lab.py. */
(() => {
  'use strict';
  const T=window.Temi,MAX=128*1024;
  const notes={
    fit:'Большая ошибка на кадрах подбора. Проверьте плоскость листа и резкость.',
    geometry:'Добавьте наклоны доски в обе стороны по двум осям.',
    coverage:'Снимите центр и края на обеих сериях, заполните пустые области.',
    rejected:'Повторите съёмку. Не все кадры содержат достаточно распознаваемых углов.',
    inverse:'Расчёт лучей отказал. Проверьте разрешение, поле зрения и размеры печати.',
    holdout:'Контрольные точки плохо согласуются с расчётом. Проверьте положение и масштаб мишени.',
    spread:'Углы сильно зависят от выбранных кадров. Нужна более разнообразная серия.'
  };
  const array=(x,n)=>Array.isArray(x)&&x.length===n;
  const pos=(x,top=1e6)=>Number.isFinite(x)&&x>=0&&x<=top;
  const int=(x,lo,hi)=>Number.isInteger(x)&&x>=lo&&x<=hi;
  const ok=(condition,issue='Проверьте формат числового отчёта об объективе.')=>{if(!condition) throw Error(issue);};
  const close=(x,y)=>Math.abs(x-y)<=1e-7*Math.max(1,Math.abs(y));
  function stats(s,n) {
    ok(s && int(s.n,1,3840) && s.n===n);
    ok([s.rms,s.median,s.p95,s.worst].every(x=>pos(x)) && s.median<=s.p95 && s.p95<=s.worst && s.rms<=s.worst+1e-6);
  }
  function coverage(c,n) {
    ok(c && array(c.cells,12) && c.cells.every(x=>int(x,0,n*60)) && pos(c.fraction,1)
      && array(c.centerSpan,2) && c.centerSpan.every(x=>pos(x,1)));
    const count=c.cells.reduce((x,y)=>x+y,0);
    ok(int(count,n*20,n*60));return count;
  }
  function holdout(h,count,n) {
    ok(h && array(h.views,count));
    const ids=new Set();
    for(const v of h.views) {
      ok(v && typeof v.view==='string' && /^test-(?:0[1-9]|[1-5]\d|6[0-4])$/.test(v.view) && !ids.has(v.view));
      ids.add(v.view);
      ok(v.pixels && int(v.pixels.n,20,60));
      stats(v.pixels,v.pixels.n); stats(v.rayDeg,v.pixels.n);
    }
    ok(n===h.views.reduce((a,v)=>a+v.pixels.n,0));
    for(const name of ['pixels','rayDeg']) {
      stats(h[name],n);
      const rows=h.views.map(r=>r[name]);
      const ms=rows.reduce((a,v)=>a+v.n*v.rms*v.rms,0)/n;
      ok(close(ms,h[name].rms*h[name].rms) && close(Math.max(...rows.map(v=>v.worst)),h[name].worst));
    }
  }
  function validate(raw) {
    ok(typeof raw==='string' && raw.length>1 && raw.length<=MAX,'Нужен один JSON до 128 КиБ.');
    let d;
    try { d=JSON.parse(raw); } catch { throw Error('Не удалось прочитать JSON. Запустите lens_lab.py заново.'); }
    ok(d && d.format==='Temirobot lens 1' && ['DEMO','LOCAL'].includes(d.source),
      'Ожидается отчёт lens_lab.py, версия 1.');
    ok(array(d.size,2) && [320,640,960,1280].includes(d.size[0]) && d.size[1]===d.size[0]*.75);
    const scale=d.size[0]/640;
    ok(int(d.tuneViews,16,64) && int(d.testViews,6,64));
    ok(array(d.board,5) && d.board.every(Number.isFinite));
    const [nx,ny,w,h,m]=d.board,cell=(w/11+h/7)/2;
    ok(nx===11 && ny===7 && Math.abs(w/11/(h/7)-1)<=.01 && w/11>=10 && w/11<=35
        && h/7>=10 && h/7<=35 && Math.abs(m/cell-14/22)<=.014);
    ok(Array.isArray(d.rejected) && d.rejected.every(x=>typeof x==='string' && /^(tune|test)-(?:0[1-9]|[1-5]\d|6[0-4])$/.test(x))
       && new Set(d.rejected).size===d.rejected.length);
    const discarded=d.rejected.filter(x=>x.startsWith('test-')).length;
    ok(d.testViews+discarded<=64 && d.tuneViews+d.rejected.length-discarded<=64);
    ok(pos(d.fitRmsPx) && array(d.normalSpan,2) && d.normalSpan.every(x=>pos(x,2)));
    for(const lens of [d.reference,d.candidate]) {
      ok(array(lens,11)&&lens[0]===d.size[0]&&lens[1]===d.size[1]&&lens.every(Number.isFinite));
    }
    const flags=[];
    coverage(d.tuneCoverage,d.tuneViews);
    const n=coverage(d.testCoverage,d.testViews);
    holdout(d.referenceTest,d.testViews,n);
    ok(d.referenceTest.views.every(v=>!d.rejected.includes(v.view)&&+v.view.slice(5)<=d.testViews+discarded));
    if(d.fitRmsPx>.55*scale) flags.push('fit');
    if(Math.min(...d.normalSpan)<.35) flags.push('geometry');
    if (Math.min(...d.tuneCoverage.cells)<8 || Math.min(...d.testCoverage.cells)<3 ||
        d.tuneCoverage.fraction<.60 || d.testCoverage.fraction<.38 || Math.min(...d.tuneCoverage.centerSpan)<.30) flags.push('coverage');
    if(d.rejected.length) flags.push('rejected');
    const inv=d.inverse;
    ok(inv && typeof inv.valid==='boolean' && typeof inv.bounded==='boolean'
      && inv.points===(inv.bounded?3185:0) && int(inv.failed,0,inv.points));
    if(inv.valid) {
      ok(inv.bounded && !inv.failed);
      const [width,height,fx,fy,cx,cy,k1,k2,p1,p2,k3]=d.candidate;
      ok(fx>width*.1&&fx<width*8&&fy>height*.1&&fy<height*8&&cx>=0&&cx<width&&cy>=0&&cy<height
         && Math.max(Math.abs(k1),Math.abs(k2),Math.abs(k3))<=4 && Math.max(Math.abs(p1),Math.abs(p2))<=.25);
      holdout(d.candidateTest,d.testViews,n);
      const test=d.candidateTest;
      ok(test.views.every((v,i)=>v.view===d.referenceTest.views[i].view&&v.pixels.n===d.referenceTest.views[i].pixels.n));
      if(test.pixels.p95>.95*scale||test.views.some(v=>v.pixels.p95>1.5*scale)) flags.push('holdout');
      const shift=d.shift;
      ok(shift && array(shift.grid,2) && shift.grid[0]===9 && shift.grid[1]===7 && array(shift.samples,63));
      ok(shift.samples.every(v=>array(v,2)&&v.every(x=>Number.isFinite(x)&&Math.abs(x)<=180)));
      stats(shift.normDeg,63);
      const norms=shift.samples.map(v=>Math.hypot(...v)).sort((a,b)=>a-b);
      ok(close(norms[62],shift.normDeg.worst) && close(norms[31],shift.normDeg.median)
        && close(.1*norms[58]+.9*norms[59],shift.normDeg.p95));
      ok(array(d.foldP95Deg,4)&&d.foldP95Deg.every(v=>v===null||pos(v,255)));
      if(d.foldP95Deg.some(x=>x===null||x>.35)) flags.push('spread');
    } else {
      ok(d.candidateTest===null && d.shift===null && d.foldP95Deg===null);
      flags.push('inverse');
    }
    ok(array(d.reasons,flags.length)&&flags.every(x=>d.reasons.includes(x)));
    ok(d.verdict===(d.source==='DEMO'?'EXAMPLE_ONLY':flags.length?'REPEAT':'REVIEW_WITH_MENTOR'));
    return d;
  }
  T.lens={validate,notes,MAX};
})();
