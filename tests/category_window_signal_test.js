const fs=require('fs'),vm=require('vm'),assert=require('assert');
const script=fs.readFileSync('app/src/main/assets/category_window_signal.js','utf8');let n=0,now=0;function check(f){f();n++;}
const el=(text,related=false)=>({nodeType:1,innerText:text,getClientRects:()=>[{}],closest:s=>s.includes('form,input')?null:related?{}:null,matches:()=>related,querySelector:()=>null});
let heading=el('Items',true),body=el('',false),tab=el('Materials 24',true),unrelated=el('other'),handler=null,active=null,disconnects=0,adds=0;
const document={body,querySelectorAll:s=>s.startsWith('h1')?[heading]:[tab]};
const window={addEventListener(n,f,o){assert.equal(n,'scroll');assert(o.passive&&o.capture);handler=f;adds++;},removeEventListener(n,f,c){assert.equal(f,handler);assert(c);handler=null;}};
class MO{constructor(cb){this.cb=cb;}observe(t,o){assert.equal(t,document.body);assert(o.attributeFilter.includes('aria-selected'));active=this;}disconnect(){disconnects++;if(active===this)active=null;}}
const location={origin:'https://bfrevive.net',pathname:'/my-summoner/fixture'};
const ctx=vm.createContext({document,window,location,MutationObserver:MO,Symbol,Date:{now:()=>now},getComputedStyle:()=>({visibility:'visible',display:'block'})});
const run=(stop=false)=>vm.runInContext(script.replace('false /* R42_STOP */',String(stop)),ctx);
check(()=>assert.equal(run(),0));now=650;check(()=>assert.equal(run(),1));check(()=>assert.equal(run(),0));check(()=>assert.equal(adds,1));
active.cb([{type:'attributes',target:tab}]);now=1000;check(()=>assert.equal(run(),0));now=1300;check(()=>assert.equal(run(),1));check(()=>assert.equal(run(),0));
active.cb([{type:'attributes',target:unrelated}]);now=2000;check(()=>assert.equal(run(),0));
active.cb([{type:'childList',target:body,addedNodes:[tab],removedNodes:[]}]);now=2650;check(()=>assert.equal(run(),1));
handler({target:tab});now=3000;check(()=>assert.equal(run(),0));handler({target:tab});now=3650;check(()=>assert.equal(run(),1));
handler({target:unrelated});now=4500;check(()=>assert.equal(run(),0));
heading=el('Units',true);check(()=>assert.equal(run(),0));check(()=>assert.equal(active,null));check(()=>assert.equal(handler,null));
heading=el('Account',true);check(()=>assert.equal(run(),0));now=5150;check(()=>assert.equal(run(),1));check(()=>assert.equal(run(true),0));check(()=>assert.equal(active,null));
location.origin='https://other.example';check(()=>assert.equal(run(),0));check(()=>assert.equal(disconnects,2));
console.log(`${n}/${n} passive category window checks PASS`);
