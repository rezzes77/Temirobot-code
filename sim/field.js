/* Arena drawing coordinates are centimetres in the audience frame. Positive Y is away. */
(() => {
  'use strict';
  const { $, fit, clamp, name } = window.Temi;
  const SIZE = 365.75, T = SIZE/6, M = SIZE/2;
  const colors = ['#ff626b','#55a5ff'], dark = ['#aa3542','#2162b5'], amber='#ffcf3e';
  const wells = [[2*T,SIZE-7.6],[7.6,2*T],[4*T,7.6],[SIZE-7.6,4*T]];
  const fillBall = id => id<40 ? '#ffce35' : id<48 ? '#ff4d5d' : '#288dff';
  const rad = id => id<40?3.55:4.55;
  const y = value => SIZE-value;
  const deg = tenths => tenths*Math.PI/1800;
  const arc = Math.PI*2;
  let back = null, scale = 1, cx, cy, baseWidth, baseHeight;

  function box(c,x,y,w,h,r,fill,stroke,lw=1) {
    c.beginPath();
    if (r && c.roundRect) c.roundRect(x,y,w,h,r);
    else c.rect(x,y,w,h);
    if (fill) { c.fillStyle=fill; c.fill(); }
    if (stroke) { c.strokeStyle=stroke; c.lineWidth=lw; c.stroke(); }
  }
  function circle(c,x,y,r,fill,stroke,lw=1) {
    c.beginPath(); c.arc(x,y,r,0,arc);
    if (fill) { c.fillStyle=fill; c.fill(); }
    if (stroke) { c.lineWidth=lw; c.strokeStyle=stroke; c.stroke(); }
  }
  function path(c,points,color,width=1,fill=null) {
    c.beginPath();
    points.forEach(([x,y],i) => i?c.lineTo(x,y):c.moveTo(x,y));
    if (fill) { c.closePath(); c.fillStyle=fill; c.fill(); }
    if (color) { c.lineJoin='round'; c.lineCap='round'; c.lineWidth=width; c.strokeStyle=color; c.stroke(); }
  }
  const line = (c,x,y,x2,y2,color,width=1) => path(c,[[x,y],[x2,y2]],color,width);
  function text(c,value,x,y,size,color='#fff',weight=600,alignment='center') {
    c.textBaseline='middle'; c.textAlign=alignment;
    c.font=`${weight} ${size}px system-ui,-apple-system,sans-serif`;
    c.fillStyle=color; c.fillText(value,x,y);
  }
  function ball(c,x,y,r,id) {
    circle(c,x+.5,y+.9,r+.55,'#06151e99');
    circle(c,x,y,r,fillBall(id),id<40?'#ffe581':id<48?'#ff9099':'#82bcff',.48);
    circle(c,x-r*.3,y-r*.33,r*.34,'#ffffff82');
  }
  function floor(c,x0=cx,y0=cy,zoom=scale) {
    c.save();
    c.translate(x0,y0); c.scale(zoom,zoom);
    const side=SIZE;
    c.shadowBlur=13; c.shadowColor='#0006'; c.shadowOffsetY=5;
    box(c,-3,-3,side+6,side+6,4,'#51666b');
    c.shadowBlur=0; c.shadowOffsetY=0;
    box(c,-1.6,-1.6,side+3.2,side+3.2,3,'#23383d','#91a3a6',.7);
    for(let i=0;i<6;i++) {
      const center=T*(i+.5), fs=clamp(13/zoom,7,12);
      text(c,'ABCDEF'[i],center,side+10,fs,'#a9bcbf',530);
      text(c,''+(6-i),-10,center,fs,'#a9bcbf',530);
      for(let j=0;j<6;j++) {
        const x=T*i, yy=T*j;
        box(c,x+.4,yy+.4,T-.8,T-.8,1.15,(i+j)%2?'#36494e':'#394d52');
        for(let u=1;u<=5;u++) for(let v=1;v<=5;v++)
          circle(c,x+u*T/6,yy+v*T/6,.42,'#91afb324');
      }
    }
    c.setLineDash([1.2,3.5]);
    for(let i=1;i<6;i++) {
      line(c,0,i*T,side,i*T,'#a5b9bb87',.62);
      line(c,i*T,0,i*T,side,'#a5b9bb87',.62);
    }
    c.setLineDash([]);
    for(let i=0;i<2;i++) {
      c.save();
      if (i) { c.translate(side,side); c.rotate(Math.PI); }
      const top=T*1.5-29.2;
      box(c,0,top,27.95,58.4,0,colors[i]+'35',colors[i],1.7);
      box(c,0,side-5.1,58.4,5.1,0,colors[i]);
      line(c,-2,top,-2,top+58.4,colors[i],2);
      c.save(); c.translate(14,top+29.2); c.rotate(-Math.PI/2);
      text(c,'LZ',0,0,9,'#fff',700); c.restore();
      c.restore();
    }
    // Central support frame, kept out of the traversable area by the physics model.
    const fx=M-125.65/2,fy=M-98.95/2;
    box(c,fx,fy,125.65,98.95,4,'#1a2e33c7','#8ea3a6',1.1);
    for(const x of [fx,side-fx]) {
      box(c,x-2,fy-3,4,104.95,1,'#a9bbbc','#1a292d',.65);
      for(const yy of [fy,side-fy]) circle(c,x,yy,2.8,'#25383f','#acbec1',1.25);
    }
    box(c,fx-2,M-3,129.65,6,2,'#adbbbc','#11272b',1);
    line(c,fx,M+1.5,side-fx,M+1.5,'#4a5b60',1.2);
    for(const x of [M-32.375,M+32.375]) {
      circle(c,x,M,6,'#1b3036','#ccd6d5',1.15);
      circle(c,x,M,2.7,'#b6c6c9','#173339',1);
    }
    c.restore();
  }
  function flower(c,index,pieces) {
    const [x,yy]=wells[index], sy=y(yy);
    const top=pieces[pieces.length-1];
    c.save(); c.translate(x,sy);
    for(let i=0;i<6;i++) {
      c.rotate(Math.PI/3); circle(c,0,-7.3,3.55,'#88cda6','#20493c',.6);
    }
    circle(c,0,0,7.5,'#122b2d','#f1cc70',1.4);
    if (top) ball(c,0,0,top[0]<40?3.85:4.8,top[0]);
    let ox=0,oy=0;
    if (index%2) ox=index===1?18:-18;
    else oy=index===0?18:-18;
    circle(c,ox,oy,6.4,'#21383ccc');
    text(c,pieces.length,ox,oy,8,'#e5f5f2',650);
    c.restore();
  }
  function hive(c,side,h,showTags,cargo,zoom=scale) {
    const x=M+(side?1:-1)*32.375, current=h[2];
    for(const top of [false,true]) {
      const first=side?(top?42:38):(top?30:34), active=first===current;
      const yy=M+(top?-31:31), sign=top?-1:1;
      c.save(); c.translate(x,yy);
      const ink=colors[side], stroke=active?ink:(ink+'ad');
      c.scale(1,sign);
      box(c,-3,-25,6,18,1,active?ink:dark[side]);
      const poly=[[-25,-17],[25,-17],[25,11],[0,18],[-25,11]];
      path(c,poly,stroke,active?1.7:1.05,active?(side?'#194878':'#773741'):'#20373c');
      line(c,-24,11,24,11,stroke,1);
      path(c,[[-25,-17],[0,-10],[25,-17]],stroke,.95);
      line(c,0,11,0,17,stroke,.9);
      c.scale(1,sign);
      if (active) {
        if (h[3]) {
          text(c,'TIP…',0,-sign*1.7,9,'#ffe192');
        } else {
          if (h[1]>0) {
            const shown=Math.min(5,h[1]);
            for(let j=0;j<shown;j++) ball(c,8*(j-(shown-1)/2),-sign*1.4,3.1,cargo[j][0]);
          } else line(c,-5,0,5,0,stroke,1.2);
        }
      } else {
        path(c,[[-6,-sign*2],[0,sign*2],[6,-sign*2]],stroke,1.5);
      }
      if (showTags) {
        const ty=sign*24, fs=clamp(11.5/zoom,6.2,9);
        box(c,-19,ty-6,38,12,2,'#162c30f5');
        text(c,first+'–'+(first+3),0,ty,fs,active?'#fff':'#c7d7d9',active?650:500);
      }
      c.restore();
    }
  }
  function robot(c,bot,index,main,fill) {
    const x=bot[0]/10,yy=y(bot[1]/10),heading=-deg(bot[2]), side=index<2?0:1;
    const ink=side?'#68b2ff':'#ff7982';
    c.save(); c.translate(x,yy); c.rotate(heading);
    if (main) {
      circle(c,0,0,21,amber+'19',amber,1.6);
      path(c,[[21.7,-5],[27.8,0],[21.7,5]],null,0,amber);
    }
    box(c,-14,-13,29,28,5,'#06161ca8');
    for(const sy of [-12,12]) {
      for(const dx of [-10.6,1.2]) {
        box(c,dx,sy-3,9.4,6,1.2,'#0d1b20','#7b8b8e',.58);
        for(let a=0;a<3;a++) line(c,dx+2+2.4*a,sy-2,dx+2+2.4*a,sy+2,'#516268',.8);
      }
    }
    box(c,-13.7,-10.9,27.4,21.8,3,side?'#135fc1':'#c63444',ink,1.2);
    box(c,12.9,-8,3.6,16,1,'#0f232b','#cadadc',.86);
    for(const n of [-4,0,4]) line(c,14,n,15.5,n,'#9dafb0',.8);
    for(const n of [-8,8]) {
      circle(c,-11,n,1.45,'#10262a');
      line(c,-7,n,8,n,ink,1.3);
    }
    c.rotate(-heading);
    text(c,(side?'B':'R')+(index%2+1),0,-.8,9.3,'#fff',750);
    fill.forEach((p,i) => ball(c,(i-(fill.length-1)/2)*4,7.2,1.78,p[0]));
    c.restore();
  }
  function cone(c,bot) {
    const x=bot[0]/10,yy=y(bot[1]/10),a=-deg(bot[2]), f=Math.atan(160/226);
    c.save(); c.translate(x,yy); c.rotate(a);
    const gradient=c.createLinearGradient(0,0,142,0);
    gradient.addColorStop(0,'#ffe99455'); gradient.addColorStop(1,'#f7e78a03');
    c.beginPath(); c.moveTo(0,0); c.arc(0,0,142,-f,f); c.closePath(); c.fillStyle=gradient; c.fill();
    for(const k of [-1,1]) line(c,0,0,142*Math.cos(f),k*142*Math.sin(f),'#ffed9785',.8);
    c.restore();
  }
  function trails(c,game,index,bot,flags) {
    const frame=game.frames[index], pos=frame[4];
    if (flags.plan && frame[0]<38000 && game.variant!=='DRIVE_ONLY') {
      const start=game.frames[0][1][game.main];
      const stops=[[start[0]/10,y(start[1]/10)], ...game.route.map(p=>[p[0]/10,y(p[1]/10)])];
      c.setLineDash([4,4]); path(c,stops,'#e5eeeece',1.25); c.setLineDash([]);
      stops.slice(1).forEach(([x,yy],j)=>{
        const park=j===game.route.length-1;
        circle(c,x,yy,park?8:6,'#11282d',park?amber:'#deecec',1.25);
        text(c,park?'P':String(j+1),x,yy,park?9:7.5,park?amber:'#fff');
      });
    }
    if (flags.trace) {
      const p=[];
      for(let i=Math.max(0,index-110);i<=index;i++) {
        const b=game.frames[i][1][game.main];
        p.push([b[0]/10,y(b[1]/10)]);
      }
      path(c,p,'#1522289e',3.4); path(c,p,amber,1.9);
      if (p.length>1) circle(c,p[0][0],p[0][1],2.5,'#ffe09a');
      line(c,p[p.length-1][0],p[p.length-1][1],bot[0]/10,y(bot[1]/10),amber,1.9);
    }
    if (flags.estimate && frame[0]<30000 && pos[0]>=0) {
      const past=[];
      for(let i=0;i<=index;i++){
        const f=game.frames[i][4]; if(f[0]>=0) past.push([f[0]/10,y(f[1]/10)]);
      }
      c.setLineDash([2.5,2.5]); path(c,past,'#9ef2d6',1.45);
      circle(c,pos[0]/10,y(pos[1]/10),18,null,'#9ef2d6df',1.15); c.setLineDash([]);
    }
  }
  const mix=(a,b,f)=>a+(b-a)*f;
  function smooth(b,next,f) {
    if (!next || f===0) return b;
    const r=b.slice(); r[0]=mix(b[0],next[0],f); r[1]=mix(b[1],next[1],f);
    r[2]=b[2]+(((next[2]-b[2]+5400)%3600)-1800)*f;
    return r;
  }
  function field(game, index, fraction, flags) {
    const canvas=$('arena'), {ctx:c,w,h,dpr}=fit(canvas);
    if (w<2 || h<2) return;
    if (!back || back.width!==canvas.width || back.height!==canvas.height || baseWidth!==w || baseHeight!==h) {
      baseWidth=w; baseHeight=h;
      back=document.createElement('canvas'); back.width=canvas.width; back.height=canvas.height;
      const ctx=back.getContext('2d');
      ctx.scale(dpr,dpr);
      const margin=w<420?32:45;
      scale=Math.min(w-margin,h-margin)/SIZE;
      cx=(w-SIZE*scale)/2+4; cy=(h-SIZE*scale)/2-5;
      floor(ctx);
    }
    c.clearRect(0,0,w,h); c.drawImage(back,0,0,w,h);
    const current=game.frames[index], next=game.frames[index+1];
    const robots=current[1].map((b,k)=>smooth(b,next?.[1][k],fraction));
    const me=robots[game.main];
    c.save(); c.translate(cx,cy); c.scale(scale,scale);
    c.save(); c.beginPath(); c.rect(0,0,SIZE,SIZE); c.clip();
    const mode=game.names.camera[current[4][8]];
    if (flags.eye && ['TAG','FLOOR'].includes(mode)) cone(c,me);
    trails(c,game,index,me,flags);
    c.restore();
    const stacks=[[],[],[],[]], cargo=[[],[],[],[]], flying=[], cells=[[],[]];
    const positions=game.locations[index];
    for(const p of positions){
      const place=game.names.place[p[1]];
      if (place==='FLOWER') stacks[p[2]][p[3]]=p;
      else if (place==='CARGO') cargo[p[2]][p[3]]=p;
      else if (place==='CELL') cells[p[2]][p[3]]=p;
      else if (place==='FLOOR' || place==='ROLL') {
        const later=game.locations[index+1]?.[p[0]];
        const f=later && ['ROLL','FLOOR'].includes(game.names.place[later[1]])?fraction:0;
        ball(c,mix(p[4],later?.[4]??p[4],f)/10,y(mix(p[5],later?.[5]??p[5],f)/10),rad(p[0]),p[0]);
      } else if (place==='FALL' || place==='TRANSIT') flying.push(p);
    }
    stacks.forEach((stack,i)=>flower(c,i,stack));
    current[2].forEach((state,i)=>hive(c,i,state,flags.tags,cells[i]));
    robots.forEach((b,i)=>robot(c,b,i,game.main===i,cargo[i]));
    for (const p of flying) {
      const nextPos=game.locations[index+1]?.[p[0]];
      const f=nextPos?.[1]===p[1]?fraction:0;
      const x=mix(p[4],nextPos?.[4]??p[4],f)/10, yy=y(mix(p[5],nextPos?.[5]??p[5],f)/10);
      circle(c,x+2,yy+3,rad(p[0])+1,'#0c1c2277');
      ball(c,x,yy,rad(p[0])*(1+p[6]/5400),p[0]);
      circle(c,x,yy,rad(p[0])+2.5,null,'#fff9',.85);
    }
    c.restore();
  }
  function projection(canvas,visible,tag,items,stable,none) {
    const {ctx:c,w,h}=fit(canvas);
    if (w<5 || h<5) return;
    const sx=Math.min(w/320,h/240),sy=sx,left=(w-320*sx)/2,top=(h-240*sy)/2;
    c.fillStyle=tag?'#1c353e':'#20363b'; c.fillRect(0,0,w,h);
    for (let i=0;i<=8;i++) line(c,left+i*40*sx,top,left+i*40*sx,h-top,'#c2dada17',1);
    for (let i=0;i<=6;i++) line(c,left,top+i*40*sy,w-left,top+i*40*sy,'#c2dada17',1);
    if (visible) {
      for(const sign of [-1,1]){
        line(c,w*.5+sign*4,h*.5,w*.5+sign*13,h*.5,'#cde1e2b3');
        line(c,w*.5,h*.5+sign*4,w*.5,h*.5+sign*13,'#cde1e2b3');
      }
      circle(c,w/2,h/2,1.5,'#fff');
    }
    if (!visible || !items.length) {
      const label=visible?(tag?'Нет меток в обзоре':'В обзоре нет мячей'):none;
      text(c,label,w/2,visible?h*.67:h*.5,13,'#d0dedf',530);
    } else if (tag) {
      const sorted=items.slice().sort((a,b)=>a[2]-b[2]);
      const positive=sorted.reduce((sum,a)=>sum+a[1],0)>160*items.length;
      const tone=stable?'#9ff4c8':'#ffd778';
      sorted.forEach(([id,u,v,r],i)=>{
        const x=left+u*sx,yy=top+v*sy,s=Math.max(4.5,r*sx);
        // These are ID boxes, never a printable family pattern or a QR code.
        box(c,x-s,yy-s,2*s,2*s,1,'#0d282e',tone,1.4);
        circle(c,x,yy,1.8,tone);
        const labelX=positive?26:w-26,labelY=h/2+(i-(items.length-1)/2)*22;
        const end=labelX+(positive?17:-17),start=x+(positive?-s:s);
        path(c,[[start,yy],[end+(positive?12:-12),labelY],[end,labelY]],tone+'bd',.85);
        box(c,labelX-16,labelY-9.5,32,19,4,tone);
        text(c,String(-id),labelX,labelY,13,'#142b30',700);
      });
    } else {
      for (const [id,u,v,r] of items) {
        const x=left+u*sx,yy=top+v*sy,rr=Math.max(3,r*sx);
        ball(c,x,yy,rr,id);
        box(c,x-rr-3,yy-rr-3,2*rr+6,2*rr+6,3,null,fillBall(id),1.15);
      }
    }
  }
  function camera(game,index) {
    const f=game.frames[index], sensor=f[4], mode=game.names.camera[sensor[8]];
    const visible=mode==='FLOOR'||mode==='TAG', items=sensor[20], tag=mode==='TAG';
    projection($('lens'),visible,tag,items,game.names.cluster[sensor[13]]==='STABLE',name.cam[mode]);
    $('frame-age').textContent=sensor[9]>=0?Math.round(f[0]-sensor[9])+' мс':'—';
    $('frame-mode').textContent=!visible?name.cam[mode]:tag && sensor[10]>0?
      'ID '+sensor[10]+'–'+(sensor[10]+3):tag?'AprilTag':'В кадре '+items.length;
    $('quality').textContent=tag?(sensor[12]>0?'Качество '+sensor[12]+'%':name.cluster[game.names.cluster[sensor[13]]]):visible?'320 × 240':'';
    $('lens').setAttribute('aria-label',$('frame-mode').textContent+' '+$('quality').textContent);
  }
  function lane(canvas,f,history) {
    const {ctx:c,w,h}=fit(canvas);
    if(w<10 || h<10) return;
    const z=Math.min((w-16)/M,(h-16)/SIZE),x0=(w-M*z)/2,y0=(h-SIZE*z)/2;
    c.clearRect(0,0,w,h);
    c.save();
    c.beginPath();c.rect(x0-4,y0-4,M*z+8,SIZE*z+8);c.clip();
    floor(c,x0,y0,z);
    c.translate(x0,y0);c.scale(z,z);
    line(c,M+1.5,-2,M+1.5,SIZE+2,'#8ca2a5',3);
    hive(c,0,[0,0,34,0],true,[],z);
    flower(c,0,[]);flower(c,1,[]);
    if(f.age>=0) cone(c,f.pose);
    c.setLineDash([3,2]);path(c,history.map(t=>[t.pose[0]/10,y(t.pose[1]/10)]),amber,1.5);c.setLineDash([]);
    for(const [x,yy,s] of f.objects) if(s===0) ball(c,x/10,y(yy/10),4,0);
    robot(c,f.pose,0,true,f.objects.filter(p=>p[2]===1).map(()=>[0]));
    c.restore();
  }
  window.Temi.draw={field,camera,lane,projection};
})();
