const fs=require('fs'),vm=require('vm'),assert=require('assert');
const script=fs.readFileSync('app/src/main/assets/detail_evidence.js','utf8');let n=0;
function node(text,tag='DIV',children=[],opts={}){let e={innerText:text,tagName:tag,children,getClientRects:()=>opts.hidden?[]:[{}],closest:()=>opts.form?{}:null,querySelector:()=>opts.unsafe?{}:null};for(const c of children)c.parentElement=e;return e;}
function run(nodes,loc={origin:'https://bfrevive.net',pathname:'/my-summoner/fixture'}){return vm.runInNewContext(script,{location:loc,document:{querySelectorAll:()=>nodes},getComputedStyle:()=>({visibility:'visible',display:'block'})});}
function check(f){f();n++;} const hp=node('HP','SPAN'), val=node('9,999','SPAN'), box=node('HP 9,999','DIV',[hp,val]);const data=run([hp,val,box]);
check(()=>assert.equal(data.kind,'evidence'));check(()=>assert.equal(data.fields.hp,'9,999'));check(()=>assert(data.samples.some(s=>s.label==='HP'&&s.depth===1&&s.shape==='HP NUM_GROUPED')));check(()=>assert(!JSON.stringify(data.samples).includes('9,999')));check(()=>assert.equal(run([node('HP 123'),node('HP 456')]).fields.hp,undefined));check(()=>assert(run([node('HP 123'),node('HP 456')]).conflicts.includes('hp')));check(()=>assert.equal(run([node('SP 10 / 100')]).fields.sp,'10/100'));check(()=>assert.equal(run([node('SBB Lv. 10')]).fields.sbb_level,'10'));check(()=>assert.equal(run([node('Type: Anima')]).fields.type,'Anima'));check(()=>assert.equal(run([node('HP + 12% damage')]).fields.hp,undefined));check(()=>assert.equal(run([node('HP 123','DIV',[],{hidden:true})]).fields.hp,undefined));
check(()=>assert.equal(run([node('HP 123','DIV',[],{form:true})]).fields.hp,undefined));check(()=>assert.equal(run([node('HP 123','DIV',[],{unsafe:true})]).fields.hp,undefined));check(()=>assert.equal(run([]).reason,'no_recognized_labels'));check(()=>assert.equal(run([],{origin:'https://evil.test',pathname:'/my-summoner/'}),null));check(()=>assert.equal(run([],{origin:'https://bfrevive.net',pathname:'/units/'}),null));
const privateData=run([node('HP password example@example.com https://private.test/secret 12345678')]);check(()=>assert(!JSON.stringify(privateData).includes('secret')&&!JSON.stringify(privateData).includes('12345678')&&!JSON.stringify(privateData).includes('example')));check(()=>assert(privateData.samples.every(s=>s.shape.split(' ').length<=32)));check(()=>assert.equal(run(Array(30001).fill(hp)).reason,'node_limit'));check(()=>assert(run(Array(100).fill(hp)).samples.length<=4));check(()=>assert.equal(run([node('HP 9,99')]).fields.hp,undefined));check(()=>assert.equal(run([node('LV. MAX')]).fields.level,'MAX'));
// R13: synthetic values, nested SPAN/SPAN based on owner R12 report.
function spanPair(label,value){const inner=node(label+' '+value,'SPAN');const outer=node(label+' '+value,'SPAN',[inner]);return [inner,outer];}
const corePairs=[['HP','9,999'],['ATK','2,222'],['DEF','3,333'],['REC','4,444'],['COST','60'],['LEVEL','120']];
const actualLayout=corePairs.flatMap(([label,value])=>spanPair(label,value));
const partial=run(actualLayout);
check(()=>assert.equal(Object.keys(partial.partialFields).length,6));
check(()=>assert.equal(partial.partialFields.hp,'9,999'));
check(()=>assert.equal(partial.partialFields.level,'120'));
check(()=>assert.equal(partial.partialFields.cost,'60'));
check(()=>assert.equal(run(actualLayout.slice(0,-2)).partialFields,undefined));
check(()=>assert.equal(run(corePairs.map(([l,v])=>node(l+' '+v,'DIV'))).partialFields,undefined));
check(()=>assert.equal(run([...actualLayout,node('HP 5,555')]).partialFields,undefined));
check(()=>assert.equal(run([...actualLayout,node('Level 99')]).partialFields,undefined));
check(()=>assert.equal(run([...actualLayout,node('SP spent 10 of 100','SPAN')]).partialFields.sp,undefined));
check(()=>assert.equal(run([...actualLayout,node('+100 imp','SPAN')]).partialFields.hp_imps,undefined));
check(()=>assert.equal(run([...actualLayout,node('BB Lv.','B')]).partialFields.bb_level,undefined));
check(()=>assert.equal(run([...actualLayout,node('Type: Anima')]).partialFields.type,undefined));
check(()=>assert.equal(run([...actualLayout,node('SP 10 / 100')]).partialFields.sp,undefined));
check(()=>assert.equal(run([...actualLayout,node('HP 9,999')]).partialFields.hp,'9,999'));
check(()=>assert.equal(run([...actualLayout,node('HP 1','SPAN',[],{hidden:true})]).partialFields.hp,'9,999'));
check(()=>assert.equal(run([...actualLayout,node('SP 10 / 100'),node('SP 20 / 100')]).partialFields,undefined));
check(()=>assert(!JSON.stringify(partial.samples).includes('9,999')));
check(()=>assert.equal(run(actualLayout,{origin:'https://evil.test',pathname:'/my-summoner/fixture'}),null));
const changedLevel=[...actualLayout.slice(0,-2),...spanPair('LV.','120')];
check(()=>assert.equal(run(changedLevel).partialFields,undefined));
const badParent=actualLayout[0].parentElement;badParent.tagName='DIV';
check(()=>assert.equal(run(actualLayout).partialFields,undefined));badParent.tagName='SPAN';
console.log(`${n}/${n} detail evidence checks PASS`);
