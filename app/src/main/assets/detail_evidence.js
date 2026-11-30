(function () {
  'use strict';
  // Local, owner-triggered fallback. No attributes, hrefs, page dumps, network,
  // storage, forms or credentials. Only fixed vocabulary and numeric shapes leave JS.
  if(location.origin!=='https://bfrevive.net'||!location.pathname.startsWith('/my-summoner/'))return null;
  const visible=e=>e&&e.getClientRects().length>0&&getComputedStyle(e).visibility==='visible'&&getComputedStyle(e).display!=='none'&&!e.closest('[hidden],[aria-hidden="true"],form,input,textarea,select,script,style');
  const txt=e=>(e.innerText||'').replace(/\s+/g,' ').trim();
  const tags=new Set(['DIV','SPAN','P','DT','DD','LI','UL','OL','SECTION','ARTICLE','DL','STRONG','B','SMALL','LABEL','TD','TH','TR','H1','H2','H3','H4','A','MAIN']);
  const tag=e=>tags.has(e.tagName)?e.tagName:'OTHER';
  const labels=['SBB LV','BB LV','SBB','BB','LEVEL','LV','HP','ATK','DEF','REC','COST','SP','TYPE','RARITY','IMPS','IMP'];
  const labelRe=/\b(?:SBB\s*LV\.?|BB\s*LV\.?|SBB|BB|LEVEL|LV\.?|HP|ATK|DEF|REC|COST|SP|TYPE|RARITY|IMPS?)\b/gi;
  const normalize=s=>s.toUpperCase().replace(/\./g,'').replace(/\s+/g,' ').trim();
  // A tokenizer, not a redaction blacklist: unknown text never leaves the page.
  const tokenRe=/SBB\s*LV\.?|BB\s*LV\.?|\b(?:SBB|BB|LEVEL|LV|HP|ATK|DEF|REC|COST|SP|TYPE|RARITY|IMPS?|MAX|ANIMA|BREAKER|GUARDIAN|ORACLE|LORD|REX|ALPHA|OMNI|GLOBAL|JP|EU|KR|FEMALE|MALE|UNKNOWN|GENDERLESS)\b|[0-9]+(?:,[0-9]+)*|[+/:.,·•|★☆%()=-]|\S+/gi;
  const vocab=new Set(labels.concat(['MAX','ANIMA','BREAKER','GUARDIAN','ORACLE','LORD','REX','ALPHA','OMNI','GLOBAL','JP','EU','KR','FEMALE','MALE','UNKNOWN','GENDERLESS']));
  const symbols={'+':'PLUS','/':'SLASH',':':'COLON','.':'DOT',',':'COMMA','·':'MID','•':'BULLET','|':'BAR','★':'STAR','☆':'STAR','%':'PERCENT','(':'OPEN',')':'CLOSE','=':'EQUAL','-':'DASH'};
  function shape(s){
    const out=[];tokenRe.lastIndex=0;let m;
    while((m=tokenRe.exec(s))!==null&&out.length<32){
      const x=m[0],k=normalize(x);let t;
      if(vocab.has(k))t=k.replace(/ /g,'_');
      else if(/^[0-9]+(?:,[0-9]+)*$/.test(x))t=x.includes(',')?'NUM_GROUPED':'NUM';
      else if(Object.prototype.hasOwnProperty.call(symbols,x))t=symbols[x];
      else t='OTHER';
      if(t!=='OTHER'||out[out.length-1]!=='OTHER')out.push(t);
    }
    return out.join(' ');
  }
  const rules={HP:'hp',ATK:'atk',DEF:'def',REC:'rec',COST:'cost',SP:'sp',LV:'level',LEVEL:'level','BB LV':'bb_level','SBB LV':'sbb_level',BB:'bb_level',SBB:'sbb_level',TYPE:'type',RARITY:'rarity'};
  const num='(?:[0-9]{1,3}(?:,[0-9]{3}){1,3}|[0-9]{1,12})';
  const values={}, observedSpanValues={};
  // R12 device report: exact label+value in a SPAN whose parent is SPAN.
  // The six candidates have no conflicts. Do not infer SP/IMP/burst associations
  // from masked samples; do not admit a generic global label as a unit copy ID.
  const spanCore=['hp','atk','def','rec','cost','level'];
  function value(label,s,observedSpan){
    const key=rules[label];if(!key)return;
    const prefix=label.replace(' ','\\s*')+'\\.?\\s*[:=]?\\s*';
    let pattern=num;
    if(key==='sp')pattern='[0-9]{1,4}\\s*/\\s*[0-9]{1,4}';
    if(key==='level')pattern='(?:MAX|[0-9]{1,4})';
    if(key==='type')pattern='(?:Anima|Breaker|Guardian|Oracle|Lord|Rex|Alpha)';
    if(key==='rarity')pattern='(?:Omni\\+?[0-9]*|[1-8]\\s*[★☆])';
    if(key==='bb_level'||key==='sbb_level')pattern='[0-9]{1,3}';
    const m=s.match(new RegExp('^'+prefix+'('+pattern+')$','i'));
    if(!m)return;
    const v=m[1].replace(/\s+/g,'');
    (values[key]||(values[key]=new Set())).add(v);
    if(observedSpan&&spanCore.includes(key)&&(key!=='level'||label==='LEVEL')){
      (observedSpanValues[key]||(observedSpanValues[key]=new Set())).add(v);
    }
  }
  const nodes=document.querySelectorAll('div,span,p,dt,dd,li,section,article,dl,strong,b,small,label,td,th,tr,h1,h2,h3,h4,a,main');
  if(nodes.length>30000)return {version:1,kind:'evidence',reason:'node_limit',samples:[],fields:{},conflicts:[],scanned:0};
  const samples=[],seen=new Set(),perLabel=new Map();let scanned=0;
  for(const el of nodes){
    if(!visible(el)||el.querySelector('form,input,textarea,select,[hidden],[aria-hidden="true"]'))continue;
    const s=txt(el);if(!s||s.length>72)continue;
    const matches=Array.from(s.matchAll(labelRe));
    if(matches.length!==1)continue;
    const label=normalize(matches[0][0]);if(!labels.includes(label))continue;
    scanned++;
    let e=el;
    for(let depth=0;depth<=3&&e;depth++,e=e.parentElement){
      if(!visible(e)||e.querySelector('form,input,textarea,select,[hidden],[aria-hidden="true"]'))break;
      const t=txt(e);if(t.length>240)break;
      value(label,t,depth===0&&e.tagName==='SPAN'&&e.parentElement&&e.parentElement.tagName==='SPAN'&&visible(e.parentElement));
      const sh=shape(t);if(!sh)continue;
      const sample={label,tag:tag(e),parent:tag(e.parentElement||{}),depth,children:Math.min(e.children?e.children.length:0,99),shape:sh};
      const key=JSON.stringify(sample);
      if(samples.length<48&&(perLabel.get(label)||0)<4&&!seen.has(key)){
        seen.add(key);samples.push(sample);perLabel.set(label,(perLabel.get(label)||0)+1);
      }
    }
  }
  const fields={},conflicts=[];
  for(const key of Object.keys(values).sort()){
    if(values[key].size===1)fields[key]=Array.from(values[key])[0];else conflicts.push(key);
  }
  const result={version:1,kind:'evidence',reason:samples.length?'label_neighborhoods':'no_recognized_labels',samples,fields,conflicts,scanned};
  // Preview-only admission. All six must match the observed structure and agree
  // with broader label evidence. Never merge across copies or imply completeness.
  if(conflicts.length===0&&spanCore.every(k=>observedSpanValues[k]&&observedSpanValues[k].size===1&&observedSpanValues[k].has(fields[k]))){
    result.partialFields=Object.fromEntries(spanCore.map(k=>[k,fields[k]]));
  }
  return result;
})()
