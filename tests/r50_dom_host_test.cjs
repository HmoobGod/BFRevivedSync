'use strict';
const assert=require('node:assert/strict');const {test}=require('node:test');
const base='../app/src/main/assets/';global.BFRSyncDOM=require(base+'my_summoner_extractor.js');const {command}=require(base+'my_summoner_unit_host.js');
function fixture(){
 let top=0,hidden=false,dialog=false,password=false,rate=false,filtered=false,empty=false,stalled=false;
 const visible={getClientRects:()=>[{}],closest:()=>null};
 const link={...visible,getClientRects:()=>hidden?[]:[{}],getAttribute:k=>k==='href'?'/my-summoner/units/12':k==='aria-label'?'Fixture, Omni fire, level 1':null,innerText:'Fixture'};
 const list={...visible,querySelectorAll:()=>empty?[]:[link]};
 const pane={...visible,get innerText(){return rate?'Too many requests':'Units';},get scrollTop(){return top;},scrollHeight:250,clientHeight:100,contains:e=>e===list,scrollTo:({top:v})=>{if(!stalled)top=v;}};
 const doc={location:{origin:'https://bfrevive.net',pathname:'/my-summoner/units',search:'',hash:''},querySelector:s=>s==='#bfc-content'?pane:s.includes('Your units')?list:s.includes('password')&&password?{}:null,querySelectorAll:s=>s.includes('dialog')?(dialog?[visible]:[]):[{innerText:filtered?'Showing 1 of 2':'Showing 2 of 2'}]};
 return {doc,pane,set:(k,v)=>{switch(k){case 'top':top=v;break;case 'hidden':hidden=v;break;case 'dialog':dialog=v;break;case 'password':password=v;break;case 'rate':rate=v;break;case 'filtered':filtered=v;break;case 'empty':empty=v;break;case 'stalled':stalled=v;break;}}};
}
test('exact origin route only, no query or fragment',()=>{for(const [key,value] of [['origin','https://evil.example'],['pathname','/my-summoner/items'],['search','?x=1'],['hash','#x']]){const f=fixture();f.doc.location[key]=value;assert.equal(command(f.doc,'reset').code,'WRONG_ROUTE');}});
test('read copies and exact displayed counts, no hidden storage',()=>{const f=fixture(),r=command(f.doc,'read');assert.equal(r.ok,true);assert.equal(r.total,2);assert.equal(r.rows[0].copyId,'12');assert.equal(r.rows[0].route,'/my-summoner/units/12');assert.ok(r.rows[0].observedAt);});
test('overlapping scroll and guarded geometry, reset',()=>{const f=fixture();assert.equal(command(f.doc,'advance',0,150).top,75);assert.equal(command(f.doc,'advance',0,150).code,'STALE_GEOMETRY');assert.equal(command(f.doc,'advance',75,150).top,150);assert.equal(command(f.doc,'read').bottom,true);assert.equal(command(f.doc,'advance',150,150).code,'AT_BOTTOM');assert.equal(command(f.doc,'reset').top,0);});
test('blocks filtered, hidden, dialog, login, rate limit, empty and stalled pages',()=>{for(const [state,code] of [['hidden','HIDDEN_OR_UNSTABLE_ROWS'],['dialog','DIALOG_OPEN'],['password','AUTH_REQUIRED'],['rate','RATE_LIMITED'],['filtered','COUNT_OR_FILTER'],['empty','NO_ROWS'],['stalled','SCROLL_STALLED']]){const f=fixture();f.set(state,true);assert.equal(command(f.doc,'advance',0,150).code,code);assert.equal(f.pane.scrollTop,0);}});
test('unknown command does not mutate',()=>{const f=fixture();assert.equal(command(f.doc,'click',0,150).code,'UNKNOWN_COMMAND');assert.equal(f.pane.scrollTop,0);});
