/* Exact rendered Items tab only. No requests, synthetic clicks or hidden state. */
(function(root){'use strict';
 const fail=code=>({ok:false,code});
 const visible=e=>e&&e.getClientRects().length>0&&!e.closest('[hidden],[aria-hidden="true"],form,input,textarea,script,template');
 function command(doc,action,tab,top,extent){try{
  const l=doc.location;if(!l||l.origin!=='https://bfrevive.net'||!/^\/my-summoner\/items\/?$/.test(l.pathname)||l.search||l.hash)return fail('WRONG_ROUTE');
  if(doc.querySelector('input[type="password"]'))return fail('AUTH_REQUIRED');
  const pane=doc.querySelector('#bfc-content'),list=doc.querySelector('[aria-label="Your items"]');
  if(!visible(pane)||!visible(list)||!pane.contains(list))return fail('ITEM_LIST_NOT_READY');
  if(Array.from(doc.querySelectorAll('[role="dialog"],dialog[open]')).some(visible))return fail('DIALOG_OPEN');
  if(/too many requests|rate limit(?:ed| exceeded)|\b429\b/i.test((pane.innerText||'').slice(0,4000)))return fail('RATE_LIMITED');
  const tabs=Array.from(doc.querySelectorAll('[role="tab"][aria-selected="true"]')).filter(visible);
  if(tabs.length!==1)return fail('TAB_AMBIGUOUS');
  const selected=(tabs[0].innerText||tabs[0].textContent||'').trim().replace(/\s+/g,' ');
  const match=selected.match(/^(Usable|Materials|Spheres|Evolution|Other) (\d{1,4})$/);
  if(!match||Number(match[2])>2500||(tab&&tab!==selected))return fail('TAB_OR_COUNT_CHANGED');
  const expected=Number(match[2]);const data=root.BFRSyncDOM.readItems(doc);
  // Verified extractor returns the literal selected label, explicit owned count and optional worn count.
  if(data.expected!==expected)return fail('COUNT_MISMATCH');
  const buttons=Array.from(list.querySelectorAll('button'));
  if(buttons.length!==data.rows.length||buttons.some(e=>!visible(e)))return fail('HIDDEN_OR_UNSTABLE_ROWS');
  const names=new Set(),rows=[];
  for(const r of data.rows){if(typeof r.name!=='string'||!r.name.trim()||r.name.trim()!==r.name||r.name.length>256||names.has(r.name)||!Number.isSafeInteger(r.quantity)||r.quantity<0||r.quantity>999999999999||r.worn!==null&&(!Number.isSafeInteger(r.worn)||r.worn<0||r.worn>999999999999))return fail('AMBIGUOUS_ITEM_ROW');names.add(r.name);rows.push({name:r.name,quantity:String(r.quantity),worn:r.worn===null?null:String(r.worn)});}
  const t=pane.scrollTop,v=pane.clientHeight,e=pane.scrollHeight-v;
  if(![t,v,e].every(Number.isFinite)||v<48||t<0||e<0||e>10000000||t>e+2||rows.length>expected||(!rows.length&&expected!==0))return fail('INVALID_ITEM_WINDOW');
  if(action==='read')return {ok:true,tab:selected,expected,top:t,extent:e,viewport:v,bottom:t>=e-2,rows};
  if(action!=='reset'&&action!=='advance')return fail('UNKNOWN_COMMAND');
  if(action==='advance'&&(!Number.isFinite(top)||!Number.isFinite(extent)||Math.abs(top-t)>2||Math.abs(extent-e)>2||t>=e-2))return fail('STALE_GEOMETRY');
  const step=Math.max(1,Math.floor(v*.35)),target=action==='reset'?0:Math.min(e,t+step);
  pane.scrollTo({top:target,behavior:'instant'});const next=pane.scrollTop;
  if(!Number.isFinite(next)||(action==='reset'?next>2:next<=t||next-t>step+2))return fail('SCROLL_STALLED');
  return {ok:true,tab:selected};
 }catch(e){return fail('ITEM_DOM_FAILED');}}
 root.BFRItemScan={command};if(typeof module==='object'&&module.exports)module.exports={command};
})(typeof globalThis!=='undefined'?globalThis:this);
