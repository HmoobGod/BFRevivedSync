(function(core){
  'use strict';
  // Invoked only after the established detail gate. Exact visible text patterns
  // from the owner's detail screenshots; no inference from masked/unknown text.
  if(location.origin!=='https://bfrevive.net'||!location.pathname.startsWith('/my-summoner/')||!core)return {};
  const visible=e=>e&&e.getClientRects().length>0&&getComputedStyle(e).visibility==='visible'&&getComputedStyle(e).display!=='none'&&!e.closest('[hidden],[aria-hidden="true"],form,input,textarea,select,script,style')&&!e.querySelector('form,input,textarea,select,[hidden],[aria-hidden="true"],script,style');
  const text=e=>(e.innerText||'').replace(/\s+/g,' ').trim();
  const values=new Map();
  function add(k,v){if(!values.has(k))values.set(k,new Set());values.get(k).add(v);}
  const num='(?:[0-9]{1,3}(?:,[0-9]{3}){1,3}|[0-9]{1,12})';
  const imp=new RegExp('^(HP|ATK|DEF|REC)\\s*:?\\s*('+num+')\\s*\\+\\s*('+num+')\\s*imps?$','i');
  const header=/^(Anima|Breaker|Guardian|Oracle|Lord|Rex|Alpha)\s*[·•]\s*(Omni(?:\+[0-9]{1,2})?|[1-8]\s*[★☆])\s*[·•]\s*(Global|JP|EU|KR)\s*[·•]\s*(Female|Male|Unknown|Other|Genderless)$/i;
  const sp=/^SP\s*(?:spent\s+)?([0-9]{1,4})\s*(?:\/|of)\s*([0-9]{1,4})$/i;
  const burst=/^(BB|SBB)\s*Lv\.?\s*:?\s*([0-9]{1,3})(?:\s+(BB|SBB)\s*Lv\.?\s*:?\s*([0-9]{1,3}))?$/i;
  const nodes=document.querySelectorAll('div,span,p,section,article,dl,dt,dd,b,strong,small,li');
  if(nodes.length>30000)return {};
  for(const e of nodes){
    if(!visible(e))continue;const s=text(e);if(s.length>240||!s)continue;let m;
    if((m=s.match(header))){add('type',m[1][0].toUpperCase()+m[1].slice(1).toLowerCase());add('rarity',m[2].replace(/\s+/g,'').replace(/^omni/i,'Omni'));}
    if((m=s.match(sp))&&Number(m[1])<=Number(m[2]))add('sp_pair',m[1]+'/'+m[2]);
    if((m=s.match(burst))){if(m[3]&&m[1].toLowerCase()===m[3].toLowerCase())continue;add(m[1].toLowerCase()+'_level',m[2]);if(m[3])add(m[3].toLowerCase()+'_level',m[4]);}
    if((m=s.match(imp))){const k=m[1].toLowerCase();if(typeof core[k]==='string'&&m[2].replace(/,/g,'')===core[k].replace(/,/g,''))add(k+'_imps',m[3]);}
  }
  const links=document.querySelectorAll('a[href]');if(links.length>5000)return {};
  const squads=new Set();
  for(const a of links){if(!visible(a))continue;const s=text(a);try{
    const u=new URL(a.getAttribute('href'),location.href);if(u.origin!==location.origin||u.username||u.password||u.search||u.hash)continue;
    if(/^see it in the unit finder$/i.test(s)){const m=u.pathname.match(/^\/units\/([0-9]{1,10})-[a-z0-9-]+\/?$/i);if(m)add('catalog_unit_id',m[1]);}
    const m=s.match(/^see the plan for (raid squad|squad) ([1-9][0-9]?)$/i);
    if(m&&u.pathname.startsWith('/my-summoner/'))squads.add((m[1].toLowerCase()==='raid squad'?'Raid squad ':'Squad ')+m[2]);
  }catch(e){}}
  const out={};for(const [k,v] of values)if(v.size===1){const value=Array.from(v)[0];if(k==='sp_pair'){[out.sp_spent,out.sp_capacity]=value.split('/');}else out[k]=value;}
  if(!out.type||!out.rarity){delete out.type;delete out.rarity;}
  if(squads.size>0&&squads.size<=10){const s=Array.from(squads).sort().join('; ');if(s.length<=160)out.squad_assignments=s;}
  return out;
})(null /* R18_CORE */)
