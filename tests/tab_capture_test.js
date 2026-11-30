const fs=require('fs'),vm=require('vm'),assert=require('assert');
const script=fs.readFileSync('app/src/main/assets/category_capture.js','utf8');let n=0;function check(f){f();n++;}
function element(t,opts={}){return {innerText:t,getClientRects:()=>opts.hidden?[]:[{}],closest:s=>s==='[role="tablist"]'?opts.group||null:null,querySelector:()=>null,querySelectorAll:s=>opts[s]||[],getAttribute:k=>opts[k]??null};}
function run({category='Items',names=['Materials','Spheres','Consumables','Frogs','Tickets'],selected=1,count=24,heading=false,controls=false,duplicate=false,extraList=false,hidden=false,origin='https://bfrevive.net'}={}){
 const group={};const tabs=names.map((name,i)=>element(name,{group,'aria-selected':i===selected||duplicate&&i===0?'true':'false','aria-controls':controls&&i===selected?'panel':null}));
 const entries=Array.from({length:count},(_,i)=>element('Fixture '+i,{hidden}));const list=element('',{'li,[role="listitem"]':entries});
 const lists=count===0?[]:extraList?[list,list]:[list];const panel=element('',{role:'tabpanel','ul,ol,[role="list"]':lists});
 const doc={getElementById:id=>id==='panel'?panel:null,querySelectorAll:s=>s==='[role="tab"]'?tabs:s.startsWith('h1')?(heading?[element(category)]:[]):s==='button,[role="tab"]'?[element(category),...tabs]:s==='[role="tabpanel"]'?(controls?[panel]:[]):s.startsWith('ul')?lists:[]};
 return vm.runInNewContext(script,{location:{origin,pathname:'/my-summoner/fixture'},document:doc,getComputedStyle:()=>({visibility:'visible',display:'block'})});
}
for(const [selected,count] of [[0,24],[1,11],[2,24],[3,10],[4,4]]){const r=run({selected,count});check(()=>assert.equal(r.version,2));check(()=>assert.equal(r.rows.length,count));check(()=>assert.equal(r.category,selected===1?'SPHERES':'ITEMS'));check(()=>assert.equal(r.noVisibleRows,false));check(()=>assert.equal(Object.keys(r.rows[0]).join(','),'rendered_entry_label'));}
for(const [selected,count] of [[0,10],[1,10],[2,0]]){const r=run({category:'Squads',names:['Squad A','Squad B','Squad C'],selected,count});check(()=>assert.equal(r.category,'SQUADS'));check(()=>assert.equal(r.rows.length,count));check(()=>assert.equal(r.noVisibleRows,count===0));}
check(()=>assert.equal(run({selected:-1}),null));check(()=>assert.equal(run({duplicate:true}),null));check(()=>assert.equal(run({extraList:true}),null));check(()=>assert.equal(run({names:['Spheres','Spheres'],selected:1}),null));check(()=>assert.equal(run({origin:'https://other.test'}),null));check(()=>assert.equal(run({controls:true,heading:true}).rows.length,24));check(()=>assert.equal(run({hidden:true}).noVisibleRows,true));check(()=>assert.equal(run({category:'Unknown',names:['A','B'],selected:1}),null));
console.log(`${n}/${n} tab capture checks PASS`);
