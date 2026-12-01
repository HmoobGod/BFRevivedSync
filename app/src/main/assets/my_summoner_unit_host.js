/* R50: synchronous native-driven commands. Reuses verified extractor v1.
 * Native calls run on the exact Units route; no permanent JS bridge, network or navigation. */
(function(root){
 'use strict';
 const reject=code=>({ok:false,code});
 const visible=e=>!!e&&e.getClientRects().length>0&&!e.closest('[hidden],[aria-hidden="true"],form,input,textarea,script,template');
 function command(doc,action,expectedTop,expectedExtent,move){
  try {
   const loc=doc.location;
   if(!loc||loc.origin!=='https://bfrevive.net'||!/^\/my-summoner\/units\/?$/.test(loc.pathname)||loc.search||loc.hash)return reject('WRONG_ROUTE');
   if(doc.querySelector('input[type="password"]'))return reject('AUTH_REQUIRED');
   const pane=doc.querySelector('#bfc-content'),list=doc.querySelector('[aria-label="Your units"]');
   if(!visible(pane)||!visible(list)||!pane.contains(list))return reject('PAGE_NOT_READY');
   if(Array.from(doc.querySelectorAll('[role="dialog"],dialog[open]')).some(visible))return reject('DIALOG_OPEN');
   const text=(pane.innerText||'').slice(0,4000);
   if(/too many requests|rate limit(?:ed| exceeded)|\b429\b/i.test(text))return reject('RATE_LIMITED');
   const f=root.BFRSyncDOM.readUnitWindow(doc);
   const extent=f.height-f.viewport;
   if(![f.top,f.height,f.viewport,extent].every(Number.isFinite)||f.viewport<48||extent<0||extent>10000000||f.top<0||f.top>extent+2)return reject('INVALID_GEOMETRY');
   if(!Number.isSafeInteger(f.counts.total)||f.counts.total<1||f.counts.total>5000||f.counts.shown!==f.counts.total)return reject('COUNT_OR_FILTER');
   if(!f.rows.length||f.rows.length>5000)return reject('NO_ROWS');
   const links=Array.from(list.querySelectorAll('a[href]')).filter(e=>/^\/my-summoner\/units\/\d+$/.test(e.getAttribute('href')||''));
   if(links.length!==f.rows.length||links.some(e=>!visible(e)))return reject('HIDDEN_OR_UNSTABLE_ROWS');
   if(action==='read')return {ok:true,total:f.counts.total,shown:f.counts.shown,top:f.top,extent,viewport:f.viewport,bottom:f.atBottom,rows:f.rows.map(r=>({copyId:r.copyId,route:r.sourceRoute,label:r.rawLabel,observedAt:r.observedAt}))};
   if(action!=='reset'&&action!=='advance'&&action!=='recover')return reject('UNKNOWN_COMMAND');
   if(action!=='reset'&&(!Number.isFinite(expectedTop)||!Number.isFinite(expectedExtent)||Math.abs(expectedTop-f.top)>2||Math.abs(expectedExtent-extent)>2))return reject('STALE_GEOMETRY');
   if(action==='advance'&&f.atBottom)return reject('AT_BOTTOM');
   const fraction=move===undefined?0.75:move;
   if(action==='advance'&&(!Number.isFinite(fraction)||fraction<0.1||fraction>0.75))return reject('INVALID_STEP');
   const step=Math.max(1,Math.floor(f.viewport*(action==='advance'?fraction:0.75)));
   if(action==='recover'&&(!Number.isFinite(move)||move<0||move>=f.top-0.1||f.top-move>step+2))return reject('INVALID_RECOVERY');
   const target=action==='reset'?0:action==='recover'?move:Math.min(extent,f.top+step);
   pane.scrollTo({top:target,behavior:'instant'});
   const next=pane.scrollTop;
   if(!Number.isFinite(next)||(action==='reset'?next>2:action==='recover'?Math.abs(next-target)>2||next>=f.top:next<=f.top||next-f.top>step+2))return reject('SCROLL_STALLED');
   return {ok:true,top:next};
  } catch(e){return reject('DOM_READ_FAILED');}
 }
 root.BFRSyncUnitHost={command};
 if(typeof module==='object'&&module.exports)module.exports={command};
})(typeof globalThis!=='undefined'?globalThis:this);
