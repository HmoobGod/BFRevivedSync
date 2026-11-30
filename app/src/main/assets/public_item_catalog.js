(function(){
 'use strict';
 const suffixes={'/items/spheres/':'Sphere','/items/ls-spheres/':'LS Sphere','/items/materials/':'Material','/items/evolution-items/':'Evolution item','/items/boosters/':'Booster','/items/consumables/':'Consumable'};
 if(location.origin!=='https://bfrevive.net'||!Object.prototype.hasOwnProperty.call(suffixes,location.pathname)||location.search||location.hash)return null;
 const visible=e=>e&&e.getClientRects().length>0&&getComputedStyle(e).visibility==='visible'&&getComputedStyle(e).display!=='none'&&!e.closest('[hidden],[aria-hidden="true"],form,input,textarea,select,script,style');
 const links=document.querySelectorAll('a[href]');if(links.length>5000)return null;
 const result=new Map();let chars=0;
 for(const e of links){if(!visible(e))continue;const href=e.getAttribute('href');if(!href||href.length>300)continue;
   const m=href.match(/^(?:https:\/\/bfrevive\.net)?\/items\/([1-9][0-9]{0,9})-[a-z0-9]+(?:-[a-z0-9]+)*\/$/);if(!m)continue;
   const name=(e.innerText||'').replace(/\s+/g,' ').trim();if(!name||name.length>256||/(?:https?:|www\.|\/my-summoner|[\w.+-]+@[\w.-]+\.[a-z]{2,}|[\x00-\x1f\x7f])/i.test(name))continue;
   if(result.has(m[1])&&result.get(m[1])!==name)return null;
   if(!result.has(m[1])){chars+=name.length;if(chars>250000||result.size>=2500)return null;result.set(m[1],name);}
 }
 if(!result.size)return null;
 return {version:1,section:location.pathname,entries:Array.from(result,([id,label])=>({id,label}))};
})()
