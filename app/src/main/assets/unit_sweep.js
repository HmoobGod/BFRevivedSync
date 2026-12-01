(function(direction, expectedTop, expectedExtent, categoryMode){
 'use strict';
 // Owner-initiated local scrolling of one already rendered inventory list.
 // No tab clicks, direct network requests, hidden state, or unit-detail navigation.
 const stop=()=>({kind:'STOP'});
 if(location.origin!=='https://bfrevive.net'||!location.pathname.startsWith('/my-summoner/')||(direction!==-1&&direction!==1))return stop();
 const blocked='[hidden],[aria-hidden="true"],form,input,textarea,select,script,style,template,[contenteditable="true"]';
 const visible=e=>e&&e.getClientRects().length>0&&getComputedStyle(e).visibility==='visible'&&getComputedStyle(e).display!=='none'&&!e.closest(blocked);
 const heads=Array.from(document.querySelectorAll('h1,h2,h3,h4,[role="heading"]')).filter(visible);
 if(heads.length>100||(!categoryMode&&!heads.some(e=>(e.innerText||'').trim().toLowerCase()==='units'))||Array.from(document.querySelectorAll('[role="dialog"],dialog[open]')).some(visible))return stop();
 const lists=Array.from(document.querySelectorAll(categoryMode?'ul,ol,[role="list"],table,[role="table"]':'ul,ol,[role="list"]')).filter(visible);
 if(lists.length!==1)return stop();
 const root=document.scrollingElement, candidates=[];
 for(let e=lists[0],i=0;e&&i<40;e=e.parentElement,i++){
  if(!visible(e))return stop();
  if(e===root)break;
  if(e.scrollHeight-e.clientHeight>2&&/^(auto|scroll)$/.test(getComputedStyle(e).overflowY))candidates.push(e);
 }
 if(root&&root.scrollHeight-root.clientHeight>2)candidates.push(root);
 if(candidates.length===0)return expectedExtent<0?{kind:'END'}:stop();
 if(candidates.length!==1)return expectedExtent<0?{kind:'LIMIT'}:stop();
 const e=candidates[0], h=e.clientHeight, extent=e.scrollHeight-h, top=e.scrollTop;
 if(![h,extent,top].every(Number.isFinite)||h<48||extent<0||extent>10000000||top<0||top>extent+2)return stop();
 if(expectedExtent>=0&&(Math.abs(expectedExtent-extent)>2||Math.abs(expectedTop-top)>2))return stop();
 if(direction===-1&&top<=2)return {kind:'TOP',top,extent};
 if(direction===1&&top>=extent-2)return {kind:'END',top,extent};
 const step=Math.max(1,Math.floor(h*0.45));
 const target=Math.max(0,Math.min(extent,top+direction*step));
 // Standard scroll only, no synthetic events. Stop if snap/clamping jumps beyond overlap budget.
 e.scrollTo({top:target,behavior:'instant'});
 const next=e.scrollTop;
 if(!Number.isFinite(next)||direction*(next-top)<=0||Math.abs(next-top)>step+2)return stop();
 return {kind:'MOVED',top:next,extent};
})(-1 /* R44_DIRECTION */, -1 /* R44_TOP */, -1 /* R44_EXTENT */, false /* R45_CATEGORY */)
