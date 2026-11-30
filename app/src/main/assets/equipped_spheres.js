(function(){
 'use strict';
 // Called only on an accepted owned-unit detail. No recommendation text or image identity inference.
 if(location.origin!=='https://bfrevive.net'||!location.pathname.startsWith('/my-summoner/'))return {};
 const forbidden='[hidden],[aria-hidden="true"],form,input,textarea,select,script,style,template,[contenteditable="true"]';
 const visible=e=>e&&e.getClientRects().length>0&&getComputedStyle(e).visibility==='visible'&&getComputedStyle(e).display!=='none'&&!e.closest(forbidden);
 const text=e=>(e.innerText||'').replace(/\s+/g,' ').trim();
 const safe=s=>s&&s.length<=120&&/\p{L}/u.test(s)&&!/(?:https?:|www\.|\/my-summoner|[\w.+-]+@[\w.-]+\.[a-z]{2,}|\b(?:password|access token|refresh token|session token|authorization code|api key|cookie)\b|[\x00-\x1f\x7f;])/i.test(s);
 const headings=document.querySelectorAll('h1,h2,h3,h4,[role="heading"]');if(headings.length>1000)return {};
 const found=Array.from(headings).filter(e=>visible(e)&&text(e)==='Spheres');if(found.length!==1)return {};
 const h=found[0],panel=h.parentElement;if(!panel||!visible(panel))return {};
 // Require a dedicated section with no other heading and one bounded visible list of cards.
 const sectionHeads=Array.from(panel.querySelectorAll('h1,h2,h3,h4,[role="heading"]')).filter(visible);if(sectionHeads.length!==1||sectionHeads[0]!==h)return {};
 const lists=Array.from(panel.querySelectorAll('ul,ol,[role="list"]')).filter(visible);if(lists.length!==1)return {};
 const cards=Array.from(lists[0].querySelectorAll('li,[role="listitem"]')).filter(visible);if(cards.length<1||cards.length>2)return {};
 const names=[];
 for(const c of cards){if(c.querySelector('li,[role="listitem"]'))return {};
  const labels=Array.from(c.querySelectorAll('strong,b,a[href]')).filter(e=>visible(e)&&!e.querySelector(forbidden)).map(text).filter(safe);
  const unique=[...new Set(labels)];if(unique.length!==1)return {};names.push(unique[0]);
 }
 return {equipped_sphere_names:names.join('; ')};
})()
