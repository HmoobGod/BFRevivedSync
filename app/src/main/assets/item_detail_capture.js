(function(){
 'use strict';
 if(location.origin!=='https://bfrevive.net'||!location.pathname.startsWith('/my-summoner/'))return null;
 const forbidden='[hidden],[aria-hidden="true"],form,input,textarea,select,script,style,template,[contenteditable="true"]';
 const visible=e=>e&&e.getClientRects().length>0&&getComputedStyle(e).visibility==='visible'&&getComputedStyle(e).display!=='none'&&!e.closest(forbidden);
 const text=e=>(e.innerText||'').replace(/\s+/g,' ').trim();
 const safe=s=>s&&s.length<=160&&/\p{L}/u.test(s)&&!/(?:https?:|www\.|\/my-summoner|[\w.+-]+@[\w.-]+\.[a-z]{2,}|\b(?:password|access token|refresh token|session token|authorization code|api key|cookie)\b|[\x00-\x1f\x7f])/i.test(s);
 const failure=reason=>({version:1,kind:'blocked',reason});
 const dialogs=Array.from(document.querySelectorAll('dialog[open],[role="dialog"]')).filter(visible);
 if(!dialogs.length)return null;
 if(dialogs.length!==1)return failure('multiple_dialogs');
 const panel=dialogs[0],nodes=panel.querySelectorAll('h1,h2,h3,h4,[role="heading"],div,span,p,dt,dd,strong,b,li,a[href]');
 if(nodes.length>2000)return failure('detail_limit');
 const names=new Set(),titles=new Set(),ids=new Set(),quantities=new Set(),cats=new Set();
 for(const e of nodes){if(!visible(e)||e.querySelector(forbidden))continue;const s=text(e);if(!s||s.length>256)continue;
  const n=s.match(/^(Item name|Sphere name|Name)\s*:\s*(.+)$/i);
  if(n&&safe(n[2])){names.add(n[2]);if(/^sphere/i.test(n[1]))cats.add('SPHERES');if(/^item/i.test(n[1]))cats.add('ITEMS');}
  if(e.matches('h1,h2,h3,h4,[role="heading"]')&&safe(s)&&! /^(?:item|sphere|item details?|sphere details?|details?|inventory)$/i.test(s))titles.add(s);
  const q=s.match(/^(?:Quantity|Owned quantity|Quantity owned)\s*:\s*((?:[0-9]{1,3}(?:,[0-9]{3}){1,3}|[0-9]{1,12}))$/i);if(q)quantities.add(q[1]);
  if(e.tagName==='A'){const href=e.getAttribute('href')||'';if(href.length<=300){const m=href.match(/^(?:https:\/\/bfrevive\.net)?\/items\/([1-9][0-9]{0,9})-[a-z0-9]+(?:-[a-z0-9]+)*\/$/);if(m)ids.add(m[1]);}}
 }
 // R29 owner screenshot: name, "Sphere · 2★", effect, "Held 2", "Worn by",
 // then recommendations. Require the sphere marker, bounded title and held label
 // within the single dialog. Never take quantity or names from advice below it.
 const ordered=Array.from(nodes).filter(e=>visible(e)&&!e.querySelector(forbidden)).map(e=>({e,s:text(e)})).filter(x=>x.s&&x.s.length<=256);
 const markers=ordered.filter(x=>/^Sphere\s*[·•]\s*[1-8][★☆]$/i.test(x.s));
 if(markers.length){
   if(new Set(markers.map(x=>x.s)).size!==1||ids.size>1||names.size>1||cats.size>1||cats.has('ITEMS'))return failure('ambiguous_detail');
   const start=ordered.indexOf(markers[0]);
   const before=ordered.slice(0,start);const header=new Set(before.filter(x=>x.e.matches('h1,h2,h3,h4,[role="heading"]')&&safe(x.s)&&! /^(?:back|sphere|details?)$/i.test(x.s)).map(x=>x.s));
   if(header.size!==1)return failure('missing_item_identity');
   const name=[...header][0];if(names.size&& !names.has(name))return failure('ambiguous_detail');
   const end=ordered.findIndex((x,i)=>i>start&&/^Suits in Squad\s+[0-9]+$/i.test(x.s));const body=ordered.slice(start+1,end<0?undefined:end);
   const held=new Set(),effects=new Set();let worn=false,noWear=false;
   for(const x of body){const h=x.s.match(/^Held\s*:?\s*((?:[0-9]{1,3}(?:,[0-9]{3}){1,3}|[0-9]{1,12}))$/i);if(h)held.add(h[1]);if(/^Worn by$/i.test(x.s))worn=true;if(worn&&/^No unit wears it\.$/i.test(x.s))noWear=true;if(!held.size&&/^Boosts\s+/i.test(x.s)&&safe(x.s))effects.add(x.s);}
   if(held.size!==1)return failure('ambiguous_detail');
   const row={name,rarity:markers[0].s.match(/[1-8][★☆]$/)[0],held_quantity:[...held][0]};
   if(effects.size===1)row.sphere_effect=[...effects][0];if(noWear)row.worn_status='NO_UNIT_WEARS_IT_DISPLAYED';
   if(ids.size===1){row.catalog_item_id=[...ids][0];row.catalog_match_source='VISIBLE_PUBLIC_ITEM_LINK';}
   return {version:1,kind:'detail',categories:['SPHERES'],row,quantityConflict:false};
 }
 if(ids.size>1||names.size>1||cats.size>1)return failure('ambiguous_detail');
 // Only explicit item/sphere name or a unique heading associated with a public item link.
 if(!names.size&&ids.size===1&&titles.size===1)names.add([...titles][0]);
 if(names.size!==1||(!ids.size&&!cats.size))return failure('missing_item_identity');
 const name=[...names][0];if(titles.size===1&&[...titles][0]!==name)return failure('ambiguous_detail');
 const row={name};if(ids.size===1){row.catalog_item_id=[...ids][0];row.catalog_match_source='VISIBLE_PUBLIC_ITEM_LINK';}
 if(quantities.size===1)row.quantity=[...quantities][0];
 return {version:1,kind:'detail',categories:cats.size?[...cats]:['SPHERES','ITEMS'],row,quantityConflict:quantities.size>1};
})()
