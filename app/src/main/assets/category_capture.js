(function(){
 'use strict';
 if(location.origin!=='https://bfrevive.net'||!location.pathname.startsWith('/my-summoner/'))return null;
 const visible=e=>e&&e.getClientRects().length&&getComputedStyle(e).visibility==='visible'&&getComputedStyle(e).display!=='none'&&!e.closest('[hidden],[aria-hidden="true"],form,input,textarea,select,script,style')&&!e.querySelector('form,input,textarea,select,[hidden],[aria-hidden="true"],script,style');
 const text=e=>(e.innerText||'').replace(/\s+/g,' ').trim();
 const safe=s=>s.length>0&&s.length<=256&&!/(?:https?:|www\.|\/my-summoner|[\w.+-]+@[\w.-]+\.[a-z]{2,}|\b(?:password|access token|refresh token|session token|authorization code|api key|cookie)\b)/i.test(s);
 const cats={spheres:'SPHERES',items:'ITEMS',squads:'SQUADS',account:'ACCOUNT'};
 const hs=Array.from(document.querySelectorAll('h1,h2,h3,h4,[role="heading"]')).filter(visible).map(e=>cats[text(e).toLowerCase()]).filter(Boolean);
 if(new Set(hs).size!==1)return null;
 const category=hs[0],rows=[];
 const keys={SPHERES:{name:'name',sphere:'name',quantity:'quantity',count:'quantity',rarity:'rarity',category:'sphere_category'},ITEMS:{name:'name',item:'name',quantity:'quantity',count:'quantity',category:'item_category'},SQUADS:{name:'name',squad:'name',leader:'leader',cost:'cost',members:'members'},ACCOUNT:{}};
 const account={'level':'level','raid rank':'raid_rank','energy':'energy','gems':'gems','zel':'zel','karma':'karma','unit capacity':'unit_capacity','item capacity':'item_capacity','sphere capacity':'sphere_capacity'};
 const tables=Array.from(document.querySelectorAll('table')).filter(visible);
 if(category==='ACCOUNT'){
   const nodes=document.querySelectorAll('div,span,p,dt,dd,li');if(nodes.length>30000)return null;
   const values=new Map();for(const e of nodes){if(!visible(e))continue;const s=text(e);const m=s.match(/^(level|raid rank|energy|gems|zel|karma|unit capacity|item capacity|sphere capacity)\s*:\s*([0-9]{1,3}(?:,[0-9]{3}){1,3}|[0-9]{1,12})(?:\s*\/\s*([0-9]{1,12}))?$/i);if(!m)continue;const k=account[m[1].toLowerCase()];if(m[3]&&!['energy','unit_capacity','item_capacity','sphere_capacity'].includes(k))continue;const v=m[2]+(m[3]?'/'+m[3]:'');if(!values.has(k))values.set(k,new Set());values.get(k).add(v);}
   const fields={};for(const [k,v] of values)if(v.size===1)fields[k]=Array.from(v)[0];if(Object.keys(fields).length)rows.push(fields);
 }else if(tables.length===1){
   const table=tables[0],trs=Array.from(table.querySelectorAll('tr')).filter(visible);if(trs.length<2||trs.length>2501)return null;
   const headers=Array.from(trs[0].querySelectorAll('th')).filter(visible).map(e=>keys[category][text(e).toLowerCase()]||'');
   if(headers.length<1||headers.length>12||!headers.includes('name')||headers.some(k=>!k)||new Set(headers).size!==headers.length)return null;
   for(const tr of trs.slice(1)){const cells=Array.from(tr.querySelectorAll('td')).filter(visible);if(cells.length!==headers.length)return null;const fields={};for(let i=0;i<cells.length;i++){const s=text(cells[i]);if(!safe(s))return null;fields[headers[i]]=s;}rows.push(fields);}
 }else if(tables.length===0){
   const lists=Array.from(document.querySelectorAll('ul,ol,[role="list"]')).filter(visible);if(lists.length!==1)return null;
   const entries=Array.from(lists[0].querySelectorAll('li,[role="listitem"]')).filter(visible);if(entries.length<1||entries.length>2500)return null;
   for(const e of entries){if(e.querySelector('li,[role="listitem"]'))return null;const s=text(e);if(!safe(s))return null;rows.push({rendered_entry_label:s});}
 }else return null;
 if(!rows.length||rows.length>2500||JSON.stringify(rows).length>250000)return null;
 return {version:1,category,rows};
})()
