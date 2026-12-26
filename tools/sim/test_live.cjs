/* Requires the same isolated browser as test_browser.cjs. Gamepad inputs here are fake. */
'use strict';
const fs=require('node:fs');
const path=require('node:path');
const assert=require('node:assert/strict');
const run=require('./browser.cjs');

run(async({page,base,file,temp})=>{
  await page.addInitScript(()=>{
    const button=()=>({pressed:false,value:0});
    const pads=[0,1].map(index=>({index,id:'VIRTUAL_'+index,connected:true,mapping:'standard',
      buttons:Array.from({length:17},button),axes:[0,0,0,0]}));
    window.trainingPads=pads;window.checks=0;
    Object.defineProperty(navigator,'getGamepads',{value(){window.checks++;return pads;}});
  });
  const click=id=>page.locator('#live-'+id).click();
  const read=id=>page.locator('#live-'+id).innerText();
  const pick=(id,name)=>page.locator('#live-'+id).selectOption(name);
  const wait=async(id,re)=>{
    try {await page.waitForFunction(([id,pattern])=>new RegExp(pattern).test(
      document.getElementById('live-'+id).textContent),[id,re.source]);}
    catch(err){
      for(const key of ['error','record','phase','code','hint','one','two','time'])console.log(key,await read(key));
      throw err;
    }
  };
  const shown=id=>page.locator('#live-'+id).waitFor({state:'visible'});
  async function get(id,name) {
    const [dl]=await Promise.all([page.waitForEvent('download'),click(id)]);
    const dest=path.join(temp,name);
    await dl.saveAs(dest);
    return fs.readFileSync(dest,'utf8');
  }
  const press=async(i,b,v=1)=>page.evaluate(([i,b,v])=>{
    window.trainingPads[i].buttons[b]={pressed:v>=.5,value:v};
  },[i,b,v]);
  const axis=async(i,b,v)=>page.evaluate(([i,b,v])=>{window.trainingPads[i].axes[b]=v;},[i,b,v]);
  let samples=0;
  page.on('response',r=>{if(r.url()===base+'api/drill'&&r.ok())samples++;});
  async function start(confirm=false) {
    await click('start');
    if(confirm)await page.locator('#dialog .primary').click();
    await wait('record',/Идёт/);await wait('code',/BOTH_PRESS_A/);
  }
  if(process.argv.includes('--timed')) {
    const roundTrip=[], times=new Map();
    let maxBody=0;
    page.on('request',req=>{
      if(req.url()===base+'api/drill') {
        times.set(req,performance.now());
        maxBody=Math.max(maxBody,req.postData()?.length||0);
      }
    });
    page.on('response',response=>{
      const req=response.request();
      if(!times.has(req))return;
      roundTrip.push(performance.now()-times.get(req));times.delete(req);
    });
    await page.goto(base+'#live');await shown('start');
    await click('pads');await pick('gp1','0');await pick('gp2','1');
    await start();
    const begin=performance.now();
    await press(0,0);await press(1,0);await wait('phase',/Отпустить|Нейтраль/);
    await press(0,0,0);await press(1,0,0);await wait('phase',/Управление/);
    await page.waitForTimeout(400);await press(1,13);await wait('known',/^0$/);await press(1,13,0);
    await page.waitForTimeout(200);await press(0,5);await wait('hint',/Ход разрешён/);
    // A changing stick stresses input compression, cached simulation, redraw, reverse and turning.
    await page.evaluate(()=>{
      const t0=performance.now();
      function motion(t) {
        if(document.getElementById('live-record').textContent!=='Идёт тренировка')return;
        const a=window.trainingPads[0].axes;
        a[0]=.67*Math.sin((t-t0)/1300);
        a[1]=.78*Math.cos((t-t0)/2400);
        requestAnimationFrame(motion);
      }
      requestAnimationFrame(motion);
    });
    await page.waitForFunction(()=>/Ваш|Прервано/.test(document.getElementById('live-record').textContent),
      null,{timeout:134000});
    const elapsed=performance.now()-begin;
    const fields={};
    for(const k of ['record','time','hint','code','power-0','power-1','power-2','power-3','power-4'])
      fields[k]=await read(k);
    roundTrip.sort((a,b)=>a-b);
    const p=q=>Math.round(roundTrip[Math.ceil(q*roundTrip.length)-1]*100)/100;
    console.log('Synthetic wall time',JSON.stringify({elapsedMs:Math.round(elapsed),samples,maxBody,
      responseHeadersMs:[p(.5),p(.95),p(.99),p(1)],fields}));
    assert.equal(fields.record,'Ваш повтор');
    const record=await get('save','whole.dl1');
    assert.match(record.trim().split('\n').at(-1),/^@ 119500$/);
    assert.equal(fields.code,'DEADLINE_OR_GAP');
    for(let i=0;i<5;i++)assert.equal(fields['power-'+i],'0%');
    const csv=await get('download','whole.csv');
    assert.match(csv,/SIM_LIVE_/);assert.match(csv,/,CLOSED,/);
    assert.equal(await page.locator('#live-slider').getAttribute('max'),'1195');
    console.log('Live browser 119500 ms deadline, five displayed zeroes, 1196 playback samples PASS');
    return;
  }
  await page.goto(base+'#crew');await page.locator('#duo-live').click();
  await shown('start');await wait('record',/Пример/);
  await click('play');await wait('known',/^0$/);await click('play');
  assert.equal(await page.evaluate(()=>window.checks),0);
  await start();
  const down=k=>page.keyboard.down(k),up=k=>page.keyboard.up(k);
  await down('KeyF');await down('KeyU');await wait('one',/A/);await wait('two',/A/);
  await up('KeyF');await up('KeyU');await wait('phase',/Управление/);
  await page.waitForTimeout(320);
  await down('ArrowDown');await wait('known',/^0$/);await up('ArrowDown');
  await page.waitForTimeout(130);
  await down('KeyE');await wait('hint',/Ход разрешён/);
  await down('KeyW');await down('KeyJ');
  await wait('inside',/1/);await up('KeyW');await up('KeyE');await up('KeyJ');
  await wait('known',/\?/);
  await wait('power-0',/^0%$/);
  await click('usb');await wait('usb',/Вернуть/);
  await click('usb');await wait('sight',/мс/);
  await down('KeyP');await wait('code',/CANCEL_BOTH/);await up('KeyP');
  await page.keyboard.press('Escape');await wait('record',/Ваш повтор/);
  await wait('phase',/Остановлен/);await wait('power-0',/^0%$/);
  const code=await get('save','lane.dl1');
  assert.match(code,/^DL1 STD COLORS\n/);assert.match(code,/STOP\n$/);
  assert.doesNotMatch(code,/VIRTUAL_|Key|[А-я]/);
  assert.equal(await page.evaluate(()=>window.checks),0);
  assert(samples>15);
  const log=await get('download','lane.csv');
  assert.match(log,/SIM_LIVE_/);assert.match(log,/,CLOSED,/);
  await click('demo');await wait('record',/Пример/);
  await page.locator('#live-file').setInputFiles(path.join(temp,'lane.dl1'));
  await wait('record',/Ваш/);
  assert.equal(await get('download','reload.csv'),log);
  await click('inspect');await page.waitForURL(base+'#log');
  assert.match(await page.locator('#log').innerText(),/SIM_LIVE_/);
  console.log('Keyboard F/U, confirm, forward, intake, USB, cancel, STOP, replay, CSV PASS frames='+samples);
  await page.goto(base+'#live');
  await click('pads');
  await pick('gp1','0');await pick('gp2','0');
  await click('start');await wait('error',/разных/);
  await pick('gp2','1');await pick('layout','mirror');await pick('mode','APRILTAG');
  await axis(0,1,-1);await click('start');await wait('error',/нейтрали/);await axis(0,1,0);
  await start();await press(0,0);await press(1,0);await wait('phase',/Отпустить|Нейтраль/);
  await press(0,0,0);await press(1,0,0);await wait('phase',/Управление/);
  await press(0,4);await wait('hint',/Ход разрешён/);
  await press(0,7,.58);await axis(0,1,-1);await wait('power-0',/^\+35%$/);
  await press(0,7,.4);await page.waitForTimeout(130);await wait('power-0',/^\+35%$/);
  await press(0,7,.35);await wait('power-0',/^\+100%$/);
  await axis(1,3,-.8);await wait('code',/RELEASE_STICKS_TOUCH/);await wait('power-0',/^0%$/);
  await page.evaluate(()=>{window.trainingPads[1]=null;});
  await wait('record',/Ваш/);await wait('code',/PAD_CHANGED/);
  const saved=await get('save','pad.dl1');
  assert.match(saved,/^DL1 MIRROR APRILTAG/);assert.match(saved,/PAD2\n$/);assert.doesNotMatch(saved,/VIRTUAL_/);
  console.log('Fake GP1/GP2 mapping, duplicate, neutral, analog hysteresis, stick veto, dropped GP2 PASS');
  await pick('gp1','key');await pick('gp2','key');
  await start();await page.evaluate(()=>window.dispatchEvent(new Event('blur')));
  await wait('record',/Ваш/);await wait('code',/STOP/);
  await start(true);await click('delay');await wait('record',/Ваш/);await wait('code',/DEADLINE_OR_GAP/);
  await start(true);await page.evaluate(()=>location.hash='crew');
  await page.locator('#duo-live').click();await wait('record',/Ваш/);await wait('code',/STOP/);
  await page.goto(file+'#live');await shown('play');
  assert(!await page.locator('#live-start').isVisible());
  await click('play');await wait('inside',/^1$/);await click('play');
  assert.match(await get('download','offline.csv'),/SIM_LIVE_/);
  console.log('Lost focus, late control loop, navigation, offline example PASS');
}).catch(err=>{console.error(err);process.exitCode=1;});
