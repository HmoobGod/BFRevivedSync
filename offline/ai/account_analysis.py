"""Private, read-only account brief from two hybrid_audit baselines.
Keep output local. No inventory actions or inference of removals from missing fields.
"""
from collections import Counter, defaultdict
import re

from hybrid_audit import audit
from staged import require
from classified_changes import ACCOUNT_NUM


def difference(before, after, fields):
    return {k:int(after[k])-int(before[k]) for k in sorted(fields)
            if k in before and k in after and before[k]!=after[k]}


def equipment(records):
    counts=Counter()
    wearers=defaultdict(list)
    loadouts={}
    unknown=[]
    for (cat,copy),unit in records.items():
        if cat!='UNITS':
            continue
        raw=unit.get('sphere_by_slot')
        if raw is None:
            loadouts[copy]=None
            continue
        slots=[]
        for slot,sid in enumerate(raw.split(','),1):
            if sid=='empty':
                slots.append(None)
                continue
            key='bulk-'+sid
            sphere=records.get(('SPHERES',key))
            item=records.get(('ITEMS',key)) if not sphere else None
            if not sphere:
                unknown.append(dict(copy=copy,slot=slot,id=key,item_worn=(item or {}).get('worn')))
            slots.append({'id':key,'name':sphere.get('name') if sphere else None,
                          'source':'SPHERES' if sphere else 'ITEMS' if item else 'UNKNOWN'})
            counts[key]+=1
            wearers[key].append((copy,slot))
        loadouts[copy]=slots
    complete=None not in loadouts.values()
    inventory={}
    for (cat,key),item in records.items():
        if cat!='SPHERES':
            continue
        worn=int(item['worn']) if 'worn' in item else None
        owned=int(item['owned']) if 'owned' in item else None
        stock=int(item['stock']) if 'stock' in item else None
        verified=(worn is not None and worn==counts[key] and owned is not None
                  and stock is not None and stock+worn==owned and complete)
        inventory[key]=dict(name=item.get('name'),wearers=wearers[key],
                            observed_stock=stock,unassigned=stock if verified else None)
    return inventory,loadouts,unknown


def brief(previous,current):
    # Revalidate the sheet projection and transition before interpreting any delta.
    audit(previous.capture,previous.rows,previous.latest,previous.history,previous.versions,previous.cells)
    report,_=audit(current.capture,current.rows,current.latest,current.history,
                   current.versions,current.cells,previous)
    old=previous.capture[2]
    data=current.capture[2]
    spheres,loadouts,unknown=equipment(data)
    squads={}
    new_copies=defaultdict(list)
    inventory=[]
    changes={}
    squad_switch=None
    for (category,key),f in sorted(data.items()):
        prior=old.get((category,key))
        if category=='UNITS' and prior is None:
            new_copies[(f['unit_id'],f.get('name'),f.get('type'))].append(key)
        elif category=='ACCOUNT':
            changes=difference(prior or {},f,ACCOUNT_NUM-{'active_squad'})
            if prior and 'active_squad' in prior and prior['active_squad']!=f['active_squad']:
                squad_switch=(prior['active_squad'],f['active_squad'])
        elif category in ('ITEMS','SPHERES') and f!=prior:
            inventory.append(dict(category=category,id=key,name=f.get('name'),
                first_seen=prior is None,delta=difference(prior or {},f,['owned','stock','worn'])))
        elif category=='SQUADS':
            members=[]
            for field,value in f.items():
                m=re.fullmatch(r'slot_([0-9]+)_copy_id',field)
                if not m:
                    continue
                copy='bulk-'+value
                unit=data.get(('UNITS',copy))
                require(unit is not None,'unresolved squad copy')
                members.append(dict(slot=int(m[1]),copy=copy,name=unit.get('name'),
                    leader=f.get('slot_'+m[1]+'_leader'),spheres=loadouts[copy],
                    sp_available=unit.get('sp_available'),level=unit.get('level')))
            squads[key]=dict(kind=f.get('kind'),deck_type=f['deck_type'],number=f['number'],
                             members=sorted(members,key=lambda x:x['slot']))
    return dict(audit=report,squad_switch=squad_switch,account_delta=changes,inventory_changes=inventory,
                newly_observed=[dict(unit_id=k[0],name=k[1],type=k[2],copies=v)
                                for k,v in new_copies.items()],
                squads=squads,spheres=spheres,unresolved_spheres=unknown)
