(function(stop){
  'use strict';
  // A local, passive DOM change signal. No data, routes, network requests, clicks,
  // synthetic scrolling, storage access or native bridge. The native caller consumes
  // at a bounded cadence only on an owner-authorized foreground Units collection.
  const key=Symbol.for('bf.revived.sync.unit.window.signal.v1');
  let current=window[key];
  function clear(){
    if(!current)return;
    try{current.observer.disconnect();window.removeEventListener('scroll',current.scroll,true);}catch(e){}
    try{delete window[key];}catch(e){}
    current=null;
  }
  if(stop||location.origin!=='https://bfrevive.net'||!location.pathname.startsWith('/my-summoner/')){clear();return 0;}
  const visible=e=>e.getClientRects().length>0&&getComputedStyle(e).visibility==='visible'&&getComputedStyle(e).display!=='none'&&!e.closest('[hidden],[aria-hidden="true"],form,input,textarea,select,script,style');
  const heads=Array.from(document.querySelectorAll('h1,h2,h3,h4,[role="heading"]')).filter(visible);
  if(heads.length>100||!heads.some(e=>(e.innerText||'').trim().toLowerCase()==='units')){clear();return 0;}
  const lists=Array.from(document.querySelectorAll('ul,ol,[role="list"]')).filter(visible);
  if(lists.length!==1){clear();return 0;}
  const list=lists[0];
  if(!current||current.list!==list||current.path!==location.pathname){
    clear();
    const state={list,path:location.pathname,dirty:true};
    state.scroll=e=>{const target=e.target;if(target===document||target===window||target===list||(target&&typeof target.contains==='function'&&(target.contains(list)||list.contains(target))))state.dirty=true;};
    state.observer=new MutationObserver(()=>{state.dirty=true;});
    state.observer.observe(list,{subtree:true,childList:true,characterData:true,attributes:true,attributeFilter:['href','alt','title','aria-label','hidden','aria-hidden']});
    window.addEventListener('scroll',state.scroll,{capture:true,passive:true});
    window[key]=current=state;
  }
  const dirty=current.dirty;current.dirty=false;return dirty?1:0;
})(false /* R40_STOP */)
