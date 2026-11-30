(function () {
  'use strict';
  // Owner-initiated, same-origin rendered DOM only. Never click, fetch, read storage,
  // access forms, cookies or hidden app state. No URLs or account identifiers returned.
  if (location.origin !== 'https://bfrevive.net' || !location.pathname.startsWith('/my-summoner/')) return null;
  const visible = el => el.getClientRects().length > 0 && getComputedStyle(el).visibility === 'visible' && getComputedStyle(el).display !== 'none' && !el.closest('[hidden],[aria-hidden="true"],form,input,textarea,select,script,style');
  const text = el => (el.innerText || '').replace(/\s+/g,' ').trim();
  const safe = s => s.length <= 512 && !/(?:https?:\/\/|\b[\w.+-]+@[\w.-]+\.[a-z]{2,}\b|\b(?:password|access token|refresh token|session token|authorization code|api key|cookie)\b)/i.test(s);
  const headers = Array.from(document.querySelectorAll('h1,h2,h3,h4,[role="heading"]')).filter(visible).map(text);
  // Detail labels are transcribed from the owner's rendered stat panel. Require the
  // whole ordered sequence, not global searches that could match account HUD or advice.
  const stat = /(?:^|\s)Lv\.\s*(MAX|\d{1,4})\s+(Anima|Breaker|Guardian|Oracle|Lord|Rex|Alpha)\s*·\s*(Omni\+?\d*|[1-8]\s*[★☆]?)\s*·\s*(?:Global|JP|EU|KR)\s*·\s*(?:Female|Male|Unknown|Other|Genderless)\s+HP\s+([\d,]{1,12})(?:\s+\+([\d,]{1,9})\s*imp)?\s+ATK\s+([\d,]{1,12})(?:\s+\+([\d,]{1,9})\s*imp)?\s+DEF\s+([\d,]{1,12})(?:\s+\+([\d,]{1,9})\s*imp)?\s+REC\s+([\d,]{1,12})(?:\s+\+([\d,]{1,9})\s*imp)?\s+COST\s+(\d{1,4})\s+SP\s+(\d{1,4})\s*\/\s*(\d{1,4})\s+BB\s*Lv\.\s*(\d{1,3})\s+SBB\s*Lv\.\s*(\d{1,3})(?=\s|$)/i;
  const keys=['level','type','rarity','hp','hp_imps','atk','atk_imps','def','def_imps','rec','rec_imps','cost','sp_spent','sp_capacity','bb_level','sbb_level'];
  const matches=new Map();
  const blocks=document.querySelectorAll('div,section,article,dl');
  if(blocks.length>20000) return {version:1,kind:'unsupported',reason:'layout_limit'};
  for(const el of blocks){
    if(!visible(el)||el.querySelector('form,input,textarea,select'))continue;
    const s=text(el); if(s.length>4096)continue;
    const m=s.match(stat);if(!m)continue;
    const fields={};keys.forEach((k,i)=>{if(m[i+1]!==undefined)fields[k]=m[i+1];});
    matches.set(JSON.stringify(fields),fields);
  }
  if(matches.size===1){
    const fields=Array.from(matches.values())[0];
    // The owner detail screenshot exposes "See it in the unit finder" and
    // "See the plan for Squad N" links. Public catalog IDs are NOT owned-copy IDs.
    const catalogIds=new Set(), assignments=new Set();
    const anchors=document.querySelectorAll('a[href]');
    if(anchors.length>5000)return {version:1,kind:'unsupported',reason:'layout_limit'};
    for(const a of anchors){
      if(!visible(a))continue;
      const label=text(a);
      try{
        const u=new URL(a.getAttribute('href'),location.href);
        if(u.origin!==location.origin||u.username||u.password)continue;
        if(/^see it in the unit finder$/i.test(label)&&!u.search&&!u.hash){
          const m=u.pathname.match(/^\/units\/([0-9]{1,10})-[a-z0-9-]+\/?$/i);
          if(m)catalogIds.add(m[1]);
        }
        // Only the explicit plan-link wording, never a mention inside skill advice.
        // Keep navigation disabled. The destination is not used as an identifier.
        const squad=label.match(/^see the plan for (raid squad|squad) ([1-9][0-9]?)$/i);
        if(squad&&u.pathname.startsWith('/my-summoner/')&&!u.search&&!u.hash){
          assignments.add((squad[1].toLowerCase()==='raid squad'?'Raid squad ':'Squad ')+squad[2]);
        }
      }catch(e){}
    }
    if(catalogIds.size===1)fields.catalog_unit_id=Array.from(catalogIds)[0];
    // Absence is unknown, not evidence that no squad is assigned.
    if(assignments.size>0&&assignments.size<=10){
      const names=Array.from(assignments).sort();
      const joined=names.join('; ');
      if(joined.length<=160)fields.squad_assignments=joined;
    }
    return {version:1,kind:'detail',fields};
  }
  if(matches.size>1)return {version:1,kind:'unsupported',reason:'ambiguous_detail'};
  // One semantic list and Units heading observed on the owner device. No guess about
  // the number of copies, pagination, row selectors, or whether a link denotes a copy.
  const lists=Array.from(document.querySelectorAll('ul,ol,[role="list"]')).filter(visible);
  if(!headers.some(h=>h.toLowerCase()==='units')||lists.length!==1)return {version:1,kind:'unsupported',reason:'layout_mismatch'};
  const nodes=Array.from(lists[0].querySelectorAll('li,[role="listitem"]')).filter(visible);
  if(nodes.length<1||nodes.length>2500)return {version:1,kind:'unsupported',reason:'row_limit'};
  const rows=[], targets=new Set();let linked=0, unlabeled=0, chars=0;
  for(const el of nodes){
    if(el.querySelector('form,input,textarea,select,li,[role="listitem"]'))return {version:1,kind:'unsupported',reason:'unsafe_row'};
    const s=text(el); if(!safe(s))return {version:1,kind:'unsupported',reason:'unsafe_row'};
    chars+=s.length;if(chars>250000)return {version:1,kind:'unsupported',reason:'text_limit'};
    if(!s)unlabeled++;
    rows.push(s);
    // Count candidate targets within this page only; never export raw hrefs or use
    // them as IDs. No navigation to unverified detail routes.
    const candidates=new Set();
    for(const a of el.querySelectorAll('a[href]')){
      if(!visible(a))continue;
      try{const u=new URL(a.getAttribute('href'),location.href);if(u.origin===location.origin&&u.pathname.startsWith('/my-summoner/')&&!u.search&&!u.hash&&u.href!==location.href)candidates.add(u.href);}catch(e){}
    }
    if(candidates.size===1){linked++;targets.add(Array.from(candidates)[0]);}
  }
  return {version:1,kind:'list',rows,linked,distinctTargets:targets.size,unlabeled};
})()
