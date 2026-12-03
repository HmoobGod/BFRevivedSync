(function(stop){
 'use strict';
 // Local foreground signal only. Never navigate, click, scroll, fetch or return content.
 const key=Symbol.for('bf.revived.sync.category.window.signal.v1');
 let state=window[key];
 function clear(){if(!state)return;state.observer.disconnect();window.removeEventListener('scroll',state.scroll,true);delete window[key];state=null;}
 if(stop||location.origin!=='https://bfrevive.net'||!location.pathname.startsWith('/my-summoner/')||!document.body){clear();return 0;}
 const forbidden='[hidden],[aria-hidden="true"],form,input,textarea,select,script,style,template,[contenteditable="true"]';
 const visible=e=>e&&e.getClientRects().length>0&&getComputedStyle(e).visibility==='visible'&&getComputedStyle(e).display!=='none'&&!e.closest(forbidden);
 const text=e=>(e.innerText||'').replace(/\s+/g,' ').trim().toLowerCase();
 const heads=Array.from(document.querySelectorAll('h1,h2,h3,h4,[role="heading"]')).filter(visible);
 const nodes=document.querySelectorAll('button,[role="tab"]');
 const itemDialog=/^\/my-summoner\/items\/?$/.test(location.pathname)&&Array.from(document.querySelectorAll('[role="dialog"],dialog[open]')).some(visible);
 if(heads.length>100||nodes.length>2000||heads.some(e=>text(e)==='units')||(!itemDialog&&!heads.concat(Array.from(nodes).filter(visible)).some(e=>['items','spheres','squads','account'].includes(text(e))))){clear();return 0;}
 const selector='[role="dialog"],dialog[open],[role="tab"],[role="tablist"],[role="tabpanel"],ul,ol,[role="list"],table,[role="grid"],h1,h2,h3,h4,[role="heading"]';
 const relevant=node=>{const e=node&&node.nodeType===3?node.parentElement:node;return !!(e&&e.nodeType===1&&!e.closest(forbidden)&&(e.closest(selector)||e.matches(selector)||e.querySelector(selector)));};
 if(!state||state.body!==document.body||state.path!==location.pathname){
  clear();
  const s={body:document.body,path:location.pathname,dirty:true,changed:Date.now()};
  const mark=()=>{s.dirty=true;s.changed=Date.now();};
  s.observer=new MutationObserver(records=>{
   if(records.length>1000){mark();return;}
   for(const r of records){if(relevant(r.target)){mark();return;}if(r.type==='childList'&&Array.from(r.addedNodes).concat(Array.from(r.removedNodes)).some(relevant)){mark();return;}}
  });
  s.observer.observe(document.body,{subtree:true,childList:true,characterData:true,attributes:true,attributeFilter:['aria-selected','aria-hidden','hidden','open','aria-controls','data-state','class','alt','title','aria-label','href']});
  s.scroll=e=>{if(e.target===document||e.target===window||relevant(e.target))mark();};
  window.addEventListener('scroll',s.scroll,{capture:true,passive:true});window[key]=state=s;
 }
 // Wait until a rendered change settles. Native code still validates/rechecks the actual view.
 if(!state.dirty||Date.now()-state.changed<650)return 0;
 state.dirty=false;return 1;
})(false /* R42_STOP */)
