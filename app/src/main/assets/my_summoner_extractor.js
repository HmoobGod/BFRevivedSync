/* BF Revived Sync rendered-DOM adapter v1.0; no network or credential access. */
(function (root, factory) {
  const api = factory();
  if (typeof module === 'object' && module.exports) module.exports = api;
  else root.BFRSyncDOM = api;
})(typeof globalThis !== 'undefined' ? globalThis : this, function () {
  'use strict';
  const VERSION = '1.0.0';
  const now = () => new Date().toISOString();
  const number = s => s == null ? null : Number(String(s).replace(/,/g, ''));
  const text = e => e ? (e.innerText || e.textContent || '').trim() : '';
  const all = (e, s) => Array.from(e.querySelectorAll(s));
  function counts(raw) {
    const m = String(raw).match(/Showing\s+([\d,]+)\s+of\s+([\d,]+)/i);
    return m ? {shown: number(m[1]), total: number(m[2]), raw} : {shown:null,total:null,raw};
  }
  function parseUnitLabel(rawLabel) {
    const m = String(rawLabel || '').match(/^(.*), (Omni|\d+★) ([a-z]*), level (max|\d+)(?:,|$)/i);
    return {name:m?.[1] || null, rarity:m?.[2] || null, element:m?.[3] || null,
      level:m && m[4] !== 'max' ? number(m[4]) : null, levelIsMax:m ? m[4] === 'max' : null,
      typing:null, locked:/, locked(?:,|$)/.test(rawLabel || '') ? true : null};
  }
  function readUnitWindow(doc) {
    const list = doc.querySelector('[aria-label="Your units"]');
    const pane = doc.querySelector('#bfc-content');
    if (!list || !pane) throw new Error('UNIT_LIST_NOT_READY');
    const raw = all(doc, '[role="status"]').map(text).join('\n');
    const rows = all(list, 'a[href]').map(a => {
      const route = a.getAttribute('href');
      const m = route?.match(/^\/my-summoner\/units\/(\d+)$/);
      if (!m) return null;
      const rawLabel = a.getAttribute('aria-label');
      return {copyId:m[1], sourceRoute:route, rawLabel, rawText:text(a),
        observedAt:now(), ...parseUnitLabel(rawLabel), detailStatus:'not_requested'};
    }).filter(Boolean);
    return {rows, counts:counts(raw), top:pane.scrollTop, height:pane.scrollHeight,
      viewport:pane.clientHeight, atBottom:pane.scrollTop + pane.clientHeight >= pane.scrollHeight - 2};
  }
  function readItems(doc) {
    const tab = doc.querySelector('[role="tab"][aria-selected="true"]');
    const list = doc.querySelector('[aria-label="Your items"]');
    if (!tab || !list) throw new Error('ITEM_LIST_NOT_READY');
    const category = text(tab), match = category.match(/^(.*?)\s+(\d+)$/);
    const rows = all(list,'button').map(e => {
      const rawLabel=e.getAttribute('aria-label'), rawText=text(e);
      const m=rawLabel?.match(/^(.*), ([\d,]+) owned$/), worn=rawText.match(/([\d,]+) worn/);
      return {category:match?.[1] || category, rawLabel, rawText, name:m?.[1] || null,
        quantity:m?number(m[2]):null, worn:worn?number(worn[1]):null, itemId:null,
        assetUrl:e.querySelector('img')?.getAttribute('src') || null, observedAt:now()};
    });
    const expected=match?number(match[2]):null;
    return {category,rows,expected,complete:expected!==null && rows.length===expected,
      allowDeletions:false}; // Categories overlap; asset IDs are NOT inventory IDs.
  }
  function readFormation(doc) {
    const formation=doc.querySelector('[aria-label$=" formation"]');
    if (!formation) throw new Error('FORMATION_NOT_READY');
    return {rawLabel:formation.getAttribute('aria-label'), rawText:text(formation),
      observedAt:now(), members:all(formation,'a[href]').map((a,displayOrder)=>{
        const m=a.getAttribute('href')?.match(/^\/my-summoner\/units\/(\d+)$/);
        return m?{copyId:m[1],rawLabel:a.getAttribute('aria-label'),displayOrder,positionCode:null}:null;
      }).filter(Boolean)};
  }
  function readAccount(doc) {
    const pane=doc.querySelector('#bfc-content');
    const rawText=text(pane).split('\n').filter(l=>!/@|Signed in|Signs .*out/.test(l)).join('\n');
    if(!rawText.includes('Currencies') || !rawText.includes('Unit box')) throw new Error('ACCOUNT_NOT_READY');
    return {sourceRoute:'/my-summoner/account',rawText,observedAt:now()};
  }
  function readSquadCards(doc) {
    const pane=doc.querySelector('#bfc-content');
    if(!pane) throw new Error('SQUAD_LIST_NOT_READY');
    return {rawText:text(pane),observedAt:now(),cards:all(pane,'a[href]').map(a=>{
      const route=a.getAttribute('href');
      if(!/^\/my-summoner\/squads\/\d+(?:\?kind=(?:raid|summoner))?$/.test(route || '')) return null;
      return {route,rawLabel:a.getAttribute('aria-label'),rawText:text(a)};
    }).filter(Boolean)};
  }
  function readSphereDialog(doc) {
    const dialog=doc.querySelector('[role="dialog"]');
    if(!dialog) throw new Error('SPHERE_DIALOG_NOT_READY');
    return {rawLabel:dialog.getAttribute('aria-label'),rawText:text(dialog),observedAt:now(),
      unitLinks:all(dialog,'a[href]').map(a=>{
        const m=a.getAttribute('href')?.match(/^\/my-summoner\/units\/(\d+)$/);
        return m?{copyId:m[1],rawLabel:text(a),relation:'unknown_until_Worn_by_section_confirmed'}:null;
      }).filter(Boolean)};
  }
  function readUnitDetail(doc, copyId) {
    if (!/^\d+$/.test(copyId)) throw new Error('INVALID_COPY_ID');
    const pane=doc.querySelector('#bfc-content');
    const back=all(doc,'a[href]').some(a=>a.getAttribute('href')==='/my-summoner/units' && text(a)==='All units');
    const rawText=text(pane);
    if (!back || rawText.length<80 || /Opening /.test(rawText)) throw new Error('DETAIL_NOT_READY');
    const bb=rawText.match(/BB level (\d+)/), sbb=rawText.match(/SBB level (\d+)/);
    const sp=rawText.match(/SP spent (\d+) of (\d+)/);
    const typing=rawText.match(/^(?:OMNI\n)?[^\n]+\n(Lord|Anima|Breaker|Guardian|Oracle|Rex)(?:\n|$)/);
    return {copyId,rawText,observedAt:now(),bbLevel:bb?number(bb[1]):null,
      typing:typing?.[1] || null,
      sbbLevel:sbb?number(sbb[1]):null,spSpent:sp?number(sp[1]):null,spTotal:sp?number(sp[2]):null,
      // Never interpret recommendations or the generic enhancement list as selected picks.
      selectedSpIds:null,definitionId:null,equipment:null};
  }
  function mergeRows(map, rows, errors) {
    for (const row of rows) {
      if (!/^\d+$/.test(row.copyId || '')) {errors.push({code:'INVALID_COPY_ID'});continue;}
      const previous=map.get(row.copyId);
      if (previous && previous.rawLabel!==row.rawLabel) errors.push({code:'ROW_CHANGED',copyId:row.copyId});
      map.set(row.copyId,{...row,firstObservedAt:previous?.firstObservedAt || row.observedAt});
    }
  }
  /** Driver: reset(), read(), scroll(), settle(), checkpoint(snapshot).
   * Host must serialize UI access and wait for two stable renders after navigation.
   * Every failure returns captured rows; it never authorizes deletions.
   */
  async function collectUnits(driver, options={}) {
    const map=new Map(), errors=[], startedAt=now();
    const maxSteps=options.maxSteps ?? 1000, maxStalls=options.maxStalls ?? 5;
    let first=null,last=null,stalls=0, bottomReads=0, finished=false;
    const checkpoint=async()=>{if(driver.checkpoint) await driver.checkpoint({units:Array.from(map.values()),errors:[...errors],startedAt,complete:false});};
    try {
      await driver.reset(); await driver.settle();
      for(let step=0;step<maxSteps;step++) {
        if(options.signal?.aborted) throw new Error('ABORTED');
        const frame=await driver.read();
        if(!first) {first=frame;if(frame.top>2) errors.push({code:'NOT_STARTED_AT_TOP'});}
        const size=map.size, previousTop=last?.top; mergeRows(map,frame.rows,errors);last=frame;
        if(first.counts?.total!==frame.counts?.total) errors.push({code:'COUNT_CHANGED'});
        if(frame.counts?.shown!==frame.counts?.total) errors.push({code:'FILTER_ACTIVE_OR_UNKNOWN'});
        bottomReads=frame.atBottom?bottomReads+1:0;
        await checkpoint();
        if(bottomReads>=2) {finished=true;break;}
        stalls=map.size===size && previousTop===frame.top ? stalls+1:0;
        if(stalls>=maxStalls) throw new Error('SCROLL_STALLED');
        if(!frame.atBottom) await driver.scroll();
        await driver.settle();
      }
      if(!finished) errors.push({code:'STEP_LIMIT'});
    } catch(e) { errors.push({code:String(e.message || 'EXTRACTION_FAILED')}); }
    const expected=last?.counts?.total ?? null;
    const complete=finished && errors.length===0 && expected!==null && map.size===expected;
    return {schemaVersion:1,source:'authenticated-rendered-dom',startedAt,finishedAt:now(),
      units:Array.from(map.values()),errors,verification:{expected,uniqueCopies:map.size,
        countStart:first?.counts || null,countEnd:last?.counts || null,reachedBottom:!!last?.atBottom,
        listComplete:complete,detailComplete:false,allowDeletions:false}};
  }
  async function selectiveDetails(driver, units, ids, options={}) {
    const available=new Map(units.map(u=>[u.copyId,u]));
    const unique=Array.from(new Set(ids)), limit=options.maxDetails ?? 7;
    if(unique.length>limit) throw new Error('DETAIL_BUDGET_EXCEEDED');
    const details=[],errors=[];
    for(const id of unique) {
      const row=available.get(id);
      if(!row || row.sourceRoute!==`/my-summoner/units/${id}`) {errors.push({copyId:id,code:'NOT_IN_CAPTURE'});continue;}
      try {
        if(options.signal?.aborted) throw new Error('ABORTED');
        if(details.length) await new Promise(r=>setTimeout(r,options.minIntervalMs ?? 1500));
        await driver.openObservedRoute(row.sourceRoute);
        await driver.settle();
        const value=await driver.detail(id);
        if(value.copyId!==id) throw new Error('WRONG_DETAIL_COPY');
        details.push(value);
        if(driver.checkpoint) await driver.checkpoint({details:[...details],errors:[...errors]});
      } catch(e) {
        errors.push({copyId:id,code:String(e.message || 'DETAIL_FAILED')});
        // Stop on rate limiting, authentication or any unknown detail failure.
        break;
      }
    }
    return {details,errors,requested:unique.length,complete:errors.length===0&&details.length===unique.length};
  }
  /** For an already authenticated Android WebView ONLY. No hidden state access.
   * Does not navigate. Native host opens only observed routes on bfrevive.net.
   */
  function domDriver(doc, options={}) {
    let previous='',stable=0;
    function assertPage() {
      const loc=doc.location;
      if(loc && (loc.origin!=='https://bfrevive.net' || !loc.pathname.startsWith('/my-summoner/'))) throw new Error('WRONG_ORIGIN_OR_ROUTE');
      if(doc.querySelector('input[type="password"]')) throw new Error('AUTH_REQUIRED');
      const pane=doc.querySelector('#bfc-content');
      if(!pane) throw new Error('PAGE_NOT_READY_OR_RATE_LIMITED');
      return pane;
    }
    return {
      async reset(){assertPage().scrollTop=0;},
      async read(){assertPage();return readUnitWindow(doc);},
      async scroll(){const p=assertPage();p.scrollTop=Math.min(p.scrollHeight-p.clientHeight,p.scrollTop+Math.max(1,Math.floor(p.clientHeight*0.75)));},
      async settle(){
        stable=0;previous='';
        for(let i=0;i<40;i++) {
          await new Promise(r=>setTimeout(r,options.pollMs ?? 150));
          assertPage();
          const list=doc.querySelector('[aria-label="Your units"]');
          const sig=list?all(list,'a[href]').map(a=>a.getAttribute('href')+'|'+a.getAttribute('aria-label')).join('\n'):'';
          stable=sig && sig===previous?stable+1:0; previous=sig;
          if(stable>=2) return;
        }
        throw new Error('DOM_DID_NOT_SETTLE');
      },
      checkpoint:options.checkpoint
    };
  }
  return {VERSION,counts,parseUnitLabel,readUnitWindow,readItems,readFormation,readUnitDetail,
    readAccount,readSquadCards,readSphereDialog,
    collectUnits,selectiveDetails,domDriver};
});
