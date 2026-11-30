(function(){
 'use strict';
 // Owner-confirmed fallback, based on the same visible structure as page_probe.js.
 // Never clicks, fetches, reads form values, hidden application state or raw paths.
 const d={version:2,kind:'unsupported',reason:'origin',tabs:0,lists:0,listItems:0,tables:0,ariaSelected:0,dataActive:0,ariaCurrent:0,ariaPressed:0,strictLists:0,contextCount:0,unreadable:0,blank:0,unsafe:0,oversized:0,graphical:0,numericOnly:0,conflicting:0,accessibilityNames:0,numericOverlays:0,explicitQuantities:0,detailLinks:0};
 const fail=reason=>{d.reason=reason;return d;};
 if(location.origin!=='https://bfrevive.net'||!location.pathname.startsWith('/my-summoner/'))return d;
 const forbidden='[hidden],[aria-hidden="true"],form,input,textarea,select,script,style,template,[contenteditable="true"]';
 const visible=e=>e&&e.getClientRects().length>0&&getComputedStyle(e).visibility==='visible'&&getComputedStyle(e).display!=='none'&&!e.closest(forbidden);
 const norm=s=>s.replace(/\s+/g,' ').trim();
 const unsafeText=s=>/(?:https?:|www\.|\/my-summoner|[\w.+-]+@[\w.-]+\.[a-z]{2,}|\b(?:password|access token|refresh token|session token|authorization code|api key|cookie)\b|[\x00-\x1f\x7f])/i.test(s);
 const safe=s=>s.length>0&&s.length<=256&&!unsafeText(s);
 // Use innerText for ordinary visible rows. For mixed visibility, read only
 // eligible visible descendant text; a hidden child never invalidates its list.
 function read(e){
   if(!visible(e))return '';
   if(!e.querySelector(forbidden))return norm(e.innerText||'');
   let chunks=[],budget=0,chars=0,overflow=false;
   function walk(node){if(++budget>2000){overflow=true;return;}if(node.nodeType===3){const s=node.nodeValue||'';chars+=s.length;if(chars>2048){overflow=true;return;}chunks.push(s);return;}if(node.nodeType!==1||!visible(node))return;for(const child of node.childNodes){walk(child);if(overflow)return;}}
   walk(e);return overflow?'':norm(chunks.join(' '));
 }
 function query(scope,selector,max){const nodes=scope.querySelectorAll(selector);return nodes.length>max?null:Array.from(nodes).filter(visible);}
 const tabs=query(document,'[role="tab"]',64),lists=query(document,'ul,ol,[role="list"]',2500),entries=query(document,'li,[role="listitem"]',10000),tables=query(document,'table,[role="table"],[role="grid"]',1000);
 if(!tabs||!lists||!entries||!tables)return fail('structure_limit');
 d.tabs=tabs.length;d.lists=lists.length;d.listItems=entries.length;d.tables=tables.length;d.strictLists=lists.filter(e=>!e.querySelector(forbidden)).length;
 d.ariaSelected=tabs.filter(t=>t.getAttribute('aria-selected')==='true').length;d.dataActive=tabs.filter(t=>t.getAttribute('data-state')==='active').length;d.ariaCurrent=tabs.filter(t=>['true','page'].includes(t.getAttribute('aria-current'))).length;d.ariaPressed=tabs.filter(t=>t.getAttribute('aria-pressed')==='true').length;
 const nodes=query(document,'h1,h2,h3,h4,th,[role="columnheader"],[role="tab"],button',2000);if(!nodes)return fail('context_limit');
 const labels=new Set(nodes.map(e=>read(e).toLowerCase()).filter(s=>['items','spheres','squads','account'].includes(s)));
 const categories=[];if(labels.has('items')||labels.has('spheres'))categories.push('ITEMS','SPHERES');if(labels.has('squads'))categories.push('SQUADS');d.contextCount=categories.length;
 if(!categories.length)return fail('context_missing');
 if(tabs.length<2||tabs.length>32)return fail('tab_count');
 const tabLabels=tabs.map(read);if(tabLabels.some(s=>!safe(s)||s.length>80)||new Set(tabLabels).size!==tabLabels.length)return fail('tab_label_unreadable_or_duplicate');
 // These are hints only, not automatic proof of the selected tab.
 const signals=['aria-selected','data-state','aria-current','aria-pressed'];const selected=tabs.map((t,i)=>({i,on:signals.some(k=>k==='data-state'?t.getAttribute(k)==='active':k==='aria-current'?['true','page'].includes(t.getAttribute(k)):t.getAttribute(k)==='true')})).filter(x=>x.on);
 if(tables.length)return fail('table_present');
 if(lists.length>1)return fail('multiple_visible_lists');
 if(entries.length>2500)return fail('row_limit');
 if(!lists.length&&entries.length)return fail('orphan_rows');
 // Only public-facing accessibility metadata of visible elements. No href/src,
 // filename guessing, hidden tooltips, or reading linked pages.
 const numeric=s=>/^(?:[0-9]{1,3}(?:,[0-9]{3}){1,3}|[0-9]{1,12})$/.test(s);
 const generic=s=>/^(?:image|icon|item|sphere|unknown|empty|details?|view details?|open|button|graphic|placeholder)$/i.test(s);
 const nameLike=s=>safe(s)&&/\p{L}/u.test(s)&&!generic(s)&&!/^quantity\s*:/i.test(s);
 function catalogLink(nodes){
   const ids=new Set();
   for(const node of nodes){if(node.tagName!=='A')continue;const href=node.getAttribute('href');if(!href||href.length>300)continue;
     const m=href.match(/^(?:https:\/\/bfrevive\.net)?\/items\/([1-9][0-9]{0,9})-[a-z0-9]+(?:-[a-z0-9]+)*\/$/);
     if(m)ids.add(m[1]);
   }
   return ids.size===1?[...ids][0]:ids.size>1?false:null;
 }
 // R32: long squad cards are not item tiles. Admit only individually bounded,
 // explicitly labeled fields from the already rendered row; never read link targets.
 function squadCard(e,s,controls){
   if(s.length>8192)return {reason:'oversized'};
   if(unsafeText(s))return {reason:'unsafe'};
   const parts=query(e,'h1,h2,h3,h4,h5,h6,[role="heading"],strong,b,span,p,dt,dd,div',1024);
   if(!parts)return {reason:'oversized'};
   const fields=new Map(),headings=new Set();
   const put=(k,v)=>{if(!safe(v))return false;if(!fields.has(k))fields.set(k,new Set());fields.get(k).add(v);return true;};
   for(const node of [...parts,...controls]){
     const t=read(node);if(!safe(t))continue;
     // Exact standalone labels only; joined composite text cannot be split into guessed fields.
     const m=t.match(/^(squad name|squad|leader|cost|members)\s*:\s*(.+)$/i);
     if(m){const key=/^squad/i.test(m[1])?'name':m[1].toLowerCase(),v=m[2];
       if(/\b(?:squad name|squad|leader|cost|members)\s*:/i.test(v))continue;
       if(key==='cost'?!numeric(v):!nameLike(v))continue;
       put(key,v);continue;
     }
     if(/^squad\s+#?[0-9]{1,4}$/i.test(t)){put('name',t);continue;}
     if((/^H[1-6]$/.test(node.tagName)||node.getAttribute('role')==='heading')&&nameLike(t))headings.add(t);
   }
   if([...fields.values()].some(v=>v.size!==1))return {reason:'conflicting'};
   if(fields.has('name')){const row={};for(const [k,v] of fields)row[k]=[...v][0];return {row};}
   // A unique heading is only a rendered label, not a verified squad name or member assignment.
   if(headings.size===1)return {row:{rendered_entry_label:[...headings][0]}};
   return {reason:headings.size>1?'conflicting':'oversized'};
 }
 function tile(e){
   const s=read(e),graphics=query(e,'img,svg,[role="img"]',128),controls=query(e,'a,button,[role="button"]',128);
   if(!graphics||!controls)return {reason:'oversized'};
   const labels=new Set();let unsafeLabel=false;const catalogId=categories.some(c=>c==='ITEMS'||c==='SPHERES')?catalogLink(controls):null;
   for(const node of [e,...graphics,...controls]){
     const attrs=graphics.includes(node)?['alt','aria-label','title']:['aria-label','title'];
     for(const k of attrs){const raw=node.getAttribute(k);if(!raw)continue;const v=norm(raw);if(!v)continue;if(!safe(v)){unsafeLabel=true;continue;}if(nameLike(v))labels.add(v);}
   }
   // Accessible link text is a candidate label, never its private URL.
   for(const node of controls){const label=read(node);if(node.tagName==='A')d.detailLinks++;if(nameLike(label)&&!/^quantity\s*:/i.test(label))labels.add(label);}
   if(catalogId===false)return {reason:'conflicting'};
   if(s.length>256&&categories.length===1&&categories[0]==='SQUADS'){
     if(unsafeLabel)return {reason:'unsafe'};
     return squadCard(e,s,controls);
   }
   if(s.length>256)return {reason:'oversized'};
   if(s&&!safe(s))return {reason:'unsafe'};
   if(unsafeLabel)return {reason:'unsafe'};
   const q=s.match(/^quantity\s*:\s*([0-9,]+)$/i);
   const quantity=q&&numeric(q[1])?q[1]:null;
   // R29: observed My Summoner labels explicitly say "name, N owned".
   // Bare "N worn" identifies no item, even when a numeric overlay is visible.
   if(categories.some(c=>c==='ITEMS'||c==='SPHERES')){
     const owned=new Map();const candidates=[s,...labels];
     const ownedLabel=/^(.+?),\s*((?:[0-9]{1,3}(?:,[0-9]{3}){1,3}|[0-9]{1,12})) owned$/i;
     for(const value of candidates){const m=value.match(ownedLabel);if(m&&nameLike(m[1])&&numeric(m[2]))owned.set(m[1]+'\u0000'+m[2],{name:m[1],quantity:m[2]});}
     if(owned.size>1)return {reason:'conflicting'};
     if(owned.size===1){const row=[...owned.values()][0];
       if([...labels].some(l=>l!==row.name&&!(l.match(ownedLabel)&&owned.has(l.match(ownedLabel)[1]+'\u0000'+l.match(ownedLabel)[2]))&&!/^([0-9,]+) worn$/i.test(l)))return {reason:'conflicting'};
       if(quantity&&quantity!==row.quantity)return {reason:'conflicting'};
       row.quantity_source='VISIBLE_OWNED_LABEL';if(labels.size){row.name_source='VISIBLE_ACCESSIBILITY_LABEL';d.accessibilityNames++;}d.explicitQuantities++;
       if(catalogId){row.catalog_item_id=catalogId;row.catalog_match_source='VISIBLE_PUBLIC_ITEM_LINK';}return {row};
     }
     const worn=candidates.filter(v=>/^([0-9,]+) worn$/i.test(v)&&numeric(v.split(' ')[0]));
     if(worn.length){if(new Set(worn).size>1)return {reason:'conflicting'};
       // Do not infer which sphere wears this count, even from the graphic.
       const row={rendered_entry_label:worn[0]};
       // An explicit same-row public catalog link is evidence of a catalog entry,
       // not an inferred name, equipped copy ID, or ownership quantity.
       if(catalogId){row.catalog_item_id=catalogId;row.catalog_match_source='VISIBLE_PUBLIC_ITEM_LINK';}
       return {row};
     }
   }
   if(s&&!numeric(s)&&!quantity&&!generic(s)){const row={rendered_entry_label:s};if(catalogId){row.catalog_item_id=catalogId;row.catalog_match_source='VISIBLE_PUBLIC_ITEM_LINK';}return {row};}
   if(labels.size>1)return {reason:'conflicting'};
   if(labels.size===1){const row={name:[...labels][0],name_source:'VISIBLE_ACCESSIBILITY_LABEL'};d.accessibilityNames++;
     if(quantity){row.quantity=quantity;d.explicitQuantities++;}
     else if(numeric(s)){row.visible_numeric_text=s;d.numericOverlays++;}
     if(catalogId&&categories.some(c=>c==='ITEMS'||c==='SPHERES')){row.catalog_item_id=catalogId;row.catalog_match_source='VISIBLE_PUBLIC_ITEM_LINK';}
     return {row};
   }
   if(catalogId&&categories.some(c=>c==='ITEMS'||c==='SPHERES'))return {row:{catalog_item_id:catalogId,catalog_match_source:'VISIBLE_PUBLIC_ITEM_LINK'}};
   return {reason:numeric(s)||quantity?'numericOnly':graphics.length?'graphical':'blank'};
 }
 const rows=[];if(lists.length){
   const local=query(lists[0],'li,[role="listitem"]',10000);if(!local||local.length!==entries.length)return fail('row_scope_mismatch');
   let chars=0;for(const e of local){const nested=query(e,'li,[role="listitem"]',2500);if(!nested||nested.length)return fail('nested_visible_rows');const t=tile(e);if(!t.row){d[t.reason]++;d.unreadable++;continue;}chars+=JSON.stringify(t.row).length;if(chars>250000)return fail('text_limit');rows.push(t.row);}
 }
 if(d.unreadable&&!rows.length)return fail('unreadable_or_unsafe_rows');
 return {...d,kind:'candidate',reason:'owner_confirmation_required',categories,tabLabels,hint:selected.length===1?selected[0].i:-1,rows,noVisibleRows:entries.length===0};
})()
