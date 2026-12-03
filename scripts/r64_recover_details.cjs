'use strict';
// Offline replay of the exact private December 1 export. No server calls.
const fs=require('node:fs'),crypto=require('node:crypto'),cp=require('node:child_process');
const {parseUnitText}=require('../app/src/main/assets/r54_opened_capture.js');
const PIN='62b735f13421302b574dfa689804413009b341036f1f1daa489805aff2d5d50b';
if(process.argv.length!==3)throw Error('Usage: node scripts/r64_recover_details.cjs PRIVATE_ARCHIVE');
const path=process.argv[2];if(!fs.statSync(path).isFile()||fs.statSync(path).size>2*1024*1024)throw Error('Historical archive size');const b=fs.readFileSync(path);if(b.length>2*1024*1024||crypto.createHash('sha256').update(b).digest('hex')!==PIN)throw Error('Historical archive pin mismatch');
const inv=JSON.parse(cp.execFileSync('unzip',['-p',path,'inventory.json'],{maxBuffer:4*1024*1024,encoding:'utf8'}));
if(inv.source!=='authenticated-rendered-dom'||inv.unitDetails.length!==7||inv.units.length!==2863)throw Error('Unexpected capture');
const ids=new Set(inv.units.map(x=>x.copyId)),seen=new Set(),lines=[];
if(ids.size!==2863)throw Error('Archive roster identity mismatch');
for(const d of inv.unitDetails){
 if(!ids.has(d.copyId)||seen.has(d.copyId)||!/^\d{1,32}$/.test(d.copyId)||!/^2026-12-01T\d{2}:\d{2}:\d{2}\.\d{3}Z$/.test(d.observedAt)||!d.rawText.trimEnd().endsWith('\nAll units'))throw Error('Detail source scope');seen.add(d.copyId);
 const at=Date.parse(d.observedAt),r=parseUnitText(d.rawText,d.copyId);
 if(!Number.isSafeInteger(at)||!r.ok||r.rows.length!==1||r.category!=='UNIT_DETAILS'||r.tab!=='Unit copy '+d.copyId)throw Error('Historical detail parse failed');
 for(const [key,value] of Object.entries(r.rows[0])){if(typeof value!=='string'||/[\t\r\n]/.test(value))throw Error('TSV field shape');lines.push([at,d.copyId,key,value].join('\t'));}
}
// No equipment names inferred from archived free text. The exact native writer validates all fields next.
process.stdout.write(lines.join('\n')+'\n');
