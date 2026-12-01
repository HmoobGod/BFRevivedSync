const fs=require('fs'),vm=require('vm'),assert=require('assert');
const script=fs.readFileSync('app/src/main/assets/unit_sweep.js','utf8');let n=0;function check(f){f();n++;}
const el=(text='',height=100,extent=0,parent=null)=>({innerText:text,parentElement:parent,clientHeight:height,scrollHeight:height+extent,scrollTop:0,getClientRects:()=>[{}],closest:()=>null,scrollTo(o){assert.equal(o.behavior,'instant');this.scrollTop=o.top;}});
let root=el('',100,1000),list=el('',100,0,root),heading=el('Units'),dialogs=[],lists=[list];
const document={scrollingElement:root,querySelectorAll:s=>s.startsWith('h1')?[heading]:s.startsWith('[role="dialog"]')?dialogs:lists};
const location={origin:'https://bfrevive.net',pathname:'/my-summoner/fixture'};
const run=(dir=-1,top=-1,extent=-1)=>vm.runInNewContext(script.replace('-1 /* R44_DIRECTION */',String(dir)).replace('-1 /* R44_TOP */',String(top)).replace('-1 /* R44_EXTENT */',String(extent)),{document,location,getComputedStyle:()=>({visibility:'visible',display:'block',overflowY:'auto'})});
check(()=>assert.equal(run().kind,'TOP'));
let r=run(1,0,1000);check(()=>assert.equal(r.kind,'MOVED'));check(()=>assert.equal(r.top,45));check(()=>assert.equal(root.scrollTop,45));
check(()=>assert.equal(run(-1,45,1000).top,0));
root.scrollTop=1000;check(()=>assert.equal(run(1,1000,1000).kind,'END'));
root.scrollTop=500;check(()=>assert.equal(run(-1,500,1000).top,455));
check(()=>assert.equal(run(1,500,1000).kind,'STOP'));check(()=>assert.equal(root.scrollTop,455));
root.scrollHeight=1200;check(()=>assert.equal(run(1,455,1000).kind,'STOP'));root.scrollHeight=1100;
list.scrollHeight=200;check(()=>assert.equal(run().kind,'LIMIT'));list.scrollHeight=100;
dialogs=[el('Dialog')];check(()=>assert.equal(run().kind,'STOP'));dialogs=[];
lists=[list,el()];check(()=>assert.equal(run().kind,'STOP'));lists=[list];
heading.innerText='Items';check(()=>assert.equal(run().kind,'STOP'));heading.innerText='Units';
location.origin='https://example.test';check(()=>assert.equal(run().kind,'STOP'));location.origin='https://bfrevive.net';
root.scrollTo=function(){this.scrollTop+=200;};check(()=>assert.equal(run(1).kind,'STOP'));
root.scrollHeight=100;root.scrollTop=0;check(()=>assert.equal(run().kind,'END'));check(()=>assert.equal(run(1,0,1000).kind,'STOP'));
// Nested scroll container, document not scrollable.
list.scrollHeight=1000;check(()=>assert.equal(run(1).top,45));check(()=>assert.equal(root.scrollTop,0));
console.log(`${n}/${n} bounded foreground unit sweep checks PASS`);
