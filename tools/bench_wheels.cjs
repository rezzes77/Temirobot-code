/* WheelCheck analysis for Node 18+, using the browser parser and no npm dependencies. */
'use strict';
const fs=require('node:fs');
const {survey}=require('./vision/trace_report.cjs');
require('../sim/profile.js');
require('../sim/wheels.js');
const {wheels}=window.Temi;
const read=file=>{
  const stat=fs.statSync(file);
  if(!stat.isFile() || stat.size>wheels.maxBytes) throw new Error('Ожидается обычный файл до 32 КиБ.');
  return fs.readFileSync(file,'utf8');
};
function main(args) {
  const out=args.indexOf('--out');
  if(out>=0 && (out!==args.length-2 || !args[out+1])) throw new Error('Укажите --out и новое имя отчёта в конце.');
  const files=out<0?args:args.slice(0,out);
  if(files.length%2 || files.length<2 || files.length>wheels.maxRuns*2)
    throw new Error('node tools/bench_wheels.cjs журнал.csv ведомость.csv [журнал2.csv ведомость2.csv] [--out отчёт.json]');
  const pairs=[];
  for(let i=0;i<files.length;i+=2) pairs.push({journal:read(files[i]),sheet:read(files[i+1])});
  const report=wheels.examine(pairs);
  const text=survey.serialize(report);
  if(out<0) process.stdout.write(text);
  else fs.writeFileSync(args[out+1],text,{encoding:'utf8',flag:'wx'});
  const val=x=>x==null?'—':x.toFixed(3);
  const m=report.model;
  console.error(report.status,report.source,'замеров',report.rows.length,'тиков/см',val(m.shared_ticks_cm),
    'колея, см',val(m.track_cm),'RMS на контроле, см',val(m.control_line?.shared_error_cm.rms),
    'RMS угла, °',val(m.control_turn?.error_deg.rms));
  for(const msg of m.warnings.concat(m.needed)) console.error(msg);
  if(m.warnings.length || m.needed.length) process.exitCode=1;
}
if(require.main===module) {
  try {main(process.argv.slice(2));}
  catch(e) {console.error('Ошибка.',e.message);process.exitCode=2;}
}
module.exports={wheels,survey};
