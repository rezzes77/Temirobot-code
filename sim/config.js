/* FTC XML → a local checklist. No user-provided names, IPs or serials in the result.
 * The only direction source is the Java practice profile. No uploading or writing XML. */
(() => {
  'use strict';
  const T=window.Temi,P=T.namedProfile;
  const MAX=128*1024;
  const pinList=P.pins.map(([role,type,name,alias,sign])=>({role,type,name,alias,sign}));
  const names=new Map(pinList.flatMap(pin=>[pin.name,pin.alias].filter(Boolean).map(n=>[n,pin])));
  const folded=new Map([...names].map(([name,pin])=>[name.toLowerCase(),pin]));
  const protocol='FirstInspires-FTC';
  function expect(ok,msg) { if (!ok) throw new Error(msg); }
  function parse(text) {
    expect(typeof text==='string' && text.length && text.length<=MAX,'Нужен XML в UTF-8 до 128 КиБ.');
    // Parse as inert XML only, without DTDs, processing instructions or external content.
    const body=text.replace(/^\uFEFF/,'').replace(/^<\?xml\s+[^<>?]*\?>/,'');
    expect(!/<!(?!--)|<\?|[\u0000\uFFFD]/i.test(body),'Нужна обычная конфигурация FTC без DTD и инструкций.');
    const doc=new DOMParser().parseFromString(body,'application/xml');
    expect(doc.documentElement && !doc.querySelector('parsererror') && !doc.doctype,'Невозможно прочитать XML. Проверьте экспорт.');
    let count=0;
    function flatten(node,depth) {
      expect(++count<=256 && depth<=4 && node.attributes.length<=16,'Проверьте размер и вложенность конфигурации.');
      expect(!node.namespaceURI && /^[A-Za-z_][\w.-]{0,95}$/.test(node.tagName),'Ожидаются стандартные теги FTC.');
      const a=Object.create(null);
      for (const attr of node.attributes) {
        expect(!attr.namespaceURI && attr.value.length<=256,'Неподдерживаемый атрибут XML.');
        a[attr.name]=attr.value;
      }
      const items=[];
      for (const child of node.childNodes) {
        if (child.nodeType===1) items.push(flatten(child,depth+1));
        else expect(child.nodeType===8 || (child.nodeType===3 && !child.textContent.trim()),
          'Содержимое не соответствует конфигурации FTC.');
      }
      return {tag:node.tagName,a,items};
    }
    return analyze(flatten(doc.documentElement,0));
  }
  function kind(tag) {
    if (P.motors.includes(tag)) return 'DC';
    if (P.servos.includes(tag)) return 'SERVO';
    if (P.continuous.includes(tag)) return 'CR';
    if (tag==='RevBlinkinLedDriver') return 'LED';
    if (tag===P.camera) return 'USB';
    if (tag==='Webcam') return 'WEB';
    return 'OTHER';
  }
  const intPort=x=>/^(0|[1-9][0-9]{0,2})$/.test(x)?Number(x):-1;
  const servoType=k=>['SERVO','CR','LED'].includes(k);
  const physical=k=>k==='DC'||servoType(k);
  const order=role=>['FL','FR','BL','BR','INTAKE','LEFT','RIGHT','GATE','LL','SPINNER'].indexOf(role);
  function analyze(root) {
    expect(root.tag==='Robot' && (!('type' in root.a)||root.a.type===protocol),
      'Ожидается файл конфигурации Robot для FIRST Tech Challenge.');
    const issues=[],keys=new Map(),serials=new Set(),hubs=[],exact=new Map(),near=new Set();
    const alerts=new Set(),addressesSeen=new Set();
    function issue(code,role='',loc='') {
      const k=[code,role,loc].join('/');
      if (!alerts.has(k)) { alerts.add(k);issues.push({code,role,loc}); }
    }
    let extra=0,unknown=0,portals=0;
    const inputName=n=>(n.a.name||'').trim();
    function register(node,loc) {
      const name=inputName(node),key=names.get(name),hint=folded.get(name.toLowerCase());
      if (!name) issue('NAME',key?.role,loc);
      if (name && name!==node.a.name) issue('SPACES',key?.role,loc);
      if (name && keys.has(name)) issue('DUPLICATE_NAME',key?.role,loc);
      if (name) keys.set(name,true);
      if (!key && hint) { near.add(hint.role);issue('CASE',hint.role,loc); }
      if (Object.hasOwn(node.a,'enabled') && !/^true$/i.test(node.a.enabled)) issue('DISABLED',key?.role,loc);
      return key;
    }
    function identify(node,loc) {
      const id=(node.a.serialNumber||'').trim();
      if (!id) issue('SERIAL',undefined,loc);
      else if (serials.has(id)) issue('DUPLICATE_SERIAL',undefined,loc);
      if(id) serials.add(id);
    }
    function add(device,hub) {
      const k=kind(device.tag),motor=k==='DC',servo=servoType(k),p=intPort(device.a.port);
      const bus=motor?'M':servo?'S':'';
      const where=hub?hub.label+(bus?' · '+bus+(p<0?'?':p):''):'USB';
      const pin=register(device,where);
      const typed=physical(k)||k==='USB';
      const match=inputName(device);
      if (device.items.length) issue('NESTED',pin?.role,where);
      if (hub && (motor||servo)) {
        const slots=motor?hub.motor:hub.servo;
        if (p<0 || p>=slots.length) issue('PORT',pin?.role,where);
        else if (slots[p]) {
          issue('DUPLICATE_PORT',pin?.role,where);
          slots[p]={collision:true};
        } else slots[p]={role:pin?.role||'',ok:pin?.type===k};
      }
      if (!hub && k==='USB') {
        identify(device,where);
        const address=device.a.ipAddress;
        if (!address || !/^(\d{1,3}\.){3}\d{1,3}$/.test(address) || address.split('.').some(x=>+x>255)) {
          issue('CAMERA_ADDRESS',pin?.role,where);
        } else if (addressesSeen.has(address)) issue('DUPLICATE_IP',pin?.role,where);
        else addressesSeen.add(address);
      } else if ((!hub && k!=='WEB') || (hub && (k==='USB'||k==='WEB'))) issue('PLACEMENT',pin?.role,where);
      if (k==='OTHER') unknown++;
      if (typed && !pin && !folded.has(match.toLowerCase())) extra++;
      if (!pin) return;
      const record={kind:k,tag:k==='OTHER'?'':device.tag,loc:where,alias:match===pin.alias};
      if (!exact.has(pin.role)) exact.set(pin.role,[]);
      exact.get(pin.role).push(record);
      if (pin.type!==k) issue('TYPE',pin.role,where);
    }
    for (const group of root.items) {
      if (group.tag!==P.portal) { add(group,null);continue; }
      const title='USB '+(++portals);
      identify(group,title);
      register(group,title);
      const addresses=new Set();
      if (!group.items.length) issue('NO_MODULE',undefined,title);
      for (const module of group.items) {
        if (module.tag!==P.module) { issue('PLACEMENT',undefined,title);continue; }
        const address=intPort(module.a.port),label='H'+(hubs.length+1);
        register(module,label);
        if (!(address===P.control || (address>0 && address<=P.expansionMax))) issue('MODULE',undefined,label);
        if (addresses.has(address)) issue('DUPLICATE_MODULE',undefined,label);
        addresses.add(address);
        const hub={label,address,portal:portals,motor:Array(P.motorPorts).fill(null),servo:Array(P.servoPorts).fill(null)};
        hubs.push(hub);
        for (const device of module.items) add(device,hub);
      }
      if ('parentModuleAddress' in group.a && !addresses.has(intPort(group.a.parentModuleAddress))) issue('PARENT',undefined,title);
    }
    if (!hubs.length) issue('NO_HUB');
    const pins=pinList.map(pin=>{
      const items=exact.get(pin.role)||[];
      const status=items.length>1?'DUPLICATE':items.length?(items[0].kind===pin.type?'FOUND':'TYPE'):
        near.has(pin.role)?'CASE':'MISSING';
      if (pin.alias && items.some(x=>x.alias) && items.some(x=>!x.alias)) issue('ALIAS',pin.role);
      return {...pin,status,items};
    }).sort((a,b)=>order(a.role)-order(b.role));
    for (const h of hubs) for (const slot of [...h.motor,...h.servo]) {
      if (slot?.role && exact.get(slot.role)?.length>1) slot.ok=false;
    }
    // Projection of type/name resolution only. Wiring, SDK access and the actual servo remain unknown.
    const found=(...roles)=>roles.every(r=>pins.some(x=>x.role===r && x.status==='FOUND'));
    const conflict=issues.some(x=>['ALIAS','DUPLICATE_MODULE','DUPLICATE_PORT','DUPLICATE_SERIAL',
      'DUPLICATE_NAME','PORT','PLACEMENT','NESTED','PARENT','NO_HUB','NO_MODULE','MODULE','DISABLED'].includes(x.code));
    const groups={drive:!conflict&&found('FL','FR','BL','BR'),intake:!conflict&&found('INTAKE'),
      feed:!conflict&&found('LEFT','RIGHT','GATE'),camera:found('LL')&&!issues.some(x=>
        ['DUPLICATE_IP','CAMERA_ADDRESS','DUPLICATE_SERIAL','PLACEMENT','DISABLED'].includes(x.code))};
    return {pins,issues,hubs,extra,unknown,groups,conflict};
  }
  T.configuration={parse,analyze,MAX,pinList};
})();
