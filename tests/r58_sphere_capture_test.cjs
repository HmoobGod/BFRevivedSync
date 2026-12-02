const test=require('node:test'),assert=require('node:assert/strict');
const {read,parseText}=require('../app/src/main/assets/r58_sphere_capture.js');
const base='Test Sphere\n\nSphere · 7★\n\nBoosts Atk\n\nHeld\nHeld 2\nWorn\nWorn 1\nFree\nFree 1\nWorn by\nSuits in Squad 1\nAdvice';
function doc(raw=base,options={}){
 const nodes=[];
 const make=(text,pos,href,hidden=false)=>({innerText:text,getClientRects:()=>hidden?[]:[{}],closest:()=>null,contains:()=>false,compareDocumentPosition:o=>pos<o.pos?4:2,pos,getAttribute:k=>k==='href'?href:null});
 const start=make('Worn by',2),end=make('Suits in Squad 1',5),a=make('',3,'/my-summoner/units/123'),recommend=make('',6,'/my-summoner/units/999');
 const links=options.none?[recommend]:options.duplicate?[a,make('',4,'/my-summoner/units/123'),recommend]:options.hidden?[make('',3,'/my-summoner/units/123',true),recommend]:[a,recommend];
 const d=make(raw,0);d.querySelectorAll=s=>s==='*'?(options.ambiguous?[start,make('Worn by',1),end,...links]:[start,end,...links]):links;
 return {location:{origin:options.origin||'https://bfrevive.net',pathname:'/my-summoner/items',search:'',hash:''},querySelector:s=>options.auth?{}:null,querySelectorAll:s=>options.noDialog?[]:[d]};
}
test('scope excludes recommendations',()=>{let r=read(doc());assert.equal(r.ok,true);assert.deepEqual(r.rows.map(x=>x.wearer_copy_id).filter(Boolean),['123']);assert.equal(r.rows[0].sphere_held_count,'2')});
test('explicit no-wear does not infer zero count',()=>{let r=read(doc(base.replace('Worn\nWorn 1\nFree\nFree 1\n','').replace('Worn by\n','Worn by\nNo unit wears it.\n'),{none:true}));assert.equal(r.ok,true);assert.equal(r.rows[0].sphere_evidence,'explicit_no_wear');assert.equal(r.rows[0].sphere_worn_count,undefined);assert.equal(r.rows.length,1)});
test('rejects unsupported or ambiguous evidence',()=>{for(const [opts,code] of [[{origin:'https://evil.invalid'},'WRONG_ROUTE'],[{auth:true},'AUTH_REQUIRED'],[{noDialog:true},'NO_DIALOG'],[{duplicate:true},'WEARER_LINK_AMBIGUOUS'],[{hidden:true},'WEARER_LINK_AMBIGUOUS'],[{ambiguous:true},'WEARER_SCOPE_UNKNOWN']])assert.equal(read(doc(base,opts)).code,code);assert.equal(read(doc(base.replace('Free 1','Free 2'))).ok,false);assert.equal(read(doc(base.replace('Worn by','Unknown heading'))).ok,false);assert.equal(read(doc(base,{none:true})).ok,false)});
test('text validation',()=>{assert.ok(parseText(base));assert.equal(parseText(base.replace('Held 2','Held 2\nHeld 2')),null);assert.equal(parseText(base.replace('Test Sphere','password')),null);assert.equal(parseText(base.replace('Sphere · 7★','Item')),null)});
