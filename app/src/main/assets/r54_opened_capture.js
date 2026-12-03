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
  const d=root.BFRSyncDOM.readUnitDetail(doc,unit[1]);return parseUnitText(d.rawText,unit[1],equipment);
 }catch(e){return {ok:false,code:'OPENED_READ_FAILED'};}}
 function parseUnitText(raw,copyId,equipment){try{
  if(typeof raw!=='string'||raw.length<80||raw.length>262144||!/^\d{1,32}$/.test(copyId))return {ok:false,code:'DETAIL_TEXT_SCOPE'};
  const p=lines(raw);let idx=p[0]==='OMNI'?1:0;
  if(!safe(p[idx])||!['Lord','Anima','Breaker','Guardian','Oracle','Rex'].includes(p[idx+1]))return {ok:false,code:'DETAIL_HEADER_UNKNOWN'};
  const row={name:p[idx],detail_copy_id:copyId,typing:p[idx+1]};if(p[0]==='OMNI')row.detail_rarity='Omni';
  const box=p.findIndex(s=>s.startsWith('Box stats:'));if(box<0)return {ok:false,code:'DETAIL_BOX_NOT_READY'};const stats=p.slice(idx+2,box);
  const specs=[['level',/^Level ([0-9]+) of (?:[0-9]+|\?)$/],['hp',/^HP ([0-9,]+)$/],['atk',/^ATK ([0-9,]+)$/],['def',/^DEF ([0-9,]+)$/],['rec',/^REC ([0-9,]+)$/],['cost',/^Cost ([0-9]+)$/],['bb_level',/^BB level ([0-9]+)$/],['sbb_level',/^SBB level ([0-9]+)$/],['sp',/^SP spent ([0-9]+) of ([0-9]+)$/]];
  for(const [key,re] of specs){const matches=stats.map(s=>s.match(re)).filter(Boolean).map(m=>m.slice(1).map(n=>n.replace(/,/g,'')).join('/'));const u=[...new Set(matches)];if(u.length===1)row[key]=u[0];}
  for(const k of ['hp','atk','def','rec']){const label=k.toUpperCase();const hits=stats.map((v,i)=>v===label&&new RegExp('^'+label+' [0-9,]+$').test(stats[i+1]||'')?(stats[i+2]||'').match(/^\+([0-9,]+) imp$/):null).filter(Boolean);if(hits.length===1)row[k+'_imp']=hits[0][1].replace(/,/g,'');}
  if(!['hp','atk','def','rec'].every(k=>k in row))return {ok:false,code:'DETAIL_CORE_MISSING'};
  // R64: capture explicit owned-state labels, not generic or recommended enhancements.
  const sbbHead=stats.reduce((acc,v,i)=>v==='SBB Lv.'?[...acc,i]:acc,[]);
  if(sbbHead.length===1&&stats[sbbHead[0]+1]==='not yet'){
   if(stats.some(v=>/^SBB level [0-9]+$/.test(v)))delete row.sbb_level;
   else row.sbb_unlock_status='NOT_UNLOCKED_DISPLAYED';
  }
  const after=p.slice(box+1),skills=after.indexOf('Skills');
  const beforeSkills=skills>=0?after.slice(0,skills):[];
  const spHeads=beforeSkills.reduce((acc,v,i)=>v==='SP spent'?[...acc,i]:acc,[]);
  if(row.detail_rarity==='Omni'&&row.sp&&spHeads.length===1){
   const i=spHeads[0],totals=(beforeSkills[i+1]||'').match(/^([0-9]{1,4}) of ([0-9]{1,4})$/);
   const picked=(beforeSkills[i+2]||'').match(/^([0-9]{1,3}) enhancements? picked\. (?:No SP left to spend\.|([0-9]{1,4}) SP unspent\.)$/);
   const disclaimer='Enhancement names are not shown here yet. Picks that change its squad jobs show under Skills, on the SP plate.';
   if(totals&&picked&&totals[1]+'/'+totals[2]===row.sp&&Number(totals[1])<=Number(totals[2])&&beforeSkills[i+3]===disclaimer){
    row.sp_enhancements_picked=picked[1];row.sp_unspent=picked[2]||'0';
   }
  }
  // R68: the site's own disclaimer identifies this plate as effects of picked
  // enhancements which change squad jobs. It is NOT a complete list of picks.
  if(row.sp_enhancements_picked&&Number(row.sp_enhancements_picked)>0&&Number(row.sp.split('/')[0])>0&&skills>=0&&after.lastIndexOf('Skills')===skills){
   const start=after.indexOf('SP enhancements'),end=after.indexOf('What it does in a squad');
   if(start>skills&&end>start&&after.lastIndexOf('SP enhancements')===start&&after.lastIndexOf('What it does in a squad')===end){
    const effects=after.slice(start+1,end);
    const grammar=/^.+ \((?:[1-9][0-9]{0,2} SP|self only; SP option [0-9]{1,16} \([1-9][0-9]{0,2} SP\)); added to (?:BB|SBB|UBB|BB\/SBB)\)$/;
    if(effects.length>=1&&effects.length<=16&&new Set(effects).size===effects.length&&effects.every(e=>safe(e)&&grammar.test(e))){
     row.sp_effect_scope='DISPLAYED_SQUAD_EFFECTS_ONLY';
     effects.forEach((e,i)=>row['sp_effect_'+String(i+1).padStart(2,'0')]=e);
    }
   }
  }
  const power=beforeSkills.indexOf('Power'),finder=beforeSkills.indexOf('See it in the unit finder');
  const maxLine='The score rates this unit fully levelled with its whole kit (bursts and skills at max), the same number as the unit finder. It is a guide, not a battle number. This copy is at max level with its BB and SBB at max.';
  if(power>=0&&finder>power&&beforeSkills.lastIndexOf('Power')===power&&beforeSkills.lastIndexOf('See it in the unit finder')===finder&&beforeSkills.slice(power+1,finder).filter(v=>v===maxLine).length===1&&row.bb_level==='10'&&row.sbb_level==='10')row.level_status='MAX_DISPLAYED';
  if(equipment&&safe(equipment.equipped_sphere_names)&&equipment.equipped_sphere_names.length<=243)row.equipped_sphere_names=equipment.equipped_sphere_names;
  // R69: rated Omni layout, exact score/finder/SP boundaries. The historical
  // rendered equipment panel contains one or two name/effect or Empty slot cards,
  // optionally followed by explicit squad-plan links. No recommendation scope.
  if(row.detail_rarity==='Omni'&&row.sp_enhancements_picked!==undefined&&power>=0&&finder>power&&beforeSkills.lastIndexOf('Power')===power&&beforeSkills.lastIndexOf('See it in the unit finder')===finder&&spHeads.length===1&&spHeads[0]>finder&&after.lastIndexOf('Skills')===skills){
   const score=beforeSkills.slice(power+1,finder);
   const scorePrefix='The score rates this unit fully levelled with its whole kit (bursts and skills at max), the same number as the unit finder. It is a guide, not a battle number. This copy is ';
   if(score.filter(s=>s.startsWith(scorePrefix)).length===1&&score[score.length-1].startsWith(scorePrefix)){
    const panel=beforeSkills.slice(finder+1,spHeads[0]),names=[];
    const plan=/^See the plan for (?:Squad|Raid squad|Summoner squad) (?:[1-9]|10)$/;
    const title=s=>safe(s)&&s.length<=120&&/\p{L}/u.test(s)&&!/;|^(?:SP spent|Skills|Spheres|Elgifs?|Empty slot|Power|See |What |Recommended|Equip|[0-9])/i.test(s);
    const effect=s=>typeof s==='string'&&s.length<=4096&&/^(?:[0-9]{1,4}% |Boosts? )/.test(s)&&!/(?:https?:|www\.|\/my-summoner|[\w.+-]+@[\w.-]+\.[a-z]{2,}|\b(?:password|access token|refresh token|session token|authorization code|api key|cookie)\b|[\x00-\x1f\x7f])/i.test(s);
    let i=0,slots=0,empty=0,valid=true;
    while(i<panel.length&&!plan.test(panel[i])){
     if(++slots>2){valid=false;break;}
     if(panel[i]==='Empty slot'){empty++;i++;continue;}
     if(!title(panel[i])||!effect(panel[i+1])){valid=false;break;}
     names.push(panel[i]);i+=2;
    }
    const plans=panel.slice(i),joined=names.join('; ');
    if(valid&&slots>=1&&plans.length<=30&&plans.every(s=>plan.test(s))&&new Set(plans).size===plans.length&&(!row.equipped_sphere_names||row.equipped_sphere_names===joined)){
     row.sphere_layout_scope='RATED_UNIT_DISPLAYED_CARDS';
     row.sphere_displayed_slots=String(slots);
     row.sphere_empty_slots=String(empty);
     if(joined)row.equipped_sphere_names=joined;
    }
   }
  }
  return {ok:true,category:'UNIT_DETAILS',tab:'Unit copy '+copyId,rows:[row]};
 }catch(e){return {ok:false,code:'OPENED_READ_FAILED'};}}
 root.BFROpenedCapture={read};if(typeof module==='object'&&module.exports)module.exports={read,parseUnitText};
})(typeof globalThis!=='undefined'?globalThis:this);
