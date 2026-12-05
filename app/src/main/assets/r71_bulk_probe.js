/* R71: foreground metadata-only passive observer. No network requests. */
(function installBulkProbe(root) {
  'use strict';
  const key='__bfR71BulkProbe', origin='https://bfrevive.net';
  const inPage=()=>root.location.origin===origin && root.location.pathname.startsWith('/my-summoner/');
  if (!inPage() || !root.Response || typeof root.Response.prototype.json!=='function' || root[key]) return 0;
  const fields=['user_unit_id','unit_id','level','type','typing','rarity','locked','bb','sbb','bb_level','sbb_level','imps','sp','sphere_by_slot','spheres','elgif','elgif_id','omni','omni_boost','evolution'];
  const owns=(o,k)=>Object.prototype.hasOwnProperty.call(o,k);
  const obj=o=>o!==null && typeof o==='object' && !Array.isArray(o);
  const shape=v=>v===null?'nulls':Array.isArray(v)?'arrays':obj(v)?'objects':typeof v==='number'?'numbers':typeof v==='string'?'strings':typeof v==='boolean'?'booleans':'other';
  const id=v=>typeof v==='number'&&Number.isSafeInteger(v)&&v>0?String(v):typeof v==='string'&&/^[1-9][0-9]{0,39}$/.test(v)?v:null;
  const stats=()=>({missing:0,nulls:0,arrays:0,objects:0,numbers:0,strings:0,booleans:0,other:0,emptyArrays:0,emptyObjects:0,zero:0,emptyStrings:0,slotNulls:0,slotZero:0});
  function observe(s,row,k) {
    if(!obj(row)||!owns(row,k)){s.missing++;return;}
    const v=row[k];s[shape(v)]++;
    if(v===0)s.zero++;
    if(v==='')s.emptyStrings++;
    if(Array.isArray(v)&&v.length===0)s.emptyArrays++;
    if(obj(v)&&Object.keys(v).length===0)s.emptyObjects++;
    if((k==='sphere_by_slot'||k==='spheres') && (Array.isArray(v)||obj(v))){
      const keys=Object.keys(v);
      if(keys.length<=32)for(const p of keys){if(v[p]===null)s.slotNulls++;if(v[p]===0)s.slotZero++;}
    }
  }
  function summarize(body,kind) {
    // The deployed client consumes {ok: true, data: ...} for successful reads.
    if(!obj(body)||body.ok!==true||!obj(body.data))return {recognized:0};
    const data=body.data, out={recognized:0,envelope:1};
    const used=(kind==='box'?data.unit_box:data.player?.unit_box)?.used;
    if(Number.isSafeInteger(used)&&used>=0&&used<=20000)out.expected=used;
    if(kind==='box'){
      for(const k of ['columns','names','rows'])if(Array.isArray(data[k]))out[k]=data[k].length;
      if(!Array.isArray(data.columns)||!Array.isArray(data.rows))return out;
      if(data.rows.length>20000){out.tooLarge=1;return out;}
      if(data.columns.length>128||data.columns.filter(k=>k==='user_unit_id').length!==1)return out;
      const copyColumn=data.columns.indexOf('user_unit_id');
      out.recognized=1;out.invalid=0;out.duplicates=0;
      const ids=new Set();
      for(const row of data.rows){
        const value=Array.isArray(row)&&row.length===data.columns.length?id(row[copyColumn]):null;
        if(value===null)out.invalid++;else if(ids.has(value))out.duplicates++;else ids.add(value);
      }
      out.unique=ids.size;
      return out;
    }
    for(const k of ['items','squads'])if(owns(data,k)){
      const v=data[k];out[k]={arrays:Array.isArray(v)?1:0,objects:obj(v)?1:0,nulls:v===null?1:0};
      if(Array.isArray(v))out[k].rows=v.length;
      if(obj(v))out[k].rows=Object.keys(v).length;
    }
    if(!Array.isArray(data.units))return out;
    const rows=data.units;out.rows=rows.length;
    if(rows.length>20000){out.tooLarge=1;return out;}
    out.recognized=1;out.unique=0;out.invalid=0;out.duplicates=0;
    const ids=new Set();out.fields={};
    for(const k of fields)out.fields[k]=stats();
    for(const row of rows){
      const value=obj(row)&&owns(row,'user_unit_id')?id(row.user_unit_id):null;
      if(value===null)out.invalid++;else if(ids.has(value))out.duplicates++;else ids.add(value);
      for(const k of fields)observe(out.fields[k],row,k);
    }
    out.unique=ids.size;
    return out;
  }
  const proto=root.Response.prototype, original=proto.json;
  let active=true,timer,report={profileSeen:0,boxSeen:0,stopped:0};
  function halt(code){
    if(!active)return;
    active=false;report.stopped=code;
    if(proto.json===wrapped)proto.json=original;
    if(timer!==undefined)root.clearTimeout(timer);
  }
  function wrapped(...args){
    const response=this, promise=original.apply(response,args);
    try {
      if(!active||!inPage())return promise;
      const url=new root.URL(response.url);
      if(url.origin!==origin||url.username||url.password||response.redirected||!url.pathname.startsWith('/companion/api/'))return promise;
      if(response.status===429||response.status===401||response.status===403){halt(response.status);return promise;}
      // Exact deployed paths. Never issue a request or clone the response.
      const kind=url.pathname==='/companion/api/profile'?'profile':url.pathname==='/companion/api/box'?'box':null;
      if(!kind||url.search||url.hash||response.status!==200)return promise;
      promise.then(body=>{
        if(!active||!inPage())return;
        try{report[kind+'Seen']++;report[kind]=summarize(body,kind);}catch(_){}
      },()=>{});
    }catch(_){}
    return promise;
  }
  const controller={finish(){halt(1);const result=report;report={profileSeen:0,boxSeen:0,stopped:1};if(root[key]===controller)delete root[key];return result;},stop(){halt(2);report={profileSeen:0,boxSeen:0,stopped:2};if(root[key]===controller)delete root[key];}};
  try{
    root[key]=controller;proto.json=wrapped;
    if(proto.json!==wrapped){controller.stop();return 0;}
    timer=root.setTimeout(()=>halt(3),180000);
    return 1;
  }catch(_){controller.stop();return 0;}
})(window);
