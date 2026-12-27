/* Optional end-to-end run. See docs/SIMULATION.md. Uses new throwaway downloads and only synthetic fixtures. */
'use strict';
const fs=require('node:fs');
const path=require('node:path');
const assert=require('node:assert/strict');
const {execFileSync}=require('node:child_process');
const exercise=require('./browser.cjs');

exercise(async({page,temp,base,file,root})=>{
  const at=css=>page.locator(css);
  const click=css=>at(css).first().click();
  const text=css=>at(css).first().innerText();
  const choose=(css,value)=>at(css).selectOption(value);
  const input=(css,str)=>at(css).fill(String(str));
  const shown=async css=>at(css).first().waitFor({state:'visible'});
  const gone=async css=>at(css).first().waitFor({state:'hidden'});
  const has=async(css,re)=>assert.match(await text(css),re);
  const changed=async (id,pattern)=>page.waitForFunction(([id,pat])=>new RegExp(pat).test(document.getElementById(id).textContent),[id,pattern]);
  const selectRange=(css,num)=>at(css).evaluate((el,n)=>{el.value=n;el.dispatchEvent(new Event('input',{bubbles:true}));},num);
  const asset=(name,data,mimeType='application/json')=>({name,mimeType,buffer:Buffer.from(data)});
  async function download(css,name) {
    const [dl]=await Promise.all([page.waitForEvent('download'),click(css)]);
    const target=path.join(temp,name);
    await dl.saveAs(target);
    return fs.readFileSync(target,'utf8');
  }
  const tab=async id=>{
    if(await at('#menu').isVisible()) await click('#menu');
    await click('#pages [href="#'+id+'"]');await shown('#'+id);
    assert.equal(await at('#pages [aria-current="page"]').getAttribute('href'),'#'+id);
  };
  const verifyGame=async()=>{
    await page.waitForFunction(()=>!document.getElementById('run').disabled &&
      (!document.getElementById('scenario-msg').hidden||!document.getElementById('play').disabled));
    assert.equal(await at('#scenario-msg').textContent(),'');
    assert.equal(await at('#play').isEnabled(),true);
  };
  let layoutChecks=0;
  const sheet=async()=>{
    layoutChecks++;
    await page.evaluate(()=>new Promise(ok=>requestAnimationFrame(()=>requestAnimationFrame(ok))));
    const faults=await page.evaluate(()=>{
      const errors=[];
      const inside=document.querySelector('.view:not([hidden])');
      if(!inside || document.documentElement.scrollWidth>innerWidth+1) errors.push('viewport overflow');
      for(const a of document.querySelectorAll('.view:not([hidden]) *, header *')) {
        if(!a.getClientRects().length) continue;
        if(a.clientWidth>0 && a.scrollWidth>a.clientWidth+3 && getComputedStyle(a).overflowX==='visible' &&
           !a.classList.contains('sr')) errors.push([a.tagName,a.id,a.className,a.scrollWidth,a.clientWidth].join('/'));
      }
      return errors;
    });
    assert.deepEqual(faults,[],'Layout at '+page.url()+' '+JSON.stringify(page.viewportSize())+' '+faults);
  };

  await page.goto(base+'#runs');
  await shown('#run-metric');
  await click('#help');
  for(const [button,pdf] of [['#paper-crew','T5_FIELD_RU.pdf'],['#paper-board','CHARUCO_A4.pdf']]) {
    await download(button,pdf);
    assert.deepEqual(fs.readFileSync(path.join(temp,pdf)),fs.readFileSync(path.join(root,'docs',pdf)));
  }
  await page.keyboard.press('Escape');await gone('#dialog');
  console.log('Training PDFs from JAR identical to both original files');
  await choose('#run-mode','fault');await choose('#run-bucket','SCALE');
  await choose('#run-metric','verified');
  await has('.bar-profile b',/^0[,.]0%/);
  await click('.bar-profile');
  await has('#dialog-body',/Ошибка одометрии/);
  await click('#dialog-body .primary');await shown('#match');await verifyGame();
  assert.equal(await at('#failure').inputValue(),'SCALE');
  await has('#board-alert',/Ошибка одометрии/);
  await click('#examples');
  assert.equal(await at('#dialog-body .example').count(),29);
  await at('#dialog-body .example').nth(1).click();
  await verifyGame();
  assert.equal(await at('#failure').inputValue(),'NONE');
  await click('#play');
  await page.waitForFunction(()=>Number(document.querySelector('#timeline').value)>150);
  await click('#play');const tick=Number(await at('#timeline').inputValue());
  await page.keyboard.press('Shift+ArrowRight');
  assert.ok(Math.abs(Number(await at('#timeline').inputValue())-tick-200)<=100);
  await click('#rewind');await has('#clock',/^0:30.0$/);
  await click('[data-at="30000"]');await has('#phase',/^Переход$/);await has('#clock',/^0:08.0$/);
  await click('[data-at="38000"]');await has('#phase',/^TeleOp$/);await has('#clock',/^2:00.0$/);
  await click('[data-at="98000"]');await has('#clock',/^1:00.0$/);
  await click('[data-at="end"]');await has('#phase',/^Итог$/);
  await has('#red-score',/^125$/);await has('#blue-score',/^119$/);
  await click('#points-blue');await has('#dialog-body',/RP/);await has('#dialog-body',/GARDEN/);
  await click('#dialog-body .btn');await has('#dialog-title',/56/);
  assert.deepEqual(await at('#dialog-body .table').first().locator('tbody tr:last-child td').allTextContents(),['40','8','8','56']);
  await click('#dialog-body .btn');await has('#dialog-title',/Разбор счёта/);
  await click('#dialog-body .primary');await shown('#sc-review');
  await has('#sc-total-0',/^125$/);await has('#sc-total-1',/^119$/);
  await has('#sc-status',/повтора/);
  const copied=JSON.parse(await download('#sc-save','score-replay.json'));
  assert.equal(copied.format,'TEMIROBOT_SCORE_1');
  assert.deepEqual(copied.trial,copied.base);assert.ok(copied.seed>0);
  assert.equal(await at('#pages [aria-current=page]').getAttribute('href'),'#season');
  await click('#sc-example');await has('#sc-total-0',/^80$/);await has('#sc-total-1',/^82$/);
  await has('#sc-rp-0',/^0 RP$/);await has('#sc-rp-1',/^3 RP$/);
  const scRows=at('#sc-review tbody tr');
  assert.deepEqual(await scRows.filter({hasText:'SWARM'}).locator('td').allTextContents(),['11 / 16','13 / 16']);
  await click('#sc-telePark-0-plus');await has('#sc-total-0',/^85$/);await has('#sc-rp-0',/^4 RP$/);
  assert.deepEqual(await scRows.filter({hasText:'SWARM'}).locator('td').allTextContents(),['16 / 16 +1','13 / 16']);
  await click('#sc-telePark-0-plus');await has('#sc-total-0',/^85$/);
  await click('#sc-minor-0-plus');await has('#sc-total-1',/^87$/);await has('#sc-rp-0',/^1 RP$/);
  await click('#sc-minor-0-minus');await click('#sc-add-R-0');await has('#sc-total-0',/^93$/);await has('#sc-total-1',/^76$/);
  await has('#sc-owner-0',/Красные \+8 за владение/);
  await click('#sc-pop-0');await has('#sc-total-0',/^85$/);
  await input('#sc-balls-1','p p x');await has('#sc-error',/латинские/);await gone('#sc-review');
  assert.ok(await at('#sc-save').isDisabled());
  await input('#sc-balls-1','p p r');await has('#sc-total-0',/^96$/);
  await input('#sc-balls-1','');await shown('#sc-review');
  await input('#sc-garden-1',56);await has('#sc-error',/56/);await input('#sc-garden-1',1);
  await input('#sc-leave-0',3);await has('#sc-error',/до 2/);await input('#sc-leave-0',2);
  await click('#sc-rules summary');await input('#sc-limit-2',2);await has('#sc-error',/ниже/);
  await click('#sc-standard');await has('#sc-rp-0',/^4 RP$/);await input('#sc-limit-0',17);await has('#sc-rp-0',/^3 RP$/);
  await choose('#sc-kind','PLAYOFF');await gone('#sc-rp-0');await gone('#sc-rules');
  await choose('#sc-kind','QUALIFICATION');await has('#sc-rp-0',/^3 RP$/);
  await click('#sc-standard');await click('#sc-rules summary');
  await click('#sc-restore');await click('#dialog-close');await has('#sc-total-0',/^85$/);
  const changedScore=JSON.parse(await download('#sc-save','score-variant.json'));
  assert.equal(changedScore.trial.sides[0].telePark,2);assert.equal(changedScore.base.sides[0].telePark,1);
  await click('#sc-restore');await click('#dialog .primary');await has('#sc-total-0',/^80$/);
  await click('#sc-clear');await has('#dialog-title',/Заменить/);await click('#dialog .primary');
  await choose('#sc-kind','PLAYOFF');await has('#sc-lead',/дополнительный матч/);
  await at('#sc-file').setInputFiles(path.join(temp,'score-variant.json'));await click('#dialog .primary');await has('#sc-total-0',/^85$/);
  await at('#sc-file').setInputFiles(asset('corrupt.json','{}'));await changed('sc-file-error','TEMIROBOT_SCORE');
  await has('#sc-total-0',/^85$/);
  await click('#sc-set-base');await click('#dialog .primary');await click('#sc-telePark-0-minus');
  await click('#sc-restore');await click('#dialog .primary');await has('#sc-total-0',/^85$/);
  await click('#sc-example');await click('#dialog .primary');
  await tab('match');await has('#red-score',/^125$/);await has('#blue-score',/^119$/);
  console.log('After-match score, transfer, RP, FLOWER order, limits, playoffs, import and recovery PASS');
  await click('#layers');await at('#line-est').uncheck();await at('#line-tags').uncheck();
  await page.keyboard.press('Escape');await gone('#layer-box');
  await click('#enlarge');await shown('body.expanded');
  assert.equal(await page.evaluate(()=>document.querySelector('.controls').inert),true);
  await page.keyboard.press('Escape');await gone('body.expanded');
  await click('#all-events');await click('button[data-value="alerts"]');
  await click('button[data-value="all"]');assert.ok(await at('#dialog .event').count()>50);
  await click('#dialog .event');await gone('#dialog');await has('#elapsed',/^0:00.0$/);
  await click('#help');await has('#dialog-body',/Пробел/);await click('#dialog-close');
  console.log('Transport, deep link, events, layers, score PASS');

  await at('input[name=side][value=BLUE] + span').click();
  await at('input[name=profile][value=NAVIGATION] + span').click();
  await choose('select[name=kind]','PLAYOFF');await choose('#condition','SLICK');await choose('#failure','CAMERA');
  await input('#seed',0);await click('#run');
  assert.equal(await at('#seed').evaluate(el=>el.checkValidity()),false);
  await input('#seed',984155731);
  await click('#run');await verifyGame();
  await has('#robot-tag',/^B1/);
  await selectRange('#timeline',1200);await has('#frame-mode',/Связи нет/);
  await click('#inspect-lens');await has('#dialog-body',/Предыдущие цели/);await click('#dialog-close');
  const raw=await download('#save-json','game.json');
  const match=JSON.parse(raw);
  assert.equal(match.seed,984155731);assert.equal(match.kind,'PLAYOFF');
  assert.equal(match.profile,'NAVIGATION');assert.equal(match.side,'BLUE');
  assert.equal(match.variant,'SLICK');assert.equal(match.fault,'CAMERA');assert.deepEqual(match.result.rp,[-1,-1]);
  await click('#dice');assert.notEqual(await at('#seed').inputValue(),String(match.seed));
  await at('#json-file').setInputFiles(path.join(temp,'game.json'));
  await changed('robot-tag','JSON');await verifyGame();
  await click('[data-at="end"]');
  await has('#red-score',new RegExp('^'+match.frames.at(-1)[3][0][0]+'$'));
  await click('#score-open');await has('#dialog-body',/плей-офф/);await click('#dialog-close');
  const invalid=structuredClone(match);invalid.frames[150][1][2][10]=1;
  for(const bad of ['{','{}',JSON.stringify(invalid)]) {
    await at('#json-file').setInputFiles(asset('invalid.json',bad));
    await shown('#scenario-msg');
    await has('#robot-tag',/JSON/);
    await at('#json-file').setInputFiles(path.join(temp,'game.json'));await gone('#scenario-msg');
  }
  const batch=await page.evaluate(async()=>{
    const Q=Temi.replay;
    let plots=0;
    const cases=[];
    for(const a of TEMIROBOT_EXAMPLES) {
      const expected=await Q.example(a.slice(0,6));
      const actual=await (await fetch('/api/run/'+Temi.key(a))).json();
      if(JSON.stringify(actual)!==JSON.stringify(expected)) throw Error('Wrong Java match '+Temi.key(a));
      const g=Q.validate(expected);
      for(const at of [0,1,12,147,151,189,190,401,489,490,510,789,790,g.frames.length-1]) {
        Temi.draw.field(g,at,.5,{plan:true,eye:true,trace:true,tags:true,estimate:true});
        Temi.draw.camera(g,at);plots++;
      }
      cases.push(a[6]);
    }
    return {plots,count:cases.length};
  });
  assert.equal(batch.count,29);assert.equal(batch.plots,406);
  console.log('JAR and static replays identical',batch.count,'field/camera redraws',batch.plots);

  await tab('runs');
  let groups=0;
  for(const mode of ['base','variant','fault']) {
    await choose('#run-mode',mode);
    for(const k of await at('#run-bucket option').evaluateAll(list=>list.map(x=>x.value))) {
      await choose('#run-bucket',k);groups++;
      assert.equal(await at('#run-summary tbody tr').count(),4);
    }
  }
  assert.equal(groups,24);
  await has('#ref-results .callout',/247 из 29.618.*553 из 600/);
  for(const phase of ['QUALIFICATION','PLAYOFF']) {
    await choose('#ref-kind',phase);
    for(const area of ['all','KZ']) {
      await choose('#ref-source',area);
      for(const mode of ['BASE','HIVE_ONLY','DRIVE_ONLY']) {
        await choose('#ref-mode',mode);
        for(const profile of ['CONSERVATIVE','BALANCED','NAVIGATION','PARKING']) {
          await choose('#ref-auto',profile);
          assert.doesNotMatch(await text('#ref-results'),/undefined|NaN/);
          if(mode==='HIVE_ONLY') await has('#ref-results .callout',/и в 0 из 600/);
        }
      }
    }
  }
  console.log('Season vs simulation, 48 comparisons PASS');
  for(const m of await at('#run-metric option').evaluateAll(list=>list.map(x=>x.value))) {
    await choose('#run-metric',m);
    assert.equal(await at('.bar-profile').count(),4);
    assert.doesNotMatch(await text('#run-plots'),/undefined|NaN/);
  }
  await tab('season');
  for(const zone of ['all','KZ','KZAKQ1','KZSEQ1','UZ']) {
    await choose('#season-list',zone);
    for(const k of ['qual','playoff']) {
      await choose('#season-stage',k);
      if(zone==='KZAKQ1') await has('#season-size',k==='qual'?/37$/:/10$/);
      await at('.histogram button').last().focus();await has('.hist-readout',/300 и выше/);
      assert.doesNotMatch(await text('#season-out'),/undefined|NaN/);
      await click('#season-out .link');await has('#dialog-body',/p50/);await click('#dialog-close');
    }
  }
  await click('#to-scout');await shown('#ro-copy');await has('#ro-identity',/KZAKQ1.*Матчей 47/);
  assert.equal(await at('#ro-event option').count(),624);
  assert.equal(await at('#ro-a').inputValue(),'23088');assert.equal(await at('#ro-b').inputValue(),'39033');
  await has('#ro-stats',/3 \/ 5/);await has('#ro-links',/В паре 1 · соперники 0/);
  for(const [filter,n] of [['all',37],['a',5],['b',5],['flagged',4],['versus',0],['pair',1]]) {
    await choose('#ro-filter',filter);
    assert.equal(await at('#ro-list button').count(),n);
    if(filter==='flagged')await has('#ro-detail',/Матч исключён/);
    if(!n) {await gone('#ro-copy');await has('#ro-detail',/нет матчей/);}
  }
  await has('#ro-detail',/KZAKQ1 · Q1/);
  const plan=await download('#ro-export','plan.txt');
  assert.match(plan,/№ 23088 · матчей для сравнения 3 из 5/);
  assert.match(plan,/KZAKQ1\/qualifications\/1/);assert.match(plan,/Синие · 53/);
  await click('#ro-copy');await shown('#score');await has('#sc-status',/Копия · KZAKQ1 Q1/);
  await has('#sc-total-0',/^25$/);await has('#sc-total-1',/^53$/);
  await click('#sc-telePark-0-plus');await has('#sc-total-0',/^30$/);
  await tab('season');await click('#to-scout');await has('#ro-list',/25 : 53/);
  await click('#ro-copy');await has('#dialog-title',/Заменить/);await click('#dialog-close');await shown('#scout');
  await click('#ro-copy');await click('#dialog .primary');await has('#sc-total-0',/^25$/);
  await click('#sc-example');await has('#sc-total-0',/^80$/);
  await tab('season');await click('#to-scout');
  await choose('#ro-filter','all');await choose('#ro-stage','P');
  assert.equal(await at('#ro-list button').count(),10);
  await at('#ro-list button').last().click();await has('#ro-detail',/KZAKQ1 · P10/);
  assert.match(await at('#ro-detail a').getAttribute('href'),/playoff\/10\/1$/);
  await click('#ro-detail .ro-team button');await has('#ro-links',/В паре [1-9]/);
  await input('#ro-query','KZASN2');await click('#ro-find');await shown('#ro-error');await gone('#ro-display');
  await choose('#ro-set','extra');await shown('#ro-copy');await has('#ro-identity',/KZASN2/);
  await choose('#ro-stage','P');await has('#ro-detail',/KZASN2 · F1/);
  assert.equal(await at('#ro-list button').count(),2);
  await choose('#ro-set','main');await shown('#ro-error');await gone('#ro-copy');
  await input('#ro-query','#23088');await click('#ro-find');await shown('#ro-copy');
  await choose('#ro-event','KZAKQ1');await shown('#ro-copy');await has('#ro-identity',/KZAKQ1/);
  await choose('#ro-stage','Q');assert.equal(await at('#ro-a').inputValue(),'23088');
  await choose('#ro-b','23088');assert.notEqual(await at('#ro-a').inputValue(),'23088');
  await input('#ro-query','');await click('#ro-find');await shown('#ro-copy');await has('#ro-shown',/37/);
  console.log('Offline team search, partner filters, plan, score copy, finals and changed source PASS');
  await tab('navigation');await click('#nav-play');
  await page.waitForFunction(()=>+document.getElementById('nav-slider').value>207);
  await selectRange('#nav-slider',0);
  await has('#nav-time',/^0:00.0$/);await has('#nav-diff-2',/^0,00/);
  for(const check of await at('.nav-options input').all()) await check.uncheck();
  await click('#navigation .actions button');
  assert.equal(await at('#floor-test').inputValue(),'d90');
  const floor=JSON.parse(fs.readFileSync(path.join(root,'data/vision/floor_benchmark.json'),'utf8'));
  assert.deepEqual(await page.evaluate(()=>window.TEMIROBOT_FLOOR),floor);
  for(const [key,d] of Object.entries(floor.runs)) {
    await choose('#floor-test',key);
    assert.equal(await at('#floor-result .component').count(),d.measured?3:0);
    if(d.measured) {
      const value=await text('#floor-result .component:nth-of-type(2) b');
      assert.ok(Math.abs(Number(value.replace(',','.'))-d.compensatedCm.rms)<.0051);
    } else await has('#floor-result',/Нет координат/);
  }
  await choose('#floor-test','d90');
  console.log('Paired LLResult floor delay, TTL and missing calibration PASS');
  await tab('log');
  console.log('Study groups',groups,'season filters 10, trajectory controls PASS');

  const demo=path.join(root,'data/demo');
  await click('#to-wheel-log');await shown('#wh-detail');await has('#wh-result',/17,425/);
  await has('#wh-result',/37,59/);await has('#wh-source',/синтетика/);
  await has('#wh-n',/14 из 19/);await has('#wh-ticks',/−|-/);
  const wheelFiles=['tune','tune-reference','test','test-reference'].map(key=>path.join(demo,'wheels-'+key+'.csv'));
  const wheelReport=JSON.parse(await download('#wh-json','wheel-result.json'));
  const wheelCli=execFileSync(process.execPath,[path.join(root,'tools/bench_wheels.cjs'),...wheelFiles],
    {encoding:'utf8',stdio:['ignore','pipe','pipe']});
  assert.deepEqual(JSON.parse(wheelCli),wheelReport);
  await click('#wh-pick1');await has('#wh-n',/2 из 19/);await has('#wh-ticks',/450/);
  await choose('#wh-kind1','BL');await has('#wh-quality',/вне пробы/);await gone('#wh-result');
  await click('#wh-apply');await has('#wh-verdict',/повтор/);await has('#wh-issues',/FL/);
  await click('#wh-demo');await shown('#dialog-title');await click('#dialog .primary');await gone('#dialog-title');
  await at('#wh-new-files').setInputFiles(wheelFiles.slice(0,2));
  await changed('wh-verdict','ещё измерения');
  await at('#wh-more-files').setInputFiles(wheelFiles.slice(2).reverse());
  await changed('wh-verdict','Учебный пример');await has('#wh-n',/из 8/);
  await input('#wh-val0','140,0');await has('#wh-dirty',/Сохраните/);
  assert.ok(await at('#wh-json').isDisabled());
  await click('#wh-apply');await has('#wh-verdict',/повтор/);
  const wrongRef=JSON.parse(await download('#wh-json','wheels-incorrect.json'));
  assert.equal(wrongRef.model.shared_ticks_cm,wheelReport.model.shared_ticks_cm);
  assert.ok(wrongRef.model.control_line.shared_error_cm.maxAbs>50);
  await input('#wh-val0','85');
  assert.equal((await download('#wh-csv','wheels-test-edited.csv')).replaceAll('\r\n','\n'),fs.readFileSync(wheelFiles[3],'utf8'));
  await at('#wh-new-files').setInputFiles(wheelFiles[3]);await changed('wh-alert','ведомост|Ведомост');
  await click('#wh-demo');await has('#wh-verdict',/Учебный/);
  await tab('log');
  console.log('WheelCheck PASS import and merge, reference edits, crossed encoder, held-out validation and CLI parity');
  await click('#to-wiring');await shown('#cfg-pin-GATE');
  assert.equal(await at('#cfg-download').isEnabled(),false);
  await click('#cfg-demo');await has('#cfg-pin-FR',/AmirRight/);
  await has('#cfg-pin-INTAKE',/Core Hex/);assert.equal(await at('.cfg-hub').count(),2);
  await click('#cfg-fault');await has('#cfg-issues',/AmirRight, и frontRight/);
  assert.equal(await at('.cfg-port.problem').filter({hasText:'!FR'}).count(),2);
  await has('#cfg-pin-GATE',/Непрерывное вращение/);
  const cfg='<?xml version="1.0" encoding="utf-8" standalone="yes"?>\n'+
    '<Robot type="FirstInspires-FTC"><!-- Test only --><LynxUsbDevice name="Private" serialNumber="secret-example" parentModuleAddress="173">'+
    '<LynxModule name="Private Hub" port="173"><Motor name="frontRight" port="0"/><Servo name="servo" port="0"/>'+
    '<LynxEmbeddedIMU name="imu" port="0" bus="0"/></LynxModule></LynxUsbDevice>'+
    '<EthernetDevice name="limelight" ipAddress="172.29.11.1" serialNumber="second-example"/></Robot>';
  const sendXml=async raw=>at('#cfg-input').setInputFiles(asset('test.xml',raw,'application/xml'));
  await sendXml(cfg);await changed('cfg-source','Файл команды');
  await has('#cfg-pin-FR',/frontRight/);await has('#cfg-pin-LL',/Ethernet/);
  assert.equal(await at('.cfg-port.assigned').count(),2);
  const txt=await download('#cfg-download','hardware-check.txt');
  assert.match(txt,/H1 · M0/);assert.match(txt,/frontRight/);assert.match(txt,/H1 · S0/);
  for(const visible of [txt,await text('#wiring')]) assert.doesNotMatch(visible,/Private|secret-example|second-example|172\.29\.11/);
  for(const broken of ['<OTHER/>','<Robot><broken>','<!DOCTYPE Robot><Robot/>',
    '<?xml-stylesheet type="text/xsl"?><Robot/>','<Robot type="bad"/>',' '.repeat(131073)]) {
    await click('#cfg-demo');await gone('#cfg-error');await sendXml(broken);await shown('#cfg-error');
    assert.equal(await at('#cfg-download').isEnabled(),false);
    assert.equal(await at('.cfg-hub').count(),0);
  }
  await click('#cfg-demo');await click('#cfg-clear');await has('#cfg-source',/Только имена/);
  await click('#wiring a');await shown('#log-summary');
  console.log('FTC XML checklist PASS import, name/alias conflict, passive port map, rejected files and anonymous TXT');
  await has('#log-summary',/86/);await has('#log-info',/Синтетический/);
  await at('#log-file').setInputFiles(path.join(demo,'duo.csv'));
  await changed('log-info','Локальный файл');await click('#log-filter');
  await at('#log-events button').last().click();await has('#log-sample',/DUO_PAD_LOST/);
  await has('#log-vector',/Без допуска/);
  for(const channel of await at('#log-channel option').evaluateAll(list=>list.map(k=>k.value))) {
    await choose('#log-channel',channel);await click('#log-plot');
    assert.doesNotMatch(await text('#log-legend'),/undefined|NaN/);
  }
  await choose('#log-speed','16');await click('#log-play');
  await changed('log-now','0:06.700');
  await at('#log-file').setInputFiles(asset('bad.csv','bad','text/csv'));
  await shown('#log-error');await has('#log-info',/duo.csv/);
  await at('#log-file').setInputFiles(path.join(demo,'robot.csv'));
  await gone('#log-error');assert.equal(await at('#log-run option').count(),8);
  await choose('#log-run','D007');await has('#log-sample',/JAM/);await gone('#log-vector');
  await has('#log-summary',/Старый формат/);assert.equal(await at('#log-play').isEnabled(),false);
  const duo=fs.readFileSync(path.join(demo,'duo.csv'),'utf8').trim().split('\n');
  for(const [code,why] of [['LEASE_101_90_4',/Возраст 101 мс при лимите 90 мс.*такте · 4/],
      ['CLOCK_-1_90_0',/Часы показали/],['LIVE_1',/Проверьте STOP/],['VETO_0',/во время записи/]]) {
    const trace=duo.join('\n').replaceAll('DUO_PAD_LOST','STALE_OR_STOP')
      .replace('HALT_DUO_NONE','HALT_DUO_NONE_CUT_'+code);
    await at('#log-file').setInputFiles(asset(code+'.csv',trace,'text/csv'));await changed('log-info',code);
    await at('#log-events button').last().click();await has('#log-sample',why);
    await at('#log-events button').filter({hasText:'HALT_DUO'}).click();await has('#log-sample',why);
  }
  await at('#log-file').setInputFiles(asset('short.csv',duo.slice(0,-1).join('\n'),'text/csv'));
  await changed('log-summary','нет CLOSED');
  duo[duo.length-1]=duo.at(-1).replace(/,0,0$/,',1,0');
  await at('#log-file').setInputFiles(asset('failed.csv',duo.join('\n'),'text/csv'));
  await changed('log-summary','ошибки записи нуля');
  await at('#log-file').setInputFiles(path.join(demo,'health.csv'));
  await changed('log-summary','801');await has('#log-summary',/160/);
  for(const metric of ['cadence','work','cpu','heap','hz','faults','packets']) {
    await choose('#log-channel',metric);await click('#log-plot');
    await has('#log-sample',/Тактов с начала/);
    assert.doesNotMatch(await text('#log-legend'),/undefined|NaN|—/);
  }
  await choose('#log-channel','cadence');
  await click('#log-filter');await at('#log-events button').last().click();
  await has('#log-sample',/DEADLINE_OR_GAP/);

  await click('#to-optics'); await shown('#eye-view');
  await has('#eye-run',/SIM_COLORS/); await has('#eye-summary',/13,6/);
  await click('#eye-lens');await shown('#ls-map');
  await has('#ls-source',/Учебная/);await has('#ls-body',/0,485/);
  await choose('#ls-set','tune');await has('#ls-coverage',/75,8/);
  await choose('#ls-metric','rayDeg');await has('#ls-error-note',/Абсолютную/);
  await selectRange('#ls-x',8);await selectRange('#ls-y',6);await has('#ls-sample',/639.*479/);
  await at('#ls-map').click({position:{x:5,y:6}});await has('#ls-sample',/^0.*× 0/);
  await click('.ls-params summary');await has('.ls-values',/fx/);
  const lensFile=path.join(root,'data/vision/lens-example.json');
  const lensDemo=JSON.parse(fs.readFileSync(lensFile,'utf8'));
  lensDemo.referenceTest.views.pop();
  await at('#ls-input').setInputFiles(asset('truncated.json',JSON.stringify(lensDemo)));
  await shown('#ls-error');await gone('#ls-map');
  await at('#ls-input').setInputFiles(lensFile);await shown('#ls-map');await gone('#ls-error');
  await click('#intrinsics .actions a.link');await shown('#eye-view');
  console.log('Lens report PASS held-out errors, coverage, grid, incorrect import and recovery');
  await click('#eye-stand');await shown('#stand-results');
  await has('#stand-results',/55,2%/);await has('#stand-results',/0,129/);
  await choose('#stand-pick','1');await has('#stand-results',/Нет кадров/);
  await choose('#stand-pick','2');assert.ok(await at('#stand-forward_cm').isDisabled());
  await has('#stand-results',/Пустые кадры/);
  await choose('#stand-pick','0');await input('#stand-right_cm','27,5');
  assert.ok(await at('#stand-save').isDisabled());
  await click('#stand-apply'); await has('#stand-saved',/CSV/);
  await click('#eye-tags');await shown('#dialog-title');await click('#dialog-close');
  await has('#eye-run',/SIM_COLORS/);assert.equal(await at('#stand-right_cm').inputValue(),'27.5');
  const targets=await download('#stand-save','points.csv');
  assert.ok(targets.includes('BLUE_NECTAR,27.5,-21,100'));
  const surveyJson=JSON.parse(await download('#stand-report','report.json'));
  const traceDemo=path.join(demo,'color-trace.jsonl');
  const fromCli=execFileSync(process.execPath,[path.join(root,'tools/vision/trace_report.cjs'),traceDemo,
    path.join(temp,'points.csv')],{encoding:'utf8',stdio:['ignore','pipe','pipe']});
  assert.deepEqual(JSON.parse(fromCli),surveyJson);
  await click('#stand-new'); await input('#stand-from_ms',300);await input('#stand-until_ms',450);
  await choose('#stand-target','NONE');await click('#stand-apply');
  await has('#stand-error',/без наложений/);
  await input('#stand-from_ms',960);await input('#stand-until_ms',1020);
  await click('#stand-apply');await gone('#stand-error');await has('#stand-results',/Лишняя цель/);
  await click('#stand-remove');await click('#dialog-body .primary');await gone('#dialog-title');
  assert.equal((await download('#stand-save','after.csv')),targets);
  await at('#stand-file').setInputFiles(path.join(demo,'tag-stations.csv'));await changed('stand-error','Другой код');
  await at('#stand-file').setInputFiles(path.join(demo,'color-stations.csv'));await gone('#stand-error');
  await has('#stand-results',/0,129/);
  const shortTrace=fs.readFileSync(traceDemo,'utf8').trim().split('\n').slice(0,-1).join('\n');
  await at('#eye-file').setInputFiles(asset('partial.jsonl',shortTrace));
  await shown('#stand-warning');await gone('#stand-apply');await gone('#stand-actions');
  await at('#eye-file').setInputFiles(asset('Vfield.jsonl',shortTrace.replace('SIM_COLORS','Vfield')
    .replace('SYNTHETIC','FIELD')+'\n'+fs.readFileSync(traceDemo,'utf8').trim().split('\n').at(-1)));
  await gone('#stand-warning');await has('#stand-run',/Vfield/);
  await choose('#stand-split','test');await choose('#stand-target','NONE');await click('#stand-apply');
  await has('#stand-results',/Пустые кадры/);
  await click('#eye-colors');await click('#dialog-body .primary');await gone('#dialog-title');
  await has('#stand-run',/SIM_COLORS/);await click('#stand summary');
  console.log('Reference sheet PASS point edit, blackout, invalid CSV, unsaved edits, browser vs Node parity');
  await has('#eye-details',/POLLEN/);await has('#eye-details',/BLUE_NECTAR/);
  await click('#eye-next');await click('#eye-next');
  await has('#eye-details',/В коротком пакете/);
  await selectRange('#eye-line',11);await has('#eye-sample',/USB/);
  assert.doesNotMatch(await text('#eye-details'),/POLLEN|NECTAR/);
  await choose('#eye-filter','frames');
  await selectRange('#eye-line',7);await choose('#eye-speed','0.25');
  await click('#eye-play');await changed('eye-sample','GAP');
  assert.doesNotMatch(await text('#eye-details'),/POLLEN|NECTAR/);
  await click('#eye-play');await has('#eye-sample',/Пауза/);
  await click('#eye-next');await has('#eye-details',/POLLEN/);
  await choose('#eye-filter','warnings');await has('#eye-sample',/COLOR_PACKET|SLOT|BLUE_UNCERTAIN|SDK_V0_PREVIEW|TOP_4_ONLY|8_VALUES_PREVIEW/);
  const saved=await download('#eye-export','observations.csv');
  assert.ok(saved.includes('RED_NECTAR') && saved.includes('USB') && saved.includes('FROZEN'));
  await click('#eye-tags');await has('#eye-details',/Стабильно/);
  await click('#eye-stand');await choose('#stand-pick','2');await has('#stand-results',/2,449/);
  await choose('#eye-filter','useful');await has('#eye-run',/SIM_APRILTAG/);
  const tags=await download('#eye-export','poses.csv');
  assert.ok(tags.includes('CLUSTER,30,STABLE') && tags.includes('TAG,31'));
  await at('#eye-file').setInputFiles(asset('bad.jsonl','{}\nINVALID'));
  await shown('#eye-error');await has('#eye-details',/Стабильно/);
  await at('#eye-file').setInputFiles(path.join(demo,'color-trace.jsonl'));
  await gone('#eye-error');await has('#eye-run',/SIM_COLORS/);
  await choose('#eye-speed','4');await click('#eye-play');await changed('eye-sample','OFF');
  assert.doesNotMatch(await text('#eye-details'),/POLLEN|NECTAR/);
  await click('#eye-plot');await click('#eye-tags');
  await click('#eye-black');await shown('#bb-plot');
  await has('#bb-state',/Только просмотр/);
  await has('#bb-comparison',/34 из 34/);await has('#bb-count',/Видно 2/);
  assert.equal(await at('#bb-points tbody tr').count(),2);
  await click('#bb-next');await has('#bb-poll',/14 \/ 35/);await click('#bb-prev');
  await choose('#bb-example','0');await has('#bb-comparison',/26 из 34/);
  await click('#bb-jump');await has('#bb-count',/Видно 0/);
  await choose('#bb-example','2');await has('#bb-comparison',/30 из 34/);
  await has('#bb-count',/Видно 1/);await has('#bb-info',/нет мячей/);
  await choose('#bb-expected','');assert.equal(await at('#bb-jump').isEnabled(),false);
  await at('#bb-file').setInputFiles(asset('bad.jsonl','{}\nINVALID'));await shown('#bb-error');
  await has('#bb-count',/Видно 1/);
  await at('#bb-file').setInputFiles(path.join(demo,'bb95-1.jsonl'));
  await gone('#bb-error');await has('#bb-file-name',/bb95-1/);
  await choose('#bb-expected','1');await click('#bb-jump');await has('#bb-poll',/9 \/ 35/);
  const ballFile=await download('#bb-export','black.csv');
  assert.ok(ballFile.includes('yaw_left_deg') && ballFile.includes('INVALID_TARGET'));
  const labRows=fs.readFileSync(path.join(demo,'bb95-2.jsonl'),'ascii').trim().split('\n').map(row=>JSON.parse(row));
  labRows[0]={format:'Temirobot BB9.6D-LAB 1',source:'monitor',slot:3};
  for(const [i,r] of labRows.slice(1,-1).entries()) {
    Object.assign(r,{v:1,pID:3,t:i*500,fps:71});r.PythonOut[0]=7496;
  }
  await at('#bb-file').setInputFiles(asset('slot-three.jsonl',labRows.map(r=>JSON.stringify(r)).join('\n')));
  await changed('bb-info','формат 7496');await has('#bb-state',/только просмотр/);
  assert.equal(await at('#bb-points tbody tr').count(),2);
  assert.ok((await download('#bb-export','lab.csv')).includes('lab_protocol'));
  await choose('#bb-example','1');await has('#bb-comparison',/34 из 34/);
  await click('#black .actions a');await shown('#eye-view');
  await click('#eye-mount');await shown('#mt-plot');
  await has('#mt-summary',/0,46/);await has('#mt-verdict',/синтетические/);
  const exampleTable=await download('#mt-template','mount-template.csv');
  const physicalTable=fs.readFileSync(path.join(demo,'mount.csv'),'utf8');
  assert.equal(exampleTable.replaceAll('\r\n','\n'),physicalTable);
  await click('#mt-view2');await has('#mt-ylabel',/Вверх/);
  await click('#mt-residuals button');await has('#mt-point-info',/Сдвиг/);
  await choose('#mt-point','14');await has('#mt-point-info',/Контроль/);
  const poseReport=JSON.parse(await download('#mt-download','mount-result.json'));
  const poseCli=execFileSync(process.execPath,[path.join(root,'tools/vision/mount_report.cjs'),
    ...['mount-tune.jsonl','mount-test.jsonl','mount.csv'].map(p=>path.join(demo,p))],
    {encoding:'utf8',stdio:['ignore','pipe','pipe']});
  assert.deepEqual(JSON.parse(poseCli),poseReport);
  await click('#mt-new');await gone('#mt-summary');await shown('#mt-edit');
  assert.ok(await at('#mt-download').isDisabled());
  await at('#mt-tune-file').setInputFiles(traceDemo);await changed('mt-error','TagCheck');
  for(const k of ['tune','test']) {
    await at('#mt-'+k+'-file').setInputFiles(path.join(demo,'mount-'+k+'.jsonl'));
    await changed('mt-'+k+'-name','SIM_MOUNT');
  }
  await input('#mt-station','A01');await input('#mt-from',101);await input('#mt-until',880);
  await input('#mt-ahead','110,171');await input('#mt-left','26,68');await input('#mt-up','19,518');
  await click('#mt-add');await has('#mt-status',/правки/);
  assert.match(await at('#mt-sheet').inputValue(),/A01,101,880,C30,110.171,26.68,19.518/);
  await click('#mt-compute');await has('#mt-error',/число точек/);
  await at('#mt-sheet-file').setInputFiles(path.join(demo,'mount.csv'));await shown('#dialog-title');
  await click('#dialog .primary');await gone('#dialog-title');
  await click('#mt-compute');await shown('#mt-plot');await has('#mt-pose',/9,46/);
  await input('#mt-sheet',physicalTable.replace('272.671','282.671'));await gone('#mt-fit');
  await click('#mt-compute');await has('#mt-verdict',/выше допуска/);
  const badPose=JSON.parse(await download('#mt-download','repeat.json'));
  assert.equal(badPose.status,'REPEAT');assert.deepEqual(badPose.model,poseReport.model);
  await input('#mt-sheet',physicalTable.replace('A01','B01'));await click('#mt-compute');
  await has('#mt-error',/уникальное/);await gone('#mt-fit');
  assert.ok(await at('#mt-download').isDisabled());
  await click('#mt-demo');await click('#dialog .primary');await shown('#mt-plot');
  await click('#mount a');await shown('#eye-view');
  console.log('Mount PASS paired imports, form, draft, holdout warning, chart, stale results cleared, CLI parity');
  await click('#optics .actions a');await shown('#to-practice');
  console.log('Limelight JSONL PASS arrival gaps, filters, tags, CSV, rejected import and END');

  await click('#to-practice');await shown('#obs-run');
  await has('#obs-source',/FIELD/);
  await at('#obs-robot').setInputFiles(path.join(demo,'duo.csv'));
  await changed('obs-error','симулятора');
  await click('#obs-store');await has('#obs-error',/списка/);
  for(const [key,value] of Object.entries({run:'TTEST',session:'S1',driver:'D01',battery_band:'B1',
          position:'A1',pair:'P1',window_ms:9200,exits:1,hits:2})) await input('#obs-'+key,value);
  await choose('#obs-side','RED');await choose('#obs-variant','A');
  await click('#obs-store');await has('#obs-error',/Больше допустимого/);
  await input('#obs-hits','');
  await input('#obs-jams','1');await shown('#obs-alarm');
  await tab('match');await tab('log');await click('#to-practice');
  assert.equal(await at('#obs-run').inputValue(),'TTEST');
  await click('#obs-demo');await shown('#obs-confirm');await click('#dialog-close');
  await click('#obs-store');await has('#obs-list',/TTEST/);await has('#obs-danger',/TTEST/);
  await click('[aria-label="Изменить TTEST"]');
  assert.equal(await at('#obs-hits').inputValue(),'');await input('#obs-hits','0');
  await click('#obs-store');
  await click('[aria-label="Убрать TTEST"]');await click('#obs-confirm');
  await has('#obs-list',/Лист пуст/);
  await click('#obs-demo');await click('#obs-confirm');
  await has('#obs-source',/SYNTHETIC/);await has('#obs-danger',/D007/);
  await choose('#obs-group','1');await has('#obs-results',/3\/5/);await has('#obs-results',/4\/5/);
  const obs=await download('#obs-download','observer.csv');
  assert.equal(obs,fs.readFileSync(path.join(demo,'observer.csv'),'utf8').replace(/\r\n/g,'\n'));
  const comparison=execFileSync('python3',['-B','tools/experiments.py','--robot',path.join(demo,'robot.csv'),
          '--observer',path.join(temp,'observer.csv')],{encoding:'utf8',cwd:root});
  assert.match(comparison,/BLOCKED D007/);assert.match(comparison,/\+20\.0 п\. п\./);
  await click('#obs-blank');await has('#obs-source',/FIELD/);
  await at('#obs-csv').setInputFiles(path.join(temp,'observer.csv'));
  await changed('obs-source','SYNTHETIC');
  await at('#obs-robot').setInputFiles(path.join(demo,'robot.csv'));await changed('obs-rc','Выбрано 8');
  await at('#obs-robot').setInputFiles(path.join(demo,'robot.csv'));await shown('#obs-error');
  await has('#obs-error',/уже есть/);await has('#obs-rc',/Выбрано 8/);
  await at('#obs-csv').setInputFiles(asset('bad-observer.csv',obs.replace('D001','+formula'),'text/csv'));
  await changed('obs-error','Строка 2');await has('#obs-list',/D001/);
  await click('#obs-demo');await choose('#obs-group','1');
  console.log('Observer sheet PASS edit, independent measurements, A/B, CSV roundtrip with Python, field/demo split');
  console.log('Log replay, 15/39/54 columns, dropout, performance, truncated and failed STOP PASS');

  await tab('crew');await has('#duo-reason',/COLLECT/);
  assert.equal(await text('#duo-inside'),'1');
  assert.equal(await text('#duo-op'),'?');
  const exerciseDuo=await page.evaluate(async()=>{
    const headers={'Content-Type':'text/plain','X-Temirobot-Practice':'yes'};
    let steps=0;
    for (const {code,trace,csv} of TEMIROBOT_CREW) {
      const post=s=>fetch('/api/crew'+s,{method:'POST',headers,body:code});
      const actual=await (await post('')).json();
      if(JSON.stringify(actual)!==JSON.stringify(trace)) throw Error('Duo desktop and file differ');
      const text=await (await post('/csv')).text();
      const bundled=await Temi.replay.bundled(csv).text();
      if(bundled!==text.replace(/\r\n/g,'\n')) throw Error('Stored Duo log differs');
      const run=[...Temi.reader.parse(text).values()][0];
      if(!run.id.startsWith('SIM_CREW_') || Temi.reader.summary(run).nature!=='closed') throw Error('Duo log');
      steps+=trace.frames.length;
    }
    return steps;
  });
  assert.equal(exerciseDuo,100);
  const local=async(code,route='')=>fetch(base+'api/crew'+route,{method:'POST',headers:{
    'Content-Type':'text/plain','Origin':base.slice(0,-1),'X-Temirobot-Practice':'yes'},body:code});
  for(const code of ['CL1\nS','CL1\nI 4 0\nS\nT 9000 17 0 101 20','CL1\nI 4 0\nS\nSTOP\nSTOP']) {
    const res=await local(code);assert.equal(res.status,400);await res.text();
  }
  const practice=async (what,expect)=>{
    const before=await at('#duo-at').inputValue();
    await click('#duo-'+what);
    await page.waitForFunction(last=>document.querySelector('#duo-at').value!==last ||
        !document.querySelector('#duo-error').hidden,before);
    await gone('#duo-error');
    if(expect) await has('#duo-reason',expect);
  };
  await click('#duo-guide');await has('#dialog-body',/геймпада/);await click('#dialog-close');
  await click('#duo-first');await has('#duo-reason',/GP1_X_LOCK/);
  await click('#duo-next');await has('#duo-mode',/Цвета/);
  await choose('#duo-pick','1');await has('#duo-reason',/CANCEL_BOTH/);
  await choose('#duo-pick','2');await has('#duo-view',/отключена/);
  await click('#duo-last');await has('#duo-reason',/PAD_CHANGED/);
  await choose('#duo-pick','3');await has('#duo-reason',/GATE_COMMAND/);await has('#duo-tray',/1/);
  await choose('#duo-pick','4');await has('#duo-hint',/Задержка/);
  await choose('#duo-pick','5');await has('#duo-hint',/500 мс/);
  await click('#duo-reset');await has('#duo-reason',/GP1_X_LOCK/);
  assert.equal(await at('#duo-start').isEnabled(),false);
  await click('#duo-p1-512');await practice('step',/RELEASE_BOTH/);
  await practice('release');await click('#duo-p1-4');await practice('step',/LOCKED/);
  await practice('start',/BOTH_PRESS_A/);
  await click('#duo-p1-1');await click('#duo-p2-1');await practice('step',/RELEASE_ALL/);
  await practice('release',/CONTROL/);
  await click('#duo-p2-128');await practice('step',/COUNT_CONFIRMED/);
  await practice('release',/CONTROL/);
  await click('#duo-p1-16');await practice('step',/CONTROL/);
  await selectRange('#duo-y',100);await choose('#duo-dt','600');
  await click('#duo-p2-16');await practice('step',/COLLECT/);
  assert.equal(await text('#duo-inside'),'1');assert.equal(await text('#duo-op'),'?');
  await choose('#duo-issue','USB');await practice('fault');await has('#duo-view',/отключена/);
  await practice('release',/CONTROL/);
  await click('#duo-p2-128');await practice('step',/COUNT_CONFIRMED/);
  await has('#duo-load',/расходится/);
  await practice('stop',/STOP/);
  const history=await download('#duo-save','driver.cl1');
  assert.equal(history.split('\n').at(-1),'STOP');
  const crewCsv=await download('#duo-csv','driver.csv');
  assert.match(crewCsv,/SIM_CREW_/);assert.match(crewCsv,/,CLOSED,STOP,/);
  await click('#duo-reset');await at('#duo-source').setInputFiles(path.join(temp,'driver.cl1'));
  await changed('duo-reason','STOP');
  await at('#duo-source').setInputFiles(asset('test.cl1','bad input','text/plain'));
  await shown('#duo-error');await has('#duo-reason',/STOP/);
  await click('#duo-open');await shown('#log');await has('#log-info',/Синтетический пример/);
  await has('#log-info',/SIM_CREW_/);
  await at('#log-file').setInputFiles(path.join(temp,'driver.csv'));
  await changed('log-info','driver.csv');await has('#log-info',/Синтетический пример/);
  await tab('crew');await click('#duo-prev');await practice('release',/CONTROL/);
  await choose('#duo-issue','PAD2');await practice('fault',/PAD_CHANGED/);
  await choose('#duo-pick','0');
  console.log('Duo 6 lessons, 100 frames, gating, mock USB, mismatch, PAD2, CL1 branch/reload, CSV log PASS');

  await tab('labels');
  const dir=path.join(root,'data/vision/season');
  const images=['clear_00_0.png','empty_02_0.png'].map(n=>path.join(dir,n));
  for(const source of images)fs.copyFileSync(source,path.join(temp,path.basename(source)));
  await at('#mark-input').setInputFiles(images);await shown('#mark-canvas');
  await has('#mark-meter',/0 из 2/);
  await at('#mark-input').setInputFiles(images[0]);await changed('mark-error','Два файла');
  const canvas=at('#mark-canvas');
  await canvas.scrollIntoViewIfNeeded();
  const rect=await canvas.boundingBox();
  const to=(x,y)=>page.mouse.move(rect.x+(x+.5)*rect.width/320,rect.y+(y+.5)*rect.height/240,{steps:5});
  await to(178,159);await page.mouse.down();await to(196,159);await page.mouse.up();
  await has('#mark-meter',/1 из 2/);await has('#mark-list',/POLLEN/);
  await click('#mark-undo');await has('#mark-meter',/0 из 2/);
  await click('#mark-toolbar summary');
  for(const [k,v] of Object.entries({x:178,y:159,radius:18})) await input('#mark-'+k,v);
  await click('#mark-toolbar button[type=submit]');
  await has('#mark-meter',/1 из 2/);
  await click('#mark-next');await changed('mark-files','empty_02_0');
  await click('#mark-none');await has('#mark-meter',/2 из 2/);
  await choose('#mark-split','test');await shown('#mark-error');await has('#mark-error',/разные выборки/);
  await input('#mark-series','control_02');await at('#mark-series').blur();
  await gone('#mark-error');
  const csv=await download('#mark-export','labels.csv');
  assert.match(csv,/clear_00_0.png,field01,tune,320,240,POLLEN,178,159,18/);
  assert.match(csv,/empty_02_0.png,control_02,test,320,240,NONE,,,/);
  const python=process.env.TEMIROBOT_PYTHON || path.join(root,'.venv/bin/python');
  const score=f=>execFileSync(python,['-B','tools/vision/field_eval.py',f,'--out',path.join(temp,'field.json')],
    {cwd:root,stdio:'pipe',timeout:25000});
  score(path.join(temp,'labels.csv'));
  const result=JSON.parse(fs.readFileSync(path.join(temp,'field.json'),'utf8'));
  assert.equal(result.results.tune.total.tp,1);assert.equal(result.results.test.total.fp,0);
  await at('#mark-json').setInputFiles(path.join(temp,'field.json'));
  await shown('#mark-score');await gone('#mark-toolbar');await has('#mark-score',/100,0%/);
  await click('#mark-prev');await has('#mark-list',/Верно/);
  await click('#mark-results');await shown('#mark-toolbar');
  result.details[0].file_sha256='0'.repeat(64);
  await at('#mark-json').setInputFiles(asset('outdated.json',JSON.stringify(result)));
  await shown('#mark-error');await has('#mark-error',/изменилось/);
  await click('#mark-reset');await click('#dialog .primary');await gone('#mark-stage');
  const legacyDir=path.join(temp,'BB9');
  execFileSync(python,['-B','tools/vision/series_check.py','--examples',legacyDir],{cwd:root,stdio:'pipe'});
  const blackFiles=fs.readdirSync(legacyDir).filter(s=>s.endsWith('.png')).sort().map(n=>path.join(legacyDir,n));
  const ordered=path.join(temp,'series.json');
  execFileSync(python,['-B','tools/vision/field_eval.py',path.join(legacyDir,'labels.csv'),'--ordered','--out',ordered],
    {cwd:root,stdio:'pipe',timeout:25000});
  await at('#mark-input').setInputFiles(blackFiles);await shown('#mark-stage');
  await at('#mark-canvas').focus();await page.keyboard.press('4');
  assert.equal(await at('[data-kind=BLACK]').getAttribute('aria-pressed'),'true');
  await at('#mark-csv').setInputFiles(path.join(legacyDir,'labels.csv'));await changed('mark-meter','11 из 11');
  await at('#mark-json').setInputFiles(ordered);await shown('#mark-score');
  await has('#mark-score',/BB9.5/);await has('#mark-score',/только в серии 1/);
  assert.equal(await at('#mark-score tbody tr').count(),2);
  const blackIndex=blackFiles.findIndex(s=>s.endsWith('far_10.png'));
  await choose('#mark-files',String(blackIndex));await changed('mark-list','Только в серии');
  await has('#mark-list',/Скрипт не передаёт уверенность/);
  assert.doesNotMatch(await text('#mark-list'),/NaN|%|undefined/);
  await choose('#mark-files',String(blackFiles.findIndex(s=>s.endsWith('far_9.png'))));await changed('mark-list','Первый кадр');
  await click('#mark-results');await shown('#mark-toolbar');
  const trial=path.join(temp,'lab-d.json');
  execFileSync(python,['-B','tools/vision/field_eval.py',path.join(legacyDir,'labels.csv'),'--ordered','--black-trial','--out',trial],
    {cwd:root,stdio:'pipe',timeout:25000});
  await at('#mark-json').setInputFiles(trial);await shown('#mark-score');await has('#mark-score',/BB9\.6D-LAB/);
  await choose('#mark-files',String(blackIndex));await changed('mark-list','Только в серии');
  await has('#mark-list',/Скрипт не передаёт уверенность/);
  await click('#mark-results');await shown('#mark-toolbar');
  await at('#mark-json').setInputFiles([trial,ordered]);await shown('#mark-score');
  await has('#mark-score',/Сравнение на одних снимках/);
  assert.equal(await at('#mark-score tbody tr').count(),2);
  await click('#mark-model-a');await has('#mark-list',/BB9\.5/);
  await click('#mark-model-b');await has('#mark-list',/BB9\.6D-LAB/);
  await click('#mark-results');await gone('#mark-score');await shown('#mark-toolbar');
  const duplicate=path.join(temp,'duplicate.json');fs.copyFileSync(ordered,duplicate);
  await at('#mark-json').setInputFiles([ordered,duplicate]);
  await shown('#mark-error');await has('#mark-error',/Выберите отчёт/);await gone('#mark-score');
  const wrong=JSON.parse(fs.readFileSync(trial,'utf8'));wrong.source='0'.repeat(64);
  fs.writeFileSync(duplicate,JSON.stringify(wrong));
  await at('#mark-json').setInputFiles([ordered,duplicate]);await changed('mark-error','Версии скриптов');
  await gone('#mark-score');await shown('#mark-toolbar');
  const stale=JSON.parse(fs.readFileSync(ordered,'utf8'));
  stale.details.find(r=>r.phase==='NEXT').gained=[];
  await at('#mark-json').setInputFiles(asset('bad-series.json',JSON.stringify(stale)));
  await shown('#mark-error');await has('#mark-error',/Повреждённая строка/);await gone('#mark-score');
  await click('#mark-reset');await click('#dialog .primary');await gone('#mark-stage');
  console.log('BB9.5 and BB9.6D-LAB PASS paired cold and chronological replay, no invented confidence, rejects inconsistent gains');
  async function lessonTest() {
    await click('#mark-lesson');await shown('#mark-score');await shown('#mark-stage');
    await has('#mark-score',/синтетика/);await has('#mark-score',/14 из 20/);
    await changed('mark-list','Только в D видны метки 1');
    assert.equal(await at('#mark-files').inputValue(),'2');
    assert.equal(await at('#mark-export').isEnabled(),false);
    await click('#mark-model-a');await has('#mark-list',/BB9\.5/);
    await click('#mark-difference');
    assert.equal(await at('#mark-files').inputValue(),'3');
    await choose('#mark-files','6');await changed('mark-list','соответственно 1 и 0');
    await choose('#mark-files','12');await changed('mark-list','соответственно 0 и 1');
    await choose('#mark-files','19');await changed('mark-list','Только в BB9.5 видны метки 1');
    await click('#mark-difference');await changed('mark-list','Только в D видны метки 1');
    await click('#mark-results');await gone('#mark-score');await shown('#mark-lesson');
    await has('#mark-meter',/не открыты/);
  }
  await lessonTest();
  console.log('Lab pair PASS, ordered JSON identity and reversibility, blocked substitution, four synthetic lesson cases');
  const all=fs.readdirSync(dir).filter(s=>s.endsWith('.png')).map(n=>path.join(dir,n));
  await at('#mark-input').setInputFiles(all);await shown('#mark-stage');
  await at('#mark-csv').setInputFiles(path.join(dir,'labels.csv'));await changed('mark-meter','48 из 48');
  await has('#mark-list',/NECTAR|POLLEN|Нет мячей/);
  const again=await download('#mark-export','example.csv');
  const lines=s=>s.trim().split(/\r?\n/).sort();
  assert.deepEqual(lines(again),lines(fs.readFileSync(path.join(dir,'labels.csv'),'utf8')));
  console.log('Pointer and keyboard annotation, held-out split, CSV to OpenCV to overlay, 48-frame import/export PASS');

  for(const [width,height] of [[320,700],[390,844],[768,980],[921,700],[1024,768],[1280,720],[1366,840],[1440,900]]) {
    await page.setViewportSize({width,height});
    for(const key of ['match','crew','runs','season','navigation','log','labels']) {
      await tab(key);await sheet();
      if(key==='crew') {
        await click('#duo-live');await shown('#live-lane');await sheet();
        await choose('#live-layout','mirror');await sheet();
        await click('#live .intro a');await shown('#duo-guide');
      }
      if(key==='navigation') {
        await click('#to-wheels');await shown('#wh-n');await sheet();
        await click('#wh-detail summary');await shown('#wh-raw');await sheet();
        await click('#wh-detail summary');await click('#wheels a');await shown('#nav-plot');
      }
      if(key==='season') {
        await click('#to-scout');await shown('#ro-copy');await sheet();
        await click('#scout .intro a');await shown('#to-score');
        await click('#to-score');await shown('#sc-review');await sheet();
        await click('#sc-telePark-0-plus');await has('#sc-rp-0',/^4 RP$/);await sheet();
        await click('#sc-example');await click('#dialog .primary');
      }
      if(key==='log') {
        await click('#to-wiring');await click('#cfg-demo');await sheet();
        await click('#cfg-fault');await sheet();await click('#wiring a');await shown('#to-optics');
        await click('#to-optics');await shown('#eye-view');await click('#eye-lens');await shown('#ls-map');await sheet();
        await click('.ls-params summary');await click('.ls-help summary');await sheet();
        await click('.ls-params summary');await click('.ls-help summary');await click('#intrinsics .actions a.link');
        await click('#eye-black');await shown('#bb-plot');await choose('#bb-example','1');await sheet();
        await click('#black details summary');await sheet();await click('#black details summary');
        await click('#black .actions a');await click('#eye-stand');await sheet();
        await click('#eye-mount');await shown('#mt-plot');await sheet();
        await click('#mt-new');await shown('#mt-edit');await sheet();
        await click('#mt-demo');await shown('#mt-plot');await click('#mount a');await click('#optics .actions a');
        await click('#to-practice');await shown('#obs-source');await sheet();
      }
      if(key==='match') {
        await click('#layers');await shown('#layer-box');await page.keyboard.press('Escape');await gone('#layer-box');
        if(width<620) {
          await click('#to-controls');await click('#to-field');
          assert.ok((await at('#arena').boundingBox()).y<height);
        }
      }
    }
  }
  console.log(layoutChecks,'layout checks PASS, including 8 changed score cards');
  const collisions=await page.evaluate(()=>[...document.querySelectorAll('[id]')].filter(x=>x.id&&document.getElementById(x.id)!==x).map(x=>x.id));
  assert.deepEqual(collisions,[]);
  await page.goto(file);
  await verifyGame();await has('#connection',/Офлайн/);
  await tab('labels');await lessonTest();await tab('match');
  await click('#inspect-lens');await has('#dialog-body',/ID 34/);await click('#dialog-close');
  await gone('#settings');await shown('#offline');
  await tab('season');await click('#to-score');await has('#sc-total-0',/^80$/);
  await at('#sc-file').setInputFiles(path.join(temp,'score-replay.json'));
  await changed('sc-total-0','^125$');await has('#sc-total-1',/^119$/);
  await tab('log');await click('#to-optics');await has('#eye-run',/SIM_COLORS/);
  await click('#eye-tags');await has('#eye-details',/Стабильно/);await tab('match');
  await choose('#sample-case','9');await verifyGame();
  await selectRange('#timeline',2000);await has('#frame-mode',/просрочен/);
  const preset=JSON.parse(await download('#save-json','static.json'));assert.equal(preset.fault,'STALE');
  await at('#json-file').setInputFiles(path.join(temp,'game.json'));await changed('robot-tag','JSON');
  await tab('runs');await choose('#run-mode','fault');await choose('#run-bucket','CAMERA');
  await click('#run-summary .btn');await has('#dialog-title',/другой пример/);await click('#dialog .primary');
  await shown('#match');await verifyGame();await has('#frame-mode',/Связи нет/);
  await tab('crew');await has('#duo-reason',/COLLECT/);
  assert.equal(await at('#duo-step').isEnabled(),false);
  await choose('#duo-pick','3');await has('#duo-reason',/GATE_COMMAND/);
  await click('#duo-last');await has('#duo-reason',/STOP/);
  assert.equal(await at('#duo-file').isEnabled(),false);
  assert.equal(await at('#duo-reset').isEnabled(),false);
  assert.equal(await at('#duo-open').isEnabled(),true);
  const savedLesson=await download('#duo-csv','offline.csv');assert.match(savedLesson,/,CLOSED,STOP,/);
  await click('#duo-open');await shown('#log');await has('#log-info',/SIM_CREW_/);
  await click('#to-practice');await shown('#obs-source');await click('#obs-demo');await has('#obs-danger',/D007/);
  assert.equal(await download('#obs-download','again-observer.csv'),obs);
  console.log('Offline examples, custom import and fallback PASS');
  await page.goto(base);await verifyGame();
  await click('#close-app');await click('#dialog .primary');await changed('dialog-title','остановлен');
  // The JAR is allowed a short graceful stop after replying.
  await page.waitForTimeout(1250);
}).catch(err=>{console.error(err);process.exitCode=1;});
