/* Use exactly the same offline parser and axis convention as the browser. Node 18+, no npm. */
'use strict';
const fs=require('node:fs');
globalThis.window={Temi:{}};
require('../../sim/trace.js');
require('../../sim/survey.js');
const {trace,survey}=window.Temi;
function read(path,limit) {
  const info=fs.statSync(path);
  if(!info.isFile() || info.size>limit) throw new Error('Проверьте вид и размер входного файла');
  return fs.readFileSync(path,'utf8');
}
function main(args) {
  if(args.length!==2 && !(args.length===4 && args[2]==='--out'))
    throw new Error('node tools/vision/trace_report.cjs журнал.jsonl точки.csv [--out новый-отчёт.json]');
  const log=trace.parse(read(args[0],trace.maxBytes));
  const report=survey.estimate(log,read(args[1],survey.maxBytes));
  const all=survey.serialize(report);
  if(args[3]) fs.writeFileSync(args[3],all,{encoding:'utf8',flag:'wx'});
  else process.stdout.write(all);
  const format=x=>x?x.p95Abs.toFixed(3):'—';
  console.error(report.run,report.mode,report.source,report.split);
  for(const r of report.stations) console.error(r.point.station,r.point.target,
    'пригодно',(r.counts.measured+r.counts.empty)+'/'+r.frames,
    'покрыто',r.covered_ms+'/'+r.duration_ms,'мс, макс. пробел',r.longest_gap_ms,'мс, p95',
    format(r.errors.angular_deg),'°,',format(r.errors.position_cm),'см');
}
if(require.main===module) {
  try { main(process.argv.slice(2)); }
  catch(error) { console.error('Ошибка.',error.message); process.exitCode=2; }
}
module.exports={trace,survey};
