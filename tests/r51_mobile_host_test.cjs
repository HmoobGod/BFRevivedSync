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
test('mobile fraction stays inside bounded overlap step',()=>{const f=fixture();assert.equal(command(f.doc,'advance',0,150,0.60).top,60);assert.equal(command(f.doc,'advance',60,150,0.20).top,80);assert.equal(command(f.doc,'advance',80,150,0.90).code,'INVALID_STEP');assert.equal(f.pane.scrollTop,80);});
test('recovery seeks a smaller overlapping window only from fresh geometry',()=>{const f=fixture();assert.equal(command(f.doc,'advance',0,150,0.60).top,60);assert.equal(command(f.doc,'recover',60,149,30).top,30);assert.equal(command(f.doc,'recover',60,150,15).code,'STALE_GEOMETRY');assert.equal(command(f.doc,'recover',30,150,30).code,'INVALID_RECOVERY');assert.equal(command(f.doc,'recover',30,150,-1).code,'INVALID_RECOVERY');assert.equal(f.pane.scrollTop,30);});
test('recovery cannot cross origin, filter or rate limit gates',()=>{for(const [state,code] of [['filtered','COUNT_OR_FILTER'],['rate','RATE_LIMITED'],['dialog','DIALOG_OPEN']]){const f=fixture();f.set('top',60);f.set(state,true);assert.equal(command(f.doc,'recover',60,150,30).code,code);assert.equal(f.pane.scrollTop,60);}});
