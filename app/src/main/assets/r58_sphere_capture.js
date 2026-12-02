/* R58: read only an owner-opened sphere dialog. Never click, navigate or request. */
(function(root){'use strict';
const fail=code=>({ok:false,code});
const visible=e=>e&&e.getClientRects().length>0&&!e.closest('[hidden],[aria-hidden="true"],form,input,textarea,script,template');
const safe=s=>typeof s==='string'&&s.trim()===s&&s.length>0&&s.length<=63&&!/(https?:|www\.|\/my-summoner|[\w.+-]+@[\w.-]+\.[a-z]{2,}|\b(?:password|access token|refresh token|session token|authorization code|api key|cookie)\b|[\x00-\x1f\x7f])/i.test(s);
const lines=s=>s.split('\n').map(x=>x.trim()).filter(Boolean);
function parseText(raw){
 if(typeof raw!=='string'||raw.length>32768)return null;
 const p=lines(raw);if(!safe(p[0])||!/^Sphere · [1-7]★$/.test(p[1]||''))return null;
 const a=p.indexOf('Worn by'),b=p.indexOf('Suits in Squad 1');
 if(a<2||b<=a||p.lastIndexOf('Worn by')!==a||p.lastIndexOf('Suits in Squad 1')!==b)return null;
 const prefix=p.slice(2,a),section=p.slice(a+1,b),counts={};
 for(const [label,key] of [['Held','sphere_held_count'],['Worn','sphere_worn_count'],['Free','sphere_free_count']]){
  const vals=prefix.map(s=>s.match(new RegExp('^'+label+' ([0-9]{1,12})$'))).filter(Boolean);
  if(vals.length>1)return null;if(vals.length===1)counts[key]=vals[0][1];
 }
 if(!('sphere_held_count' in counts))return null;
 if('sphere_worn_count' in counts&&Number(counts.sphere_worn_count)>Number(counts.sphere_held_count))return null;
 if('sphere_free_count' in counts&&Number(counts.sphere_free_count)>Number(counts.sphere_held_count))return null;
 if('sphere_worn_count' in counts&&'sphere_free_count' in counts&&Number(counts.sphere_worn_count)+Number(counts.sphere_free_count)!==Number(counts.sphere_held_count))return null;
 const none=section.includes('No unit wears it.');
 if(none&&(section.length!==1||Number(counts.sphere_worn_count||'0')!==0))return null;
 return {name:p[0],rarity:p[1].match(/[1-7]/)[0],counts,none};
}
function uniqueHeading(dialog,label){
 const nodes=Array.from(dialog.querySelectorAll('*'));if(nodes.length>4096)return null;
 const matches=nodes.filter(e=>visible(e)&&(e.innerText||'').trim()===label);
 // Pick deepest matching visible element, not a wrapper containing the heading.
 const deepest=matches.filter(e=>!matches.some(f=>e!==f&&e.contains(f)));
 return deepest.length===1?deepest[0]:null;
}
function before(a,b){return a!==b&&!a.contains(b)&&!b.contains(a)&&!!(a.compareDocumentPosition(b)&4);}
function read(doc){try{
 const l=doc.location;if(!l||l.origin!=='https://bfrevive.net'||!/^\/my-summoner\/items\/?$/.test(l.pathname)||l.search||l.hash)return fail('WRONG_ROUTE');
 if(doc.querySelector('input[type="password"]'))return fail('AUTH_REQUIRED');
 const dialogs=Array.from(doc.querySelectorAll('[role="dialog"],dialog[open]')).filter(visible);
 if(!dialogs.length)return fail('NO_DIALOG');if(dialogs.length!==1)return fail('DIALOG_AMBIGUOUS');
 const dialog=dialogs[0],raw=dialog.innerText||'';
 if(/too many requests|rate limit(?:ed| exceeded)/i.test(raw.slice(0,4000)))return fail('RATE_LIMITED');
 const parsed=parseText(raw);if(!parsed)return fail('SPHERE_LAYOUT_UNKNOWN');
 const start=uniqueHeading(dialog,'Worn by'),end=uniqueHeading(dialog,'Suits in Squad 1');
 if(!start||!end||!before(start,end))return fail('WEARER_SCOPE_UNKNOWN');
 const links=Array.from(dialog.querySelectorAll('a[href]'));if(links.length>256)return fail('LINK_LIMIT');
 const ids=new Set();
 for(const a of links){
  if(!before(start,a)||!before(a,end))continue;
  const m=(a.getAttribute('href')||'').match(/^\/my-summoner\/units\/([0-9]{1,32})$/);
  if(!m)continue;
  if(!visible(a)||ids.has(m[1]))return fail('WEARER_LINK_AMBIGUOUS');
  ids.add(m[1]);
 }
 if(parsed.none&&ids.size)return fail('WEARER_CONFLICT');
 if(!parsed.none&&(!ids.size||!('sphere_worn_count' in parsed.counts)||ids.size>Number(parsed.counts.sphere_worn_count)))return fail('WEARER_COUNT_UNKNOWN');
 if(ids.size>64)return fail('WEARER_LIMIT');
 const rows=[{name:parsed.name,rarity:parsed.rarity,sphere_evidence:parsed.none?'explicit_no_wear':'rendered_wearer_links',...parsed.counts},...Array.from(ids).sort().map(id=>({name:parsed.name,wearer_copy_id:id}))];
 return {ok:true,tab:'Sphere wearers: '+parsed.name,rows};
}catch(e){return fail('SPHERE_READ_FAILED');}}
root.BFRSphereCapture={read};if(typeof module==='object'&&module.exports)module.exports={read,parseText};
})(typeof globalThis!=='undefined'?globalThis:this);
