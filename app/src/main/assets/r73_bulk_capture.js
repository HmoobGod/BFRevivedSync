/* Observe the result already parsed by the normal Items page. */
(function (root, installationKey) {
  'use strict';
  const origin = 'https://bfrevive.net';
  const route = '/my-summoner/items';
  if (root !== root.top || root.location.origin !== origin || root.location.pathname !== route ||
      root.location.search || root.location.hash || root.__bfBulkCapture || !root.Response) return;

  const proto = root.Response.prototype, original = proto.json;
  const obj = value => value !== null && typeof value === 'object' && !Array.isArray(value);
  const own = (value, key) => Object.prototype.hasOwnProperty.call(value, key);
  const whole = value => Number.isSafeInteger(value) && value >= 0;
  const id = value => (whole(value) || typeof value === 'string') &&
    /^[1-9][0-9]{0,31}$/.test(String(value)) ? String(value) : null;
  const label = value => typeof value === 'string' && value.length > 0 && value.length <= 256 &&
    value === value.trim() && !/(https?:|www\.|\/my-summoner|[\w.+-]+@[\w.-]+\.[a-z]{2,}|\b(?:password|access token|refresh token|session token|authorization code|api key|cookie)\b|[\x00-\x1f\x7f])/i.test(value);

  function fields(row, numeric, labels = [], booleans = []) {
    const out = {};
    if (!obj(row)) return out;
    for (const key of numeric) if (whole(row[key])) out[key] = String(row[key]);
    for (const key of labels) if (label(row[key])) out[key] = row[key];
    for (const key of booleans) if (typeof row[key] === 'boolean') out[key] = String(row[key]);
    return out;
  }
  function nested(out, prefix, row, keys) {
    for (const [key, value] of Object.entries(fields(row, keys))) out[prefix + '_' + key] = value;
  }
  function ids(values, limit, slots) {
    if (!Array.isArray(values) || values.length > limit) return null;
    const result = [];
    for (const value of values) {
      const entry = slots && (value === null || value === 0) ? 'empty' : id(value);
      if (entry === null) return null;
      result.push(entry);
    }
    return result.join(',');
  }

  function agreed(pairs,parse) {
    const values=pairs.filter(([o,k])=>obj(o)&&own(o,k)).map(([o,k])=>parse(o[k]));
    return values.length && values[0]!=null && values.every(x=>x===values[0]) ? values[0] : null;
  }
  function project(body) {
    const profile = obj(body) && body.ok === true ? body.data : null;
    if (!obj(profile) || !obj(profile.player) || !Array.isArray(profile.units)) return {code:'PROFILE_SHAPE'};
    const player = profile.player, expected = player.unit_box?.used;
    if (!whole(expected) || expected < 1 || expected > 5000 || profile.units.length !== expected) return {code:'UNIT_COUNT'};
    const units = [], items = [], squads = [], unique = new Set();
    let detailed = 0;
    // omni_level presence verified on the live profile in R82. The public
    // OmniPlus schema establishes 0..3; other candidate fields remain count-only.
    const candidates = ['omni_level','fe_sp','fe_used_sp','fe_max_sp','fe_skill_info','extra_passive_skill_id2','add_extra_passive_skill_id'];
    const candidateCounts = Object.fromEntries(candidates.map(key => [key,0]));
    // Only count shapes of possible fields; never transfer candidate values.
    const extraCandidates=['elgif','extra_skill_id','extra_passive_skill_id','extra_skill','elgif_id'];
    const detailCounts=Object.fromEntries(extraCandidates.map(key=>[key,0]));
    Object.assign(detailCounts,{sp_object:0,sp_options_array:0,sp_skill_objects:0,sp_skill_scalar_ids:0});
    // Profile-wide DBB arrays remain count-only. Keep explicit per-copy facts separate.
    const dbbCounts = {unit_unlocked:0, unit_partner:0, profile_info:0,
      profile_levels:0, profile_master:0, profile_recipes:0};
    for (const [key, aliases] of Object.entries({profile_info:['dbb_info','sxorQ3Mb'],
      profile_levels:['dbb_level_info','tR4katob'],profile_master:['dbb_mst','fTV3A0By'],
      profile_recipes:['dbb_bond_recipe_mst','keTrog0p']})) {
      if (aliases.some(k => own(profile,k) && Array.isArray(profile[k]) && profile[k].length <= 10000)) dbbCounts[key]=1;
    }
    for (const row of profile.units) {
      if (!obj(row)) return {code:'COPY_SHAPE'};
      const copy = id(row.user_unit_id), species = id(row.unit_id);
      if (!copy || !species || unique.has(copy)) return {code:'COPY_ID'};
      unique.add(copy);
      if (own(row,'dbb_unlocked') && row.dbb_unlocked !== null) dbbCounts.unit_unlocked++;
      if (own(row,'bonded_user_unit_id') && row.bonded_user_unit_id !== null) dbbCounts.unit_partner++;
      for(const key of extraCandidates)if(own(row,key)&&row[key]!==null&&row[key]!==undefined)detailCounts[key]++;
      if(obj(row.sp)){
        detailCounts.sp_object++;
        if(Array.isArray(row.sp.options)){
          detailCounts.sp_options_array++;
          const options=row.sp.options;
          if(options.length<=32&&options.every(o=>obj(o)&&Array.isArray(o.skills))){
            const skills=options.flatMap(o=>o.skills);
            if(skills.length&&skills.length<=128&&skills.every(obj))detailCounts.sp_skill_objects++;
            if(skills.length&&skills.length<=128&&skills.every(v=>id(v)!==null))detailCounts.sp_skill_scalar_ids++;
          }
        }
      }
      for (const key of candidates) if (own(row,key) && row[key] !== null && row[key] !== undefined) candidateCounts[key]++;
      const out = fields(row,['level','max_level','rarity','cost','bb_level','sbb_level','exp','sphere_slots'],
        ['name','type','element'],['locked','maxed','dual_bb']);
      const unlocked=agreed([[row,'dbb_unlocked'],[row.dbb,'unlocked']],v=>typeof v==='boolean'?String(v):null);
      if(unlocked!==null) out.dbb_unlocked=unlocked;
      // Accept only integer numbers or exact canonical decimal strings.
      // A conflicting or malformed present alias leaves the field unknown.
      const boost = value => (typeof value === 'number' && Number.isInteger(value) && value >= 0 && value <= 3) ||
        (typeof value === 'string' && /^[0-3]$/.test(value)) ? String(value) : null;
      const hasLevel = own(row,'omni_level'), hasAlias = own(row,'omni_boost');
      const level = boost(row.omni_level), alias = boost(row.omni_boost);
      if (hasLevel && hasAlias) {
        if (level !== null && level === alias) out.omni_boost = level;
      } else if (hasLevel && level !== null) out.omni_boost = level;
      else if (hasAlias && alias !== null) out.omni_boost = alias;
      // Generic extra skills can be innate. Only accept a named Elgif identity.
      const aliases=[];
      if(own(row,'equipped_elgif_id'))aliases.push(id(row.equipped_elgif_id));
      if (own(row,'elgif_id')) aliases.push(id(row.elgif_id));
      for(const item of [row.elgif,row.equipped_elgif])if(obj(item))for(const k of ['elgif_id','id']) {
        if (own(item,k)) aliases.push(id(item[k]));
      }
      if (aliases[0] && aliases.every(x=>x===aliases[0])) out.elgif_id=aliases[0];
      if (id(row.evolution_id)) out.evolution_id = id(row.evolution_id);
      out.unit_id = species;
      nested(out,'imp',row.imps,['hp','atk','def','rec']);
      for(const key of ['spent','available','max']){
        const v=agreed([[row.sp,key],[row,'sp_'+key]],x=>whole(x)?String(x):null);
        if(v!==null)out['sp_'+key]=v;
      }
      if (obj(row.sp) && Array.isArray(row.sp.options) && row.sp.options.length <= 32 &&
          row.sp.options.every(option => obj(option) && Array.isArray(option.skills))) {
        const rawSkills = row.sp.options.flatMap(option => option.skills);
        const skills = rawSkills.filter(v=>!obj(v)||v.selected!==false);
        if (rawSkills.length<=128 && skills.every(v=>obj(v)?(!own(v,'selected')||v.selected===true):id(v)!==null))
          out.sp_selected_count = String(skills.length);
        const selected = skills.length<=128 && ids(skills.map(v=>{
          if (!obj(v)) return v;
          if (!own(v,'skill_id') || (own(v,'selected') && v.selected!==true)) return null;
          if (own(v,'id') && id(v.id)!==id(v.skill_id)) return null;
          return v.skill_id;
        }),128,false);
        if (selected && own(out,"sp_selected_count")) out.sp_skill_ids = selected;
      }
      const directSources=[[row.sp,'selected_skill_ids'],[row,'selected_sp_skill_ids']];
      if(directSources.some(([o,k])=>obj(o)&&own(o,k))){
        const direct=agreed(directSources,v=>ids(v,128,false));
        const count=direct?String(direct.split(',').length):'0';
        const options=obj(row.sp)&&own(row.sp,'options');
        if(direct===null || (options&&(count!==out.sp_selected_count||direct!==(out.sp_skill_ids||'')))){
          delete out.sp_skill_ids;
          delete out.sp_selected_count;
        }else{
          out.sp_selected_count=count;
          if(direct)out.sp_skill_ids=direct;
        }
      }
      for (const key of ['sphere_by_slot','spheres']) {
        if (!own(row,key)) continue;
        const values = ids(row[key],8,key === 'sphere_by_slot');
        if (values !== null && values.length) out[key] = values;
      }
      if ('imp_hp' in out || 'sp_spent' in out || 'sphere_by_slot' in out) detailed++;
      units.push({id:copy, fields:out});
    }

    // A bond references another owned copy, never a species or arbitrary profile value.
    for (let i=0;i<units.length;i++) {
      const row=profile.units[i];
      const partner=agreed([[row,'bonded_user_unit_id'],[row.dbb,'bonded_user_unit_id'],[row.dbb,'partner_user_unit_id']],id);
      if (partner && partner!==units[i].id && unique.has(partner) && units[i].fields.dbb_unlocked==='true')
        units[i].fields.dbb_partner_copy_id=partner;
    }

    if (Array.isArray(profile.items) && profile.items.length <= 2500) {
      const itemIds = new Set();
      for (const row of profile.items) {
        if (!obj(row)) continue;
        const item = id(row.item_id);
        const out = fields(row,['owned','stock','worn','type','rarity'],['name','sphere_type']);
        if (!item || itemIds.has(item)) { items.length = 0; break; }
        itemIds.add(item);
        if ('owned' in out || 'stock' in out || 'worn' in out) items.push({id:item,fields:out});
      }
    }
    if (Array.isArray(profile.squads) && profile.squads.length <= 100) {
      const squadIds = new Set();
      for (const row of profile.squads) {
        if (!obj(row) || !whole(row.deck_type) || !whole(row.number)) continue;
        const squad = row.deck_type + '-' + row.number;
        if (squadIds.has(squad)) { squads.length = 0; break; }
        squadIds.add(squad);
        const out = fields(row,['deck_type','number','cost','cap'],['label','kind']);
        if (Array.isArray(row.slots) && row.slots.length <= 10) {
          for (let i = 0; i < row.slots.length; i++) {
            const slot = row.slots[i], copy = obj(slot) ? id(slot.user_unit_id) : null;
            if (!copy || !unique.has(copy)) continue;
            out['slot_' + (i+1) + '_copy_id'] = copy;
            if (typeof slot.leader === 'boolean') out['slot_' + (i+1) + '_leader'] = String(slot.leader);
          }
        }
        squads.push({id:squad, fields:out});
      }
    }
    const account = fields(player,['level','raid_rank','raid_class','exp','exp_to_next','deck_cost_cap','active_squad','hunter_rank']);
    for(const key of ['rank','class']){
      const field='raid_'+key;
      const value=agreed([[player,field],[player.raid,key],[profile.raid,field]],v=>whole(v)?String(v):null);
      if(value===null)delete account[field];else account[field]=value;
    }
    for (const key of ['unit_box','item_box']) nested(account,key,player[key],['used','capacity']);
    for (const key of ['energy','arena_orbs']) nested(account,key,player[key],['now','max']);
    Object.assign(account,fields(profile.currencies,['gems','zel','karma','merit_points','merit_points_lifetime',
      'friend_points','hunter_orbs','guild_tokens','brave_medals','brave_insignia']));
    for(const k of ['gems','zel','karma','merit_points','friend_points']){
      if(!own(player,k))continue;
      const value=agreed([[player,k],[profile.currencies,k]],v=>whole(v)?String(v):null);
      if(value!==null)account[k]=value;
      else delete account[k];
    }
    if (obj(profile.currencies)) {
      nested(account,'brave_points',profile.currencies.brave_points,['available','total']);
      for (const key of ['vortex_keys','event_tokens','summon_tickets','selector_tickets']) {
        const rows = profile.currencies[key];
        if (!Array.isArray(rows) || rows.length > 64) continue;
        const counts = new Map();
        for (const row of rows) {
          const kind = obj(row) ? id(row.id) : null;
          if (!kind || !whole(row.count) || counts.has(kind)) { counts.clear(); break; }
          counts.set(kind,row.count);
        }
        if (counts.size) account[key] = Array.from(counts).sort(([a],[b]) => a.localeCompare(b))
          .map(([key,count]) => key + ':' + count).join(',');
      }
    }
    // Only evaluate assigned Omni copies. Zero SP and explicit empty slots are evidence.
    const byCopy = new Map(units.map(u => [u.id,u.fields]));
    let reviewEmptyBuild = false;
    const incompleteSquad = squads.some(s => Object.keys(s.fields).some(k => {
      if (!/^slot_\d+_copy_id$/.test(k)) return false;
      const u = byCopy.get(s.fields[k]);
      if (!u || (u.rarity !== '8' && u.level !== '150')) return false;
      // Joppe can lack SP metadata. Keep all raw fields and equipment checks.
      const checkSP = u.unit_id !== '990006';
      if (checkSP && u.level === '150' && u.sp_spent === '0' && /^empty(,empty)*$/.test(u.sphere_by_slot))
        reviewEmptyBuild = true;
      return (checkSP && (!own(u,'sp_spent') || (+u.sp_spent > 0 && !u.sp_skill_ids))) ||
        !u.sphere_by_slot || (own(u,'sphere_slots') && u.sphere_by_slot.split(',').length !== +u.sphere_slots);
    }));
    return {code:'READY', incompleteSquad, reviewEmptyBuild, expected, detailed, units, items, squads, account, candidateCounts, detailCounts, dbbCounts};
  }

  async function accountScope(body) {
    const friendId = id(body?.data?.player?.friend_id);
    if (!friendId || !/^[0-9a-f]{64}$/.test(installationKey) || !root.crypto?.subtle) return 'UNVERIFIED';
    try {
      const input = new TextEncoder().encode('bf-revived-sync-account-v1:' + installationKey + ':' + friendId);
      const digest = await root.crypto.subtle.digest('SHA-256',input);
      return 'bulk-' + Array.from(new Uint8Array(digest), byte => byte.toString(16).padStart(2,'0')).join('');
    } catch (_) {
      return 'UNVERIFIED';
    }
  }

  let result = null, active = true;
  function restore() {
    active = false;
    if (proto.json === wrapped) proto.json = original;
  }
  function wrapped(...args) {
    const response = this, promise = original.apply(response,args);
    if (!active) return promise;
    try {
      const url = new URL(response.url);
      if (url.origin !== origin || url.username || url.password ||
          !url.pathname.startsWith('/companion/api/') || response.redirected) return promise;
      if ([401,403,429].includes(response.status)) {
        result = {code:'HTTP_' + response.status};
        if (response.status === 429) result.retryAfter = response.headers.get('Retry-After');
        restore();
      } else if (response.status === 200 && url.pathname === '/companion/api/profile' && !url.search && !url.hash) {
        promise.then(async body => {
          if (!active) return;
          try {
            const next = project(body);
            if (next.code === 'READY') next.scope = await accountScope(body);
            if (active) result = next;
          } catch (_) { if (active) result = {code:'PROFILE_SHAPE'}; }
        }, () => { if (active) result = {code:'PROFILE_SHAPE'}; });
      }
    } catch (_) { /* Leave the site's response unchanged. */ }
    return promise;
  }

  root.__bfBulkCapture = Object.freeze({
    take() {
      if (!result) return null;
      if (result.code === 'READY') {
        const title = root.document.getElementById('bfc-pane-title');
        if (!title || title.textContent.trim() !== 'Items' ||
            !root.document.querySelector('.bfc-items, #bfc-items-panel')) return null;
      }
      const value = result;
      this.stop();
      return value;
    },
    stop() { restore(); result = null; delete root.__bfBulkCapture; }
  });
  proto.json = wrapped;
})(window,"__BF_INSTALL_KEY__");
