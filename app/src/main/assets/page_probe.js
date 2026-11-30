(function () {
  'use strict';
  if (location.origin !== 'https://bfrevive.net' || !location.pathname.startsWith('/my-summoner/')) return null;
  const visible = el => el.getClientRects().length > 0 && getComputedStyle(el).visibility === 'visible' && getComputedStyle(el).display !== 'none' && !el.closest('[hidden],[aria-hidden="true"]');
  const allowed = new Set(['units','spheres','items','squads','account','inventory','name','id','unit id','copy id','instance id','type','level','rarity','element','quantity','count','equipped','leader','member','bb','sbb','sp','imps','elgif','lock','next','previous']);
  const labels = new Set();
  const nodes = document.querySelectorAll('h1,h2,h3,h4,th,[role="columnheader"],[role="tab"],button');
  for (let i=0;i<Math.min(nodes.length,2000);i++) {
    if (!visible(nodes[i])) continue;
    const label = (nodes[i].innerText || '').trim().toLowerCase();
    if (allowed.has(label)) labels.add(label);
  }
  const count = selector => {const nodes=document.querySelectorAll(selector);let n=0;for(let i=0;i<Math.min(nodes.length,10001);i++)if(visible(nodes[i]))n++;return Math.min(n,10000);};
  return {version:1, tables:count('table,[role="table"],[role="grid"]'), rows:count('tbody tr,[role="row"]'), lists:count('ul,ol,[role="list"]'), listItems:count('li,[role="listitem"]'), tabs:count('[role="tab"]'), labels:Array.from(labels).sort()};
})()
