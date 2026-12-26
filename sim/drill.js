/* Browser input → a bounded virtual training recording. No clocks or output ports in the codec. */
(() => {
  'use strict';
  const allowed=new Set(['KeyW','KeyS','KeyA','KeyD','KeyE','KeyQ','KeyF','KeyR','KeyU','KeyP',
    'KeyJ','KeyK','KeyO','KeyI','ArrowLeft','ArrowRight','ArrowUp','ArrowDown']);
  const map=[1,2,4,8,32,16,1024,2048,0,0,4096,4096,64,128,256,512,0];
  const bytes=220000;
  const fail=()=>{throw new Error('Нужен доступный геймпад со стандартной раскладкой.');};
  function sample(g,second) {
    if(!g?.connected||g.mapping!=='standard'||!(g.axes?.length>=4)||!(g.buttons?.length>=16)) fail();
    let mask=0,system=false;
    for(let i=0;i<g.buttons.length;i++) {
      const btn=g.buttons[i],trigger=i===6 || i===7;
      if(!btn||!Number.isFinite(btn.value)||btn.value<0||btn.value>1||typeof btn.pressed!=='boolean') fail();
      if(!btn.pressed && !(trigger && btn.value>=.1)) continue;
      if(i===8||i===9||i===16) system=true;
      else if(!trigger||second) mask|=map[i]??4096;
    }
    for(let i=0;i<g.axes.length;i++) {
      if(!Number.isFinite(g.axes[i])||Math.abs(g.axes[i])>1) fail();
      if((second || i>1) && Math.abs(g.axes[i])>.08) mask|=4096;
    }
    // Keep the analog trigger thresholds of the Java controller, including 0.35 / 0.55 hysteresis.
    const percent=v=>Math.sign(v)*Math.round(Math.abs(v)*100);
    const axis=v=>Math.abs(v)<=.08?0:Math.sign(v)*Math.max(9,Math.abs(percent(v)));
    return {mask,system,x:axis(g.axes[0]),y:axis(-g.axes[1]),
      lt:percent(g.buttons[6].value),rt:percent(g.buttons[7].value)};
  }
  function keyboard(keys,second,mirror) {
    const on=code=>keys.has(code)?1:0;
    const right=mirror?32:16,left=mirror?16:32;
    if(second) return {mask:on('KeyU')|on('KeyP')*2|on('KeyI')*4|on('KeyO')*8|on('KeyJ')*right|
      on('KeyK')*left|on('ArrowUp')*64|on('ArrowDown')*128|on('ArrowLeft')*256|on('ArrowRight')*512};
    return {mask:on('KeyF')|on('KeyR')*2|on('KeyE')*right,lt:mirror?0:on('KeyQ')*100,rt:mirror?on('KeyQ')*100:0,
      x:100*(on('KeyD')-on('KeyA')),y:100*(on('KeyW')-on('KeyS'))};
  }
  function row(p,q,noCamera=false) {
    if(p.system||q.system) throw new Error('Отпустите системные кнопки и начните заново.');
    return [p.mask|(noCamera?8192:0),q.mask,p.x,p.y,p.lt,p.rt].join(' ');
  }
  function neutral(p) {
    return !p.mask&&!p.system&&!p.x&&!p.y&&!(p.lt>=10)&&!(p.rt>=10);
  }
  const LIMIT=window.TEMIROBOT_LIVE.trace.limit;
  class Recording {
    constructor(mirror,mode) {
      if(!['OFF','COLORS','APRILTAG'].includes(mode)) throw new Error('Проверьте режим камеры.');
      this.changes='DL1 '+(mirror?'MIRROR':'STD')+' '+mode+'\n';
      this.ms=0;this.last='';this.stop='';
    }
    write(until,keys) {
      if(this.stop||this.ms===LIMIT) return;
      const through=Math.min(LIMIT,Math.floor(until/20)*20);
      if(!Number.isFinite(until)||until<this.ms||through-this.ms>120) {this.stop='GAP';return;}
      if(through===this.ms) return;
      // Samples are never backdated across missed render frames. Overdue ticks use the previous input.
      if(!this.ms&&through>20) {this.last='0 0 0 0 0 0';this.changes+='20 '+this.last+'\n';}
      if(this.last!==keys) {this.last=keys;this.changes+=through+' '+keys+'\n';}
      this.ms=through;
    }
    finish(reason='STOP') {
      if(!this.stop&&this.ms<LIMIT) this.stop=reason;
    }
    get done() { return this.ms===LIMIT||!!this.stop; }
    text() { return this.changes+'@ '+this.ms+(this.stop?' '+this.stop:''); }
  }
  function read(text) {
    const body=text.replace(/\r\n/g,'\n').replace(/\n$/,'');
    if(body.length>bytes||!/^DL1 (STD|MIRROR) (OFF|COLORS|APRILTAG)\n/.test(body)||
       /[^A-Z0-9 \n@-]/.test(body)) throw new Error('Ожидается запись DL1 до 220 000 байт.');
    return body;
  }
  window.Temi.drill={sample,keyboard,neutral,row,Recording,LIMIT,allowed,bytes,read};
})();
