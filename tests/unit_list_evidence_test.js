const fs=require('fs'),vm=require('vm'),assert=require('assert');
const script=fs.readFileSync('app/src/main/assets/unit_capture.js','utf8');
let n=0;function check(f){f();n++;}
const el=(text='',attrs={},opts={})=>({innerText:text,getClientRects:()=>opts.hidden?[]:[{}],closest:()=>opts.blocked?{}:null,querySelector:()=>null,querySelectorAll:s=>s==='a[href]'?(opts.links||[]):s.startsWith('img')?(opts.imgs||[]):(opts.rows||[]),getAttribute:k=>attrs[k]??null});
const link=href=>el('',{href});const img=(alt,opts={})=>el('',{alt},opts);
const row=(path,imgs=[],publics=[])=>el('Lv.MAX',{}, {links:[link(path),...publics.map(link)],imgs});
const base='https://bfrevive.net',location={origin:base,pathname:'/my-summoner/list',href:base+'/my-summoner/list'};
function run(rows,collect=true){return vm.runInNewContext(script.replace('false /* R14_COLLECT_PATHS */',String(collect)),{location,URL,getComputedStyle:()=>({visibility:'visible',display:'block'}),document:{querySelectorAll:s=>s.startsWith('h1')?[el('Units')]:s.startsWith('ul')?[el('',{},{rows})]:[]}});}
const a='/my-summoner/fixture-a',b='/my-summoner/fixture-b';
let r=run([row(a,[img('Fixture unit'),img('decorative')],['/units/123-fixture-unit/']),row(b,[img('Other unit')])]);
check(()=>assert.equal(r.candidatePaths.length,2));check(()=>assert.equal(r.candidateEvidence[0].publicId,'123'));check(()=>assert.equal(r.candidateEvidence[0].altLabels.join('|'),'Fixture unit|decorative'));check(()=>assert.equal(r.candidateEvidence[1].altLabels[0],'Other unit'));check(()=>assert.equal(r.rows[0],r.rows[1]));
check(()=>assert.equal(run([row(a,[img('Fixture unit')])],false).candidateEvidence,undefined));
check(()=>assert.equal(run([row(a),row(a)]).candidateEvidence,undefined));
check(()=>assert.equal(run([row(a,[img('hidden',{hidden:true}),img('blocked',{blocked:true}),img('visible')])]).candidateEvidence[0].altLabels.join('|'),'visible'));
check(()=>assert.equal(run([row(a,[img('password secret'),img('https://private.test/'),img('test@example.test'),img('valid')])]).candidateEvidence[0].altLabels.join('|'),'valid'));
check(()=>assert.equal(run([row(a,[],['https://other.test/units/123-fixture/'])]).candidateEvidence[0].publicId,''));
check(()=>assert.equal(run([row(a,[],['/units/123-fixture/?token=secret'])]).candidateEvidence[0].publicId,''));
check(()=>assert.equal(run([row(a,[],['/units/123-fixture/','/units/456-other/'])]).candidateEvidence[0].ambiguous,true));
check(()=>assert.equal(run([row(a,Array.from({length:9},(_,i)=>img('Alt '+i)))]).candidateEvidence[0].ambiguous,true));
check(()=>assert.equal(run([row(a,Array.from({length:33},()=>img('Same')))]).candidateEvidence[0].ambiguous,true));
check(()=>assert.equal(run([row(a,[],['/units/123-fixture/','/units/123-fixture/'])]).candidateEvidence[0].publicId,'123'));
check(()=>assert(!JSON.stringify(r.candidateEvidence).includes('/units/')));
console.log(`${n}/${n} rendered unit-list evidence checks PASS`);
