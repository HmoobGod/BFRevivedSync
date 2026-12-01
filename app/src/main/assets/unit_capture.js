(function (previousDetailPath, collectPaths) {
  'use strict';
  // Owner-initiated, same-origin rendered DOM only. Never click, fetch, read storage,
  // access forms, cookies or hidden app state. No URLs or account identifiers returned.
  if (location.origin !== 'https://bfrevive.net' || !location.pathname.startsWith('/my-summoner/')) return null;
  const visible = el => el.getClientRects().length > 0 && getComputedStyle(el).visibility === 'visible' && getComputedStyle(el).display !== 'none' && !el.closest('[hidden],[aria-hidden="true"],form,input,textarea,select,script,style');
  const text = el => (el.innerText || '').replace(/\s+/g,' ').trim();
  const safe = s => s.length <= 512 && !/(?:https?:\/\/|\b[\w.+-]+@[\w.-]+\.[a-z]{2,}\b|\b(?:password|access token|refresh token|session token|authorization code|api key|cookie)\b)/i.test(s);
  const headers = Array.from(document.querySelectorAll('h1,h2,h3,h4,[role="heading"]')).filter(visible).map(text);
  // The screenshot supplies visible labels, not DOM spacing or tag boundaries.
  // Parse a bounded, self-contained stat panel; do not scan arbitrary advice or HUD
  // for individual numbers. Whitespace/colon variations and row ordering are allowed.
  const header = /Lv\.?\s*(MAX|\d{1,4})\s*(Anima|Breaker|Guardian|Oracle|Lord|Rex|Alpha)\s*[·•|]?\s*(Omni\+?\d*|[1-8]\s*[★☆]?)\s*(?:[·•|]\s*(?:Global|JP|EU|KR))?\s*(?:[·•|]\s*(?:Female|Male|Unknown|Other|Genderless))?\s*/gi;
  const num = '(?:[0-9]{1,3}(?:,[0-9]{3}){1,3}|[0-9]{1,12})(?![0-9,])';
  const statRow = new RegExp('^(HP|ATK|DEF|REC):?('+num+')(?:\\+('+num+')imp(?:s)?)?','i');
  const costRow = /^COST:?(\d{1,4})(?!\d)/i;
  const spRow = /^SP:?(\d{1,4})\/(\d{1,4})(?!\d)/i;
  const burstRow = /^(SBB|BB)Lv\.?:?(\d{1,3})(?!\d)/i;
  const core=['level','type','rarity','hp','atk','def','rec'];
  function parsePanel(s){
    const found=[];
    header.lastIndex=0;
    let h;
    while((h=header.exec(s))!==null){
      // Avoid recognizing the middle of a word such as "PlayerLv".
      if(h.index>0&&/[A-Za-z]/.test(s[h.index-1]))continue;
      let rest=s.slice(h.index+h[0].length).replace(/\s+/g,'');
      const fields={level:h[1].toUpperCase(),type:h[2][0].toUpperCase()+h[2].slice(1).toLowerCase(),rarity:h[3].replace(/\s+/g,'')};
      let invalid=false; const seen=new Set();
      function put(k,v){if(seen.has(k)){invalid=true;return;}seen.add(k);fields[k]=v;}
      for(let i=0;i<12&&rest;i++){
        rest=rest.replace(/^[·•|]+/,'');
        let m;
        if((m=rest.match(statRow))){const k=m[1].toLowerCase();put(k,m[2]);if(m[3]!==undefined)put(k+'_imps',m[3]);}
        else if((m=rest.match(costRow))){put('cost',m[1]);}
        else if((m=rest.match(spRow))){put('sp_spent',m[1]);put('sp_capacity',m[2]);}
        else if((m=rest.match(burstRow))){put(m[1].toLowerCase()+'_level',m[2]);}
        else break;
        rest=rest.slice(m[0].length);
      }
      // A level/type/rarity header, all four stats and at least one explicit
      // progression marker are required. Optional fields are never invented.
      if(!invalid&&core.every(k=>Object.prototype.hasOwnProperty.call(fields,k))&&['cost','sp_spent','bb_level','sbb_level'].some(k=>Object.prototype.hasOwnProperty.call(fields,k)))found.push(fields);
    }
    return found;
  }
  const matches=new Map();
  const blocks=document.querySelectorAll('div,section,article,dl');
  if(blocks.length>20000) return {version:1,kind:'unsupported',reason:'layout_limit'};
  for(const el of blocks){
    if(!visible(el)||el.querySelector('form,input,textarea,select'))continue;
    const s=text(el); if(s.length>4096)continue;
    for(const fields of parsePanel(s)){
      const canonical=Object.keys(fields).sort().map(k=>[k,fields[k]]);
      matches.set(JSON.stringify(canonical),fields);
    }
  }
  // Ancestor and descendant blocks can repeat the same core panel with more
  // optional fields. Admit only a single maximal observation, never union fields
  // across different panels. Conflicting observations remain ambiguous.
  const candidates=Array.from(matches.values());
  const maximal=candidates.filter(a=>!candidates.some(b=>Object.keys(b).length>Object.keys(a).length&&Object.keys(a).every(k=>a[k]===b[k])));
  if(maximal.length===1){
    const fields=maximal[0];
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
  if(maximal.length>1)return {version:1,kind:'unsupported',reason:'ambiguous_detail'};
  // One semantic list and Units heading observed on the owner device. No guess about
  // the number of copies, pagination, row selectors, or whether a link denotes a copy.
  const lists=Array.from(document.querySelectorAll('ul,ol,[role="list"]')).filter(visible);
  if(!headers.some(h=>h.toLowerCase()==='units')||lists.length!==1)return {version:1,kind:'unsupported',reason:'layout_mismatch'};
  const nodes=Array.from(lists[0].querySelectorAll('li,[role="listitem"]')).filter(visible);
  if(nodes.length<1||nodes.length>2500)return {version:1,kind:'unsupported',reason:'row_limit'};
  const rows=[], targets=new Set(), paths=[], evidence=[];let linked=0, unlabeled=0, chars=0, previousDetailMatches=0, evidenceChars=0;
  for(const el of nodes){
    if(el.querySelector('form,input,textarea,select,li,[role="listitem"]'))return {version:1,kind:'unsupported',reason:'unsafe_row'};
    const s=text(el); if(!safe(s))return {version:1,kind:'unsupported',reason:'unsafe_row'};
    chars+=s.length;if(chars>250000)return {version:1,kind:'unsupported',reason:'text_limit'};
    if(!s)unlabeled++;
    rows.push(s);
    // Count candidate targets within this page only; never export raw hrefs or use
    // them as IDs. No navigation to unverified detail routes.
    const candidates=new Set(), publicIds=new Set(), altLabels=new Set();
    for(const a of el.querySelectorAll('a[href]')){
      if(!visible(a))continue;
      try{const u=new URL(a.getAttribute('href'),location.href);if(u.origin!==location.origin||u.username||u.password||u.search||u.hash)continue;
        if(u.pathname.startsWith('/my-summoner/')&&u.href!==location.href)candidates.add(u.href);
        if(collectPaths===true){const m=u.pathname.match(/^\/units\/([1-9][0-9]{0,9})-[a-z0-9-]+\/?$/i);if(m)publicIds.add(m[1]);}
      }catch(e){}
    }
    // Only collect bounded accessible labels on actually rendered images in this row.
    // Native code resolves exact catalog names; decorative alt text is never a name by itself.
    if(collectPaths===true){
      let ambiguous=publicIds.size>1;
      const images=el.querySelectorAll('img[alt],img[aria-label],img[title]');
      if(images.length>32)ambiguous=true;
      else for(const image of images){
        if(!visible(image))continue;
        for(const attr of ['alt','aria-label','title']){
          const value=image.getAttribute(attr);
          if(typeof value!=='string')continue;
          const name=value.trim();
          if(name&&name.length<=256&&safe(name)&&!/(?:www\.|\/my-summoner|[\u0000-\u001f\u007f])/.test(name))altLabels.add(name);
        }
      }
      if(altLabels.size>8)ambiguous=true;
      const labels=Array.from(altLabels).sort(), id=publicIds.size===1?Array.from(publicIds)[0]:'';
      const size=labels.reduce((n,x)=>n+x.length,0)+id.length;
      if(evidenceChars+size>100000)ambiguous=true;else evidenceChars+=size;
      evidence.push(ambiguous?{ambiguous:true,publicId:'',altLabels:[]}:{ambiguous:false,publicId:id,altLabels:labels});
    }
    if(candidates.size===1){
      linked++;const target=Array.from(candidates)[0];targets.add(target);
      if(typeof previousDetailPath==='string'&&new URL(target).pathname===previousDetailPath)previousDetailMatches++;
      if(collectPaths===true){
        const path=new URL(target).pathname;
        if(/^\/my-summoner\/[A-Za-z0-9_./-]{1,512}$/.test(path)&&!path.split('/').some(x=>x==='.'||x==='..')&&!path.includes('//'))paths.push(path);
      }
    }
  }
  const result={version:1,kind:'list',rows,linked,distinctTargets:targets.size,unlabeled};
  if(typeof previousDetailPath==='string')result.previousDetailMatches=previousDetailMatches;
  // Opt-in native in-memory collection ONLY. Normal preview never returns paths.
  if(collectPaths===true&&linked===rows.length&&targets.size===rows.length&&paths.length===rows.length&&new Set(paths).size===rows.length&&unlabeled===0){result.candidatePaths=paths;result.candidateEvidence=evidence;}
  return result;
})(null /* R11_PREVIOUS_DETAIL */, false /* R14_COLLECT_PATHS */)
