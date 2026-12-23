'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const {webcrypto,createHash} = require('node:crypto');
const settled = () => new Promise(resolve => setImmediate(resolve));

const source = fs.readFileSync('app/src/main/assets/r73_bulk_capture.js','utf8');
const url = 'https://bfrevive.net/companion/api/profile';

function setup(pathname = '/my-summoner/items', key = '') {
  class Response {
    constructor(url, body, status = 200) {
      this.url = url;
      this.status = status;
      this.promise = Promise.resolve(body);
      this.headers = new Map([['Retry-After','180']]);
    }
    json() { return this.promise; }
  }
  let visible = true;
  const root = {Response, crypto:webcrypto, location:{origin:'https://bfrevive.net',pathname,search:'',hash:''},
    document:{getElementById:() => visible ? {textContent:'Items'} : null,querySelector:() => ({})}};
  root.top = root;
  const original = Response.prototype.json;
  vm.runInNewContext(source.replace('__BF_INSTALL_KEY__',key),{window:root,URL,TextEncoder});
  return { root, Response, original, hide:() => { visible = false; }, show:() => { visible = true; } };
}

function profile(units) {
  return {ok:true,data:{
    units, items:[{item_id:718, type:6, owned:4, stock:1, worn:3, name:'Example'}],
    squads:[{deck_type:1,number:3,slots:[null,{user_unit_id:4,leader:true}]}],
    player:{friend_id:'private-identity',unit_box:{used:units.length,capacity:5000}},
    currencies:{gems:0,brave_points:{available:2},vortex_keys:[{id:3,count:9}]},
    token:'do-not-capture'
  }};
}

test('large profile keeps duplicate species separate and only transfers allowlisted fields',async () => {
  const {root,Response,original} = setup();
  const copies = Array.from({length:2882},(_,i) => ({user_unit_id:i+1,unit_id:100,
    type:'Anima',level:150,locked:false,imps:{hp:0},sp:{spent:25,options:[{skills:[19,20]}]},
    sphere_by_slot:[null,718],unknown:{password:'private'},session_id:'do-not-capture'}));
  const res = new Response(url,profile(copies));
  assert.equal(res.json(),res.promise);
  await res.promise;
  await settled();
  const output = root.__bfBulkCapture.take();
  assert.equal(output.code,'READY');
  assert.equal(output.units.length,2882);
  assert.equal(output.units[3].id,'4');
  assert.equal(output.units[3].fields.unit_id,'100');
  assert.equal(output.units[3].fields.imp_hp,'0');
  assert.equal(output.units[3].fields.sp_skill_ids,'19,20');
  assert.equal(output.units[3].fields.sphere_by_slot,'empty,718');
  assert.equal(output.items[0].fields.stock,'1');
  assert.equal(output.squads[0].fields.slot_2_copy_id,'4');
  assert.equal(output.account.gems,'0');
  assert.equal(output.account.vortex_keys,'3:9');
  assert.doesNotMatch(JSON.stringify(output),/do-not-capture|private|friend_id|slot_1_copy_id/);
  assert.equal(Response.prototype.json,original);
});

test('duplicate owned IDs or incomplete box count fail closed',async () => {
  for (const [copies,expected,code] of [
    [[{user_unit_id:4,unit_id:100},{user_unit_id:'4',unit_id:101}],2,'COPY_ID'],
    [[{user_unit_id:4,unit_id:100}],2,'UNIT_COUNT']
  ]) {
    const {root,Response} = setup();
    const body = profile(copies);
    body.data.player.unit_box.used = expected;
    await new Response(url,body).json();
    assert.equal(root.__bfBulkCapture.take().code,code);
  }
});

test('Items readiness, route and envelope are enforced',async () => {
  const wrong = setup('/my-summoner/units');
  assert.equal(wrong.root.__bfBulkCapture,undefined);
  const {root,Response,hide,show} = setup();
  hide();
  await new Response(url + '?extra=1',profile([{user_unit_id:4,unit_id:100}])).json();
  assert.equal(root.__bfBulkCapture.take(),null);
  await new Response(url,profile([{user_unit_id:4,unit_id:100}])).json();
  assert.equal(root.__bfBulkCapture.take(),null);
  show();
  await settled();
  assert.equal(root.__bfBulkCapture.take().code,'READY');
  const bad = setup();
  await new bad.Response(url,{ok:false,data:profile([]).data}).json();
  assert.equal(bad.root.__bfBulkCapture.take().code,'PROFILE_SHAPE');
});

test('429 on any companion read clears pending data and retains Retry-After',async () => {
  const {root,Response,original} = setup();
  await new Response(url,profile([{user_unit_id:4,unit_id:100}])).json();
  await new Response('https://bfrevive.net/companion/api/home',{},429).json();
  const result = root.__bfBulkCapture.take();
  assert.equal(result.code,'HTTP_429');
  assert.equal(result.retryAfter,'180');
  assert.equal(result.units,undefined);
  assert.equal(Response.prototype.json,original);
});

test('cancellation suppresses pending materialization and preserves the site parser',async () => {
  const {root,Response,original} = setup();
  const parsed = new Response(url,profile([{user_unit_id:4,unit_id:100}])).json();
  root.__bfBulkCapture.stop();
  await parsed;
  assert.equal(root.__bfBulkCapture,undefined);
  assert.equal(Response.prototype.json,original);
});


test('the opaque account scope uses the installation key and transfers no friend ID',async () => {
  const key = 'a'.repeat(64), {root,Response} = setup('/my-summoner/items',key);
  const data = profile([{user_unit_id:4,unit_id:100}]);
  data.data.player.friend_id = 1234567;
  await new Response(url,data).json();
  let captured;
  for (let i = 0; i < 40 && !captured; i++) {
    await new Promise(resolve => setTimeout(resolve,5));
    captured = root.__bfBulkCapture.take();
  }
  assert.equal(captured.scope,'bulk-' + createHash('sha256').update('bf-revived-sync-account-v1:' + key + ':1234567').digest('hex'));
  assert.doesNotMatch(JSON.stringify(captured),/1234567|friend_id/);
});


test('server-schema candidates report only allowlisted presence counts, never raw values',async () => {
  const {root,Response} = setup();
  const data = profile([{user_unit_id:4,unit_id:100,omni_level:3,fe_sp:0,fe_used_sp:100,fe_skill_info:'private-candidate',extra_passive_skill_id2:null,add_extra_passive_skill_id:0}]);
  await new Response(url,data).json();await settled();
  const output=root.__bfBulkCapture.take();
  assert.equal(output.candidateCounts.omni_level,1);
  assert.equal(output.candidateCounts.fe_sp,1);
  assert.equal(output.candidateCounts.extra_passive_skill_id2,0);
  assert.equal(output.candidateCounts.add_extra_passive_skill_id,1);
  assert.equal(output.units[0].fields.omni_boost,'3');
  assert.doesNotMatch(JSON.stringify(output),/private-candidate/);
});


test('R83 maps validated Omni levels, rejects conflicts and never invents zero',async () => {
  const {root,Response}=setup();
  const variants=[{omni_level:0},{omni_level:1},{omni_level:'2'},{omni_level:3},{omni_level:3,omni_boost:'3'},{omni_level:3,omni_boost:2},{omni_level:4},{omni_level:-1},{omni_level:1.5},{omni_level:'03'},{omni_level:true},{omni_level:null,omni_boost:3},{},{omni_boost:2}];
  await new Response(url,profile(variants.map((v,i)=>({user_unit_id:i+1,unit_id:100,...v})))).json();await settled();
  const output=root.__bfBulkCapture.take();
  assert.deepEqual(Array.from(output.units,u=>u.fields.omni_boost),['0','1','2','3','3',undefined,undefined,undefined,undefined,undefined,undefined,undefined,undefined,'2']);
});


test('R85 detail diagnostics count only candidate shapes and never export their values',async()=>{
  const {root,Response}=setup();
  const copies=[{user_unit_id:1,unit_id:100,elgif:{secret:'private-elgif'},extra_skill_id:7,sp:{options:[{skills:[{id:5,secret:'private-skill'}]}]}},
    {user_unit_id:2,unit_id:100,sp:{options:[{skills:[1,2]}]}}];
  await new Response(url,profile(copies)).json();await settled();
  const out=root.__bfBulkCapture.take();
  assert.equal(out.detailCounts.elgif,1);
  assert.equal(out.detailCounts.extra_skill_id,1);
  assert.equal(out.detailCounts.sp_object,2);
  assert.equal(out.detailCounts.sp_options_array,2);
  assert.equal(out.detailCounts.sp_skill_objects,1);
  assert.equal(out.detailCounts.sp_skill_scalar_ids,1);
  assert.equal(out.units[0].fields.elgif_id,undefined);
  assert.equal(out.units[0].fields.sp_skill_ids,undefined);
  assert.equal(out.units[1].fields.sp_skill_ids,'1,2');
  assert.doesNotMatch(JSON.stringify(out),/private-elgif|private-skill/);
});

test('DBB arrays stay count-only and untrusted partner values are discarded',async () => {
  const {root,Response}=setup();
  const body=profile([{user_unit_id:4,unit_id:100,dbb_unlocked:false,bonded_user_unit_id:'private-bond'},
    {user_unit_id:5,unit_id:101,dbb_unlocked:null}]);
  body.data.dbb_info=[{user_unit_id:4,bonded_user_unit_id:'private-bond'}];
  body.data.dbb_level_info=[]; body.data.dbb_mst={wrong:'shape'};
  body.data.keTrog0p=[{secret:'private-recipe'}];
  await new Response(url,body).json();await settled();
  const result=root.__bfBulkCapture.take();
  assert.equal(result.units[0].fields.dbb_unlocked,'false');
  assert.equal(result.units[1].fields.dbb_unlocked,undefined);
  assert.deepEqual(JSON.parse(JSON.stringify(result.dbbCounts)),{unit_unlocked:1,unit_partner:1,profile_info:1,profile_levels:1,profile_master:0,profile_recipes:1});
  assert.doesNotMatch(JSON.stringify(result),/private-bond|private-recipe|bonded_user_unit_id/);
});

test('captures only explicit per-copy dual_bb booleans without inferring bond state', async () => {
  const {root, Response} = setup();
  const rows = [{dual_bb:true}, {dual_bb:false}, {}, {dual_bb:null},
    {dual_bb:'false'}, {dual_bb:1}, {dual_bb:{unlocked:true}},
    {dbb_unlocked:true, bonded_user_unit_id:10}];
  await new Response(url, profile(rows.map((row, i) => ({
    user_unit_id: i + 1, unit_id: 100, ...row
  })))).json();
  await settled();

  const output = root.__bfBulkCapture.take();
  assert.equal(output.code, 'READY');
  assert.deepEqual(Array.from(output.units, unit => unit.fields.dual_bb),
    ['true', 'false', undefined, undefined, undefined, undefined, undefined, undefined]);
  assert.ok(output.units.every(unit => !('bonded_user_unit_id' in unit.fields)));
});

test('R264 explicit detail IDs preserve copy identity and reject conflicting or partial aliases',async()=>{
  const {root,Response}=setup();
  const rows=[
    {elgif:{id:'42',secret:'private'},sp:{options:[{skills:[{skill_id:7,selected:true},8]}]},dbb_unlocked:true,bonded_user_unit_id:2},
    {elgif_id:1,elgif:{id:2},sp:{options:[{skills:[{skill_id:2,id:3},9]}]},dbb_unlocked:true,bonded_user_unit_id:2},
    {extra_skill_id:1,sp:{options:[{skills:[{skill_id:3,selected:false}]}]},dbb_unlocked:'true',bonded_user_unit_id:1},
    {elgif:{elgif_id:6},dbb_unlocked:true,bonded_user_unit_id:999},
    {elgif_id:'007',dbb_unlocked:false,bonded_user_unit_id:1}
  ];
  await new Response(url,profile(rows.map((r,i)=>({user_unit_id:i+1,unit_id:99,...r})))).json();await settled();
  const result=root.__bfBulkCapture.take();
  assert.equal(result.code,'READY');
  const values=k=>Array.from(result.units,u=>u.fields[k]);
  assert.deepEqual(values('elgif_id'),['42',undefined,undefined,'6',undefined]);
  assert.deepEqual(values('dbb_partner_copy_id'),['2',undefined,undefined,undefined,undefined]);
  assert.deepEqual(values('sp_skill_ids'),['7,8',undefined,undefined,undefined,undefined]);
  assert.equal(result.units[2].fields.dbb_unlocked,undefined);
  assert.doesNotMatch(JSON.stringify(result),/private/);
});

test('R265 explicit selections, nested bonds and account aliases require agreement',async()=>{
  const {root,Response}=setup();
  const body=profile([
    {user_unit_id:1,unit_id:7,sp:{selected_skill_ids:[2,3]},dbb:{unlocked:true,bonded_user_unit_id:2},equipped_elgif_id:42},
    {user_unit_id:2,unit_id:7,sp:{selected_skill_ids:[4],options:[{skills:[3]}]},dbb:{unlocked:false},dbb_unlocked:true,equipped_elgif_id:8,elgif_id:9},
    {user_unit_id:3,unit_id:7,sp:{selected_skill_ids:[]},dbb:{unlocked:true,bonded_user_unit_id:4}},
    {user_unit_id:4,unit_id:7,sp:{selected_skill_ids:[3,null]},dbb:{unlocked:true,bonded_user_unit_id:3},bonded_user_unit_id:1}
  ]);
  Object.assign(body.data.player,{gems:9,zel:0});
  await new Response(url,body).json();await settled();
  const r=root.__bfBulkCapture.take(),[a,b,c,d]=r.units.map(u=>u.fields);
  assert.equal(a.sp_skill_ids,'2,3');assert.equal(a.dbb_partner_copy_id,'2');assert.equal(a.elgif_id,'42');
  for(const k of ['sp_skill_ids','sp_selected_count','dbb_unlocked','elgif_id'])assert.equal(b[k],undefined);
  assert.equal(c.sp_selected_count,'0');assert.equal(d.sp_selected_count,undefined);assert.equal(d.dbb_partner_copy_id,undefined);
  assert.equal(r.account.gems,undefined);assert.equal(r.account.zel,'0');
});

test('R266 explicit unit and raid aliases preserve zero and suppress conflicts',async()=>{
  const {root,Response}=setup();
  const body=profile([
    {user_unit_id:1,unit_id:9,sp_spent:0,selected_sp_skill_ids:[7,8],equipped_elgif:{id:35},dbb:{unlocked:true,partner_user_unit_id:2}},
    {user_unit_id:2,unit_id:9,sp_spent:1,sp:{spent:2,selected_skill_ids:[]},selected_sp_skill_ids:[7],elgif_id:1,equipped_elgif:{id:2},dbb:{unlocked:true,partner_user_unit_id:88}},
    {user_unit_id:3,unit_id:9,selected_sp_skill_ids:[],sp_max:120,sp_available:0}
  ]);
  body.data.player.raid={rank:3,class:0};body.data.player.raid_rank=2;
  await new Response(url,body).json();await settled();
  const r=root.__bfBulkCapture.take(),[a,b,c]=r.units.map(x=>x.fields);
  assert.equal(a.sp_spent,'0');assert.equal(a.sp_skill_ids,'7,8');assert.equal(a.elgif_id,'35');assert.equal(a.dbb_partner_copy_id,'2');
  for(const k of ['sp_spent','sp_skill_ids','sp_selected_count','elgif_id','dbb_partner_copy_id'])assert.equal(b[k],undefined);
  assert.equal(c.sp_selected_count,'0');assert.equal(c.sp_available,'0');assert.equal(c.sp_max,'120');
  assert.equal(r.account.raid_rank,undefined);assert.equal(r.account.raid_class,'0');
});

test('squad detail coverage distinguishes absent, empty, and equipped copies',async()=>{
  async function read(extra){
    const {root,Response}=setup();
    await new Response(url,profile([{user_unit_id:4,unit_id:840688,level:150,sphere_slots:2,...extra}])).json();
    await settled();
    return root.__bfBulkCapture.take();
  }
  assert.equal((await read({})).incompleteSquad,true);
  assert.equal((await read({sp_spent:0,sphere_by_slot:[null,null]})).incompleteSquad,false);
  assert.equal((await read({sp_spent:100,sphere_by_slot:[819270,null]})).incompleteSquad,true);
  const full=await read({sp_spent:100,selected_sp_skill_ids:[7,8],sphere_by_slot:[819270,null]});
  assert.equal(full.incompleteSquad,false);
  assert.equal(full.units[0].fields.sphere_by_slot,'819270,empty');
});

test('assigned zero and empty build is flagged without inventing selected skills',async()=>{
  for (const [id,spent,gear,flag] of [[4,0,[null,null],true],[4,0,[718,null],false],[4,100,[null,null],false],[5,0,[null,null],false]]) {
    const {root,Response}=setup();
    await new Response(url,profile([{user_unit_id:id,unit_id:840688,level:150,sphere_slots:2,
      sp_spent:spent,sphere_by_slot:gear}])).json();
    await settled();
    const output=root.__bfBulkCapture.take();
    assert.equal(output.reviewEmptyBuild,flag);
    assert.equal(output.units[0].fields.sp_spent,String(spent));
    assert.equal(output.units[0].fields.sp_skill_ids,undefined);
  }
});

test('Joppe SP exception preserves evidence, equipment checks and other squad warnings',async()=>{
  async function read(fields,other=false){
    const {root,Response}=setup();
    const rows=[{user_unit_id:4,unit_id:990006,level:150,sphere_slots:2,sphere_by_slot:[718,null],...fields}];
    if(other)rows.push({user_unit_id:5,unit_id:840688,level:150,sphere_slots:2,sphere_by_slot:[718,null]});
    const body=profile(rows);
    if(other)body.data.squads[0].slots.push({user_unit_id:5});
    await new Response(url,body).json();await settled();
    return root.__bfBulkCapture.take();
  }
  const missing=await read({});
  assert.equal(missing.incompleteSquad,false);
  assert.equal(missing.units[0].fields.sp_spent,undefined);
  assert.equal(missing.units[0].fields.sphere_by_slot,'718,empty');
  assert.equal((await read({sp_spent:0,sphere_by_slot:[null,null]})).reviewEmptyBuild,false);
  assert.equal((await read({sp_spent:100})).incompleteSquad,false);
  assert.equal((await read({sp_spent:100,selected_sp_skill_ids:[7,8]})).units[0].fields.sp_skill_ids,'7,8');
  assert.equal((await read({sphere_by_slot:[718]})).incompleteSquad,true);
  assert.equal((await read({},true)).incompleteSquad,true);
});
