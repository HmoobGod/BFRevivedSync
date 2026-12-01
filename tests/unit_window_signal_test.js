const fs=require('fs'),vm=require('vm'),assert=require('assert');
const script=fs.readFileSync('app/src/main/assets/unit_window_signal.js','utf8');let n=0;function check(f){f();n++;}
const visible=innerText=>({innerText,getClientRects:()=>[{}],closest:()=>null});
let heading=visible('Units'),list=visible(''),nested=visible(''),outer=visible(''),unrelated=visible('');list.contains=t=>t===nested;outer.contains=t=>t===list;nested.contains=()=>false;unrelated.contains=()=>false;
let active=null,adds=0,removes=0,disconnects=0,observations=0,handler=null,options=null,lists=[list];
class MO{constructor(cb){this.cb=cb;}observe(target,opts){active=this;observations++;assert.strictEqual(target,lists[0]);assert(opts.subtree&&opts.childList&&opts.characterData);}disconnect(){disconnects++;if(active===this)active=null;}}
const window={addEventListener(name,fn,opts){assert.equal(name,'scroll');adds++;handler=fn;options=opts;},removeEventListener(name,fn,capture){assert.equal(name,'scroll');assert.equal(capture,true);assert.strictEqual(fn,handler);removes++;handler=null;}};
const document={querySelectorAll:s=>s.startsWith('h1')?[heading]:lists};const location={origin:'https://bfrevive.net',pathname:'/my-summoner/list'};
const ctx=vm.createContext({window,document,location,MutationObserver:MO,Symbol,getComputedStyle:()=>({visibility:'visible',display:'block'})});
const run=(stop=false)=>vm.runInContext(script.replace('false /* R40_STOP */',String(stop)),ctx);
check(()=>assert.equal(run(),1));check(()=>assert.equal(run(),0));check(()=>assert.equal(adds,1));check(()=>assert(options.capture&&options.passive));
handler({target:nested});check(()=>assert.equal(run(),1));check(()=>assert.equal(run(),0));handler({target:outer});check(()=>assert.equal(run(),1));handler({target:unrelated});check(()=>assert.equal(run(),0));active.cb();check(()=>assert.equal(run(),1));check(()=>assert.equal(run(),0));
list=visible('');list.contains=()=>false;lists=[list];check(()=>assert.equal(run(),1));check(()=>assert.equal(disconnects,1));check(()=>assert.equal(adds,2));
location.pathname='/my-summoner/another-list';check(()=>assert.equal(run(),1));check(()=>assert.equal(disconnects,2));
heading=visible('Items');check(()=>assert.equal(run(),0));check(()=>assert.equal(handler,null));check(()=>assert.equal(active,null));
heading=visible('Units');check(()=>assert.equal(run(),1));check(()=>assert.equal(run(true),0));check(()=>assert.equal(handler,null));check(()=>assert.equal(disconnects,4));
location.origin='https://other.test';check(()=>assert.equal(run(),0));check(()=>assert.equal(observations,4));
console.log(`${n}/${n} passive nested-window signal checks PASS`);
