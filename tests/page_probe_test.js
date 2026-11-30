const fs=require('fs'),vm=require('vm'),assert=require('assert');
const script=fs.readFileSync('app/src/main/assets/page_probe.js','utf8');
let tests=0;function check(f){f();tests++;}
function el(innerText,visible=true,hidden=false){return {innerText,getClientRects:()=>visible?[{}]:[],closest:()=>hidden?{}:null};}
function run(path='/my-summoner/',origin='https://bfrevive.net',nodes=[],map={}){return vm.runInNewContext(script,{location:{origin,pathname:path},document:{querySelectorAll:s=>s.startsWith('h1,')?nodes:map[s]||[]},getComputedStyle:()=>({visibility:'visible',display:'block'})});}
check(()=>assert.equal(run('/other'),null));
check(()=>assert.equal(run('/my-summoner/','https://example.com'),null));
check(()=>assert.equal(run('/my-summoner/','http://bfrevive.net'),null));
check(()=>assert.equal(run().version,1));
check(()=>assert.equal(run(undefined,undefined,[el(' Units '),el('units')]).labels.join(','),'units'));
check(()=>assert.equal(run(undefined,undefined,[el('password secret'),el('private account')]).labels.length,0));
check(()=>assert.equal(run(undefined,undefined,[el('Items',false),el('Spheres',true,true)]).labels.length,0));
check(()=>assert.equal(run(undefined,undefined,[el('ID'),el('Next')]).labels.join(','),'id,next'));
check(()=>assert.equal(run(undefined,undefined,[],{'table,[role="table"],[role="grid"]':[el('x'),el('x',false)]}).tables,1));
check(()=>assert.equal(run(undefined,undefined,[],{'tbody tr,[role="row"]':Array(10005).fill(el('secret'))}).rows,10000));
check(()=>assert(!JSON.stringify(run(undefined,undefined,[el('secret account 123')])).includes('secret')));
check(()=>assert.equal(Object.keys(run()).sort().join(','),'labels,listItems,lists,rows,tables,tabs,version'));
console.log(`${tests}/12 page probe checks PASS`);
