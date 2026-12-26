/* Optional local browser regression. Uses installed Playwright and CHROME_PATH, never a personal profile. */
'use strict';
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const {pathToFileURL}=require('node:url');
const {spawn}=require('node:child_process');
const {once}=require('node:events');
const {chromium}=require('playwright');
const root=path.resolve(__dirname,'../..');
const jar=path.join(root,'.verify/Temirobot-Simulator.jar');
const file=pathToFileURL(path.join(root,'sim/index.html')).href;
const staticDir=pathToFileURL(path.join(root,'sim')).href+'/';
const waitFor=(promise,ms,label)=>{
  let timer;
  return Promise.race([promise,new Promise((_,reject)=>{
    timer=setTimeout(()=>reject(Error(label)),ms);
  })]).finally(()=>clearTimeout(timer));
};

async function exercise(test) {
  assert(fs.existsSync(jar),'Build the simulator first');
  const temp=fs.mkdtempSync(path.join(root,'.verify/browser-'));
  const child=spawn('java',['-ea','-Djava.awt.headless=true','-XX:ActiveProcessorCount=2','-XX:+UseSerialGC',
    '-Xms24m','-Xmx88m','-jar',jar,'--no-open'],{cwd:root,stdio:['ignore','pipe','inherit']});
  let browser,base,stopped=false;
  const done=once(child,'exit');
  const errors=[];
  try {
    const ready=new Promise((resolve,reject)=>{
      let text='';
      child.stdout.on('data',b=>{
        text+=b.toString();
        const url=text.match(/http:\/\/127\.0\.0\.1:\d+\//);
        if(url) resolve(url[0]);
      });
      child.on('error',reject);
      child.once('exit',()=>reject(Error('JAR exited before startup')));
    });
    base=await waitFor(ready,9000,'JAR did not start');
    browser=await chromium.launch({executablePath:process.env.CHROME_PATH||undefined,headless:true,
      args:['--disable-background-networking','--disable-sync','--disable-extensions','--no-first-run','--no-default-browser-check',
        '--disable-component-update','--renderer-process-limit=2','--mute-audio']});
    console.log('Local browser',browser.version());
    const context=await browser.newContext({locale:'ru-RU',viewport:{width:1366,height:840},reducedMotion:'reduce'});
    context.setDefaultTimeout(5500);
    context.setDefaultNavigationTimeout(30000);
    await context.route('**/*',route=>{
      const u=route.request().url();
      if(u.startsWith(base) || u.startsWith(staticDir) || u.startsWith('blob:') || u.startsWith('data:'))return route.continue();
      errors.push('Unexpected external request');return route.abort();
    });
    const page=await context.newPage();
    page.on('pageerror',e=>{errors.push(String(e));console.error(e);});
    page.on('console',m=>{if(m.type()==='error') {errors.push(m.text());console.error('Console:',m.text().slice(0,360));}});
    await test({page,context,temp,base,file,root});
    if(child.exitCode===null) {
      const stop=await fetch(base+'api/stop',{method:'POST',headers:{'Origin':base.slice(0,-1),'X-Temirobot-Stop':'yes'}});
      assert.equal(stop.status,200);
    }
    const [exit]=await waitFor(done,4000,'JAR still running');
    stopped=true;
    assert.equal(exit,0);
    assert.deepEqual(errors,[]);
    await context.close();
    console.log('Local UI + clean JAR shutdown PASS');
  } finally {
    try { if(browser) await browser.close(); }
    finally {
      if(!stopped && child.exitCode===null && !child.killed) child.kill('SIGTERM');
      fs.rmSync(temp,{recursive:true,force:true});
    }
  }
}
module.exports=exercise;
