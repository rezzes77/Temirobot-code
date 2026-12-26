/* Offline CLI using the very same fit as the workbench. No robot config output. */
'use strict';
const fs=require('node:fs');
const {trace,survey}=require('./trace_report.cjs');
require('../../sim/mount.js');
const {mount}=window.Temi;
function read(name,limit) {
  const stat=fs.statSync(name);
  if(!stat.isFile() || stat.size>limit) throw new Error('Неверный входной файл или превышен размер.');
  return fs.readFileSync(name,'utf8');
}
function main(args) {
  if(args.length!==3 && !(args.length===5 && args[3]==='--out' && args[4]))
    throw new Error('node tools/vision/mount_report.cjs tune.jsonl test.jsonl точки.csv [--out новый-отчёт.json]');
  const r=mount.estimate(read(args[0],trace.maxBytes),read(args[1],trace.maxBytes),read(args[2],mount.maxBytes));
  const json=survey.serialize(r);
  if(args[4]) fs.writeFileSync(args[4],json,{encoding:'utf8',flag:'wx'});
  else process.stdout.write(json);
  console.error(r.source,r.tune_run,r.test_run,r.status);
  for(const key of ['tune','test']) {
    const d=r[key];
    console.error(key,d.n,'точек, RMS',d.rms_cm.toFixed(3),'см, максимум',d.max_cm.toFixed(3),'см');
  }
  for(const message of r.warnings) console.error(message);
  if(r.warnings.length) process.exitCode=1;
}
if(require.main===module) {
  try { main(process.argv.slice(2)); }
  catch(error) { console.error('Ошибка.',error.message); process.exitCode=2; }
}
module.exports={mount,survey,trace};
