const test=require('node:test'), assert=require('node:assert/strict'), vm=require('node:vm'), fs=require('node:fs');
const src=fs.readFileSync('app/src/main/assets/r71_bulk_probe.js','utf8');
function mock(){
 class Response {constructor(url,body,status=200){this.url=url;this.status=status;this.redirected=false;this.promise=Promise.resolve(body);}json(){return this.promise;}}
 let timer;
 const w={location:{origin:'https://bfrevive.net',pathname:'/my-summoner/items'},Response,URL,setTimeout(f){timer=f;return 1;},clearTimeout(){},expire(){timer();}};
 const orig=Response.prototype.json;
 const install=()=>vm.runInNewContext(src,{window:w});
 return {w,orig,install};
}
const profile='https://bfrevive.net/companion/api/profile';
test('2882 copies, field types and null slots, no private values',async()=>{
 const {w,orig,install}=mock();assert.equal(install(),1);
 const rows=Array.from({length:2882},(_,i)=>({user_unit_id:String(i+1),unit_id:17,sp:[4],imps:{hp:5},sphere_by_slot:[null,0],elgif_id:null}));
 const res=new w.Response(profile,{ok:true,data:{units:rows,player:{unit_box:{used:2882}},items:[{}],squads:[{}],token:'SECRET'}});
 assert.equal(res.json(),res.promise);await res.promise;
 const out=w.__bfR71BulkProbe.finish();assert.equal(out.profile.unique,2882);assert.equal(out.profile.expected,2882);assert.equal(out.profile.duplicates,0);assert.equal(out.profile.fields.sphere_by_slot.slotNulls,2882);assert.equal(out.profile.fields.sp.arrays,2882);assert.ok(!JSON.stringify(out).includes('SECRET'));assert.equal(w.Response.prototype.json,orig);
});
test('duplicates and missing IDs do not imply completeness',async()=>{
 const {w,install}=mock();install();await new w.Response(profile,{ok:true,data:{units:[{user_unit_id:1},{user_unit_id:'1'},{user_unit_id:0},{}]}}).json();
 const p=w.__bfR71BulkProbe.finish().profile;assert.equal(p.unique,1);assert.equal(p.invalid,2);assert.equal(p.duplicates,1);assert.equal(p.fields.spheres.missing,4);
});
test('unrelated origin, query, identity, redirect excluded',async()=>{
 const {w,install}=mock();install();for(const u of ['https://example.org/companion/api/profile',profile+'?token=secret','https://bfrevive.net/companion/api/identity'])await new w.Response(u,{units:[]}).json();
 const redirect=new w.Response(profile,{units:[]});redirect.redirected=true;await redirect.json();assert.equal(w.__bfR71BulkProbe.finish().profileSeen,0);
});
test('429 restores original and no further observation',async()=>{
 const {w,orig,install}=mock();install();await new w.Response(profile,{},429).json();await new w.Response(profile,{units:[]}).json();
 const o=w.__bfR71BulkProbe.finish();assert.equal(o.stopped,429);assert.equal(o.profileSeen,0);assert.equal(w.Response.prototype.json,orig);
});
test('timeout suppresses in-flight callback; explicit stop clears state',async()=>{
 const {w,orig,install}=mock();install();const p=new w.Response(profile,{units:[]}).json();w.expire();await p;assert.equal(w.__bfR71BulkProbe.finish().profileSeen,0);assert.equal(w.Response.prototype.json,orig);
 install();w.__bfR71BulkProbe.stop();assert.equal(w.__bfR71BulkProbe,undefined);assert.equal(w.Response.prototype.json,orig);
});
test('box evidence and rejected body preserve site behavior',async()=>{
 const {w,install}=mock();install();await new w.Response('https://bfrevive.net/companion/api/box',{ok:true,data:{columns:['private','user_unit_id'],rows:[[1,12],[2,14]],unit_box:{used:2}}}).json();
 const res=new w.Response(profile,{});res.promise=Promise.reject(new Error('parse'));await assert.rejects(res.json(),/parse/);
 const o=w.__bfR71BulkProbe.finish();assert.equal(o.box.rows,2);assert.equal(o.box.columns,2);assert.equal(o.box.unique,2);assert.equal(o.box.expected,2);assert.ok(!JSON.stringify(o).includes('private'));assert.equal(o.profileSeen,0);
});
test('unknown and failed envelopes are never interpreted as successful inventory',async()=>{
 const {w,install}=mock();install();
 for(const body of [{units:[]},{ok:false,data:{units:[]}}]){
   await new w.Response(profile,body).json();
 }
 assert.equal(w.__bfR71BulkProbe.finish().profile.recognized,0);
});
