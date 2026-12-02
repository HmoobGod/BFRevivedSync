/* R54: explicit opened page, rendered observations only. Never navigate or request. */
(function(root){'use strict';
 const safe=s=>typeof s==='string'&&s.trim()===s&&s.length>0&&s.length<=256&&!/(https?:|www\.|\/my-summoner|[\w.+-]+@[\w.-]+\.[a-z]{2,}|\b(?:password|access token|refresh token|session token|authorization code|api key|cookie)\b|[\x00-\x1f\x7f])/i.test(s);
 const visible=e=>e&&e.getClientRects().length>0&&!e.closest('[hidden],[aria-hidden="true"]');
 const lines=s=>s.split('\n').map(x=>x.trim()).filter(Boolean);
 function read(doc,equipment){try{
  const l=doc.location;if(!l||l.origin!=='https://bfrevive.net'||l.hash)return {ok:false,code:'WRONG_ROUTE'};
  if(doc.querySelector('input[type="password"]'))return {ok:false,code:'AUTH_REQUIRED'};
  if(Array.from(doc.querySelectorAll('[role="dialog"],dialog[open]')).some(visible))return {ok:false,code:'DIALOG_OPEN'};
  const pane=doc.querySelector('#bfc-content');if(!visible(pane))return {ok:false,code:'PAGE_NOT_READY'};
  const raw=pane.innerText||'';if(/too many requests|rate limit(?:ed| exceeded)/i.test(raw.slice(0,4000)))return {ok:false,code:'RATE_LIMITED'};
  const squad=l.pathname.match(/^\/my-summoner\/squads\/([1-9]|10)$/);
  if(squad&&['','?kind=raid','?kind=summoner'].includes(l.search)){
   const kind=l.search?l.search.slice(6):'normal',number=squad[1],title=(kind==='normal'?'Squad ':kind==='raid'?'Raid squad ':'Summoner squad ')+number;
   const p=lines(raw);if(p[0]!==title||!p.includes('All squads')||!p.includes(number+' of 10 '+(kind==='normal'?'':kind+' ')+'squads'))return {ok:false,code:'SQUAD_TITLE_MISMATCH'};
   const forms=Array.from(pane.querySelectorAll('[aria-label$=" formation"]')).filter(visible);
   if(forms.length!==1||forms[0].getAttribute('aria-label').toLowerCase()!==(title+' formation').toLowerCase())return {ok:false,code:'FORMATION_SCOPE_UNKNOWN'};
   const form=forms[0],f=root.BFRSyncDOM.readFormation({querySelector:()=>form});
   const members=[];let i=0;const seen=new Set();
   for(const a of Array.from(form.querySelectorAll('a[href]')).filter(visible)){
    const m=(a.getAttribute('href')||'').match(/^\/my-summoner\/units\/([0-9]{1,32})$/);if(!m)continue;
    const label=a.getAttribute('aria-label');if(!safe(label)||seen.has(m[1]))return {ok:false,code:'MEMBER_LINK_AMBIGUOUS'};seen.add(m[1]);
    const role=/(?:^|, )leader(?:,|$)/i.test(label)?'leader':/(?:^|, )your 6th(?:,|$)/i.test(label)?'own_sixth':'unknown';
    members.push({name:label,member_copy_id:m[1],display_order:String(++i),member_role:role});
   }
   // A hidden or duplicate link is not silently discarded as complete membership.
   if(f.members.length!==members.length||members.length>6)return {ok:false,code:'FORMATION_LINK_COUNT'};
   const empty=lines(form.innerText||'').filter(s=>/^Slot [1-5] is empty$/.test(s));
   if(new Set(empty).size!==empty.length||members.length+empty.length>6||(!members.length&&empty.length!==5))return {ok:false,code:'FORMATION_NOT_READY'};
   const rows=[{name:'Formation observation',formation_status:'rendered_partial',squad_kind:kind,squad_number:number},...members,...empty.map(s=>({name:s,empty_slot:s.match(/[1-5]/)[0]}))];
   return {ok:true,category:'SQUADS',tab:title,rows};
  }
  const unit=l.pathname.match(/^\/my-summoner\/units\/([0-9]{1,32})$/);if(!unit||l.search)return {ok:false,code:'WRONG_ROUTE'};
  const d=root.BFRSyncDOM.readUnitDetail(doc,unit[1]),p=lines(d.rawText);let idx=p[0]==='OMNI'?1:0;
  if(!safe(p[idx])||!['Lord','Anima','Breaker','Guardian','Oracle','Rex'].includes(p[idx+1]))return {ok:false,code:'DETAIL_HEADER_UNKNOWN'};
  const row={name:p[idx],detail_copy_id:unit[1],typing:p[idx+1]};if(p[0]==='OMNI')row.detail_rarity='Omni';
  const box=p.findIndex(s=>s.startsWith('Box stats:'));if(box<0)return {ok:false,code:'DETAIL_BOX_NOT_READY'};const stats=p.slice(idx+2,box);
  const specs=[['level',/^Level ([0-9]+) of (?:[0-9]+|\?)$/],['hp',/^HP ([0-9,]+)$/],['atk',/^ATK ([0-9,]+)$/],['def',/^DEF ([0-9,]+)$/],['rec',/^REC ([0-9,]+)$/],['cost',/^Cost ([0-9]+)$/],['bb_level',/^BB level ([0-9]+)$/],['sbb_level',/^SBB level ([0-9]+)$/],['sp',/^SP spent ([0-9]+) of ([0-9]+)$/]];
  for(const [key,re] of specs){const matches=stats.map(s=>s.match(re)).filter(Boolean).map(m=>m.slice(1).map(n=>n.replace(/,/g,'')).join('/'));const u=[...new Set(matches)];if(u.length===1)row[key]=u[0];}
  for(const k of ['hp','atk','def','rec']){const label=k.toUpperCase();const hits=stats.map((v,i)=>v===label&&new RegExp('^'+label+' [0-9,]+$').test(stats[i+1]||'')?(stats[i+2]||'').match(/^\+([0-9,]+) imp$/):null).filter(Boolean);if(hits.length===1)row[k+'_imp']=hits[0][1].replace(/,/g,'');}
  if(!['hp','atk','def','rec'].every(k=>k in row))return {ok:false,code:'DETAIL_CORE_MISSING'};
  if(equipment&&safe(equipment.equipped_sphere_names)&&equipment.equipped_sphere_names.length<=243)row.equipped_sphere_names=equipment.equipped_sphere_names;
  return {ok:true,category:'UNIT_DETAILS',tab:'Unit copy '+unit[1],rows:[row]};
 }catch(e){return {ok:false,code:'OPENED_READ_FAILED'};}}
 root.BFROpenedCapture={read};if(typeof module==='object'&&module.exports)module.exports={read};
})(typeof globalThis!=='undefined'?globalThis:this);
