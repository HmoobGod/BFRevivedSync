#!/usr/bin/env python3
"""Private, offline reference join. Inputs: exact owner APK and a captured units CSV.
Output is a separate new JSON artifact. Never modifies owned data or contacts any server.
"""
import argparse
import collections
import csv
import hashlib
import json
from pathlib import Path
import re
import zipfile

APK_SHA = '2d790319c8c165ca5abe183f18cefa7d467787407a272e996e90a47f2e5e9dab'
PINS = {'units': (307330, 'fe8f7e8f049c2c3653e16d82a0fc319f60808b9afa3363dadc17454f41e8af27'),
        'details': (3723076, '6e7484ef8c94070f0fd1c48219cae3e1fff71836ee7e0c3f980b5385fbafa048')}
LABEL = re.compile(r'^(.+), (Omni|[1-7]★) (fire|water|earth|thunder|light|dark), level (?:max|[0-9]+)(?:,.*)?$')

def sha(path):
    h=hashlib.sha256()
    with open(path,'rb') as f:
        for b in iter(lambda:f.read(1024*1024),b''):h.update(b)
    return h.hexdigest()

def load(apk):
    if apk.stat().st_size!=185588014 or sha(apk)!=APK_SHA:raise ValueError('Wrong APK')
    out={}
    with zipfile.ZipFile(apk) as z:
        for key,(size,pin) in PINS.items():
            names=[x for x in z.infolist() if x.filename==f'assets/www/data/{key}.json']
            if len(names)!=1 or names[0].file_size!=size:raise ValueError('Member shape')
            b=z.read(names[0]);
            if hashlib.sha256(b).hexdigest()!=pin:raise ValueError('Member hash')
            out[key]=json.loads(b)
    if len(out['units'])!=3394 or out['units'].keys()!=out['details'].keys():raise ValueError('Catalog IDs')
    return out

def templates(catalog, rows):
    index=collections.defaultdict(list)
    for id,u in catalog['units'].items():index[(u[0].strip(),str(u[1]),u[2].lower())].append(id)
    copies=[];refs={};seen=set();counts=collections.Counter()
    for row in rows:
        copy=row['copyId'];label=row['rawLabel'];m=LABEL.fullmatch(label)
        if not re.fullmatch(r'[0-9]{1,32}',copy) or copy in seen:raise ValueError('Duplicate/invalid copy ID')
        seen.add(copy)
        candidates=index.get((m[1],'8' if m[2]=='Omni' else m[2][0],m[3]),[]) if m else []
        status='UNIQUE_TEMPLATE_CANDIDATE' if len(candidates)==1 else 'AMBIGUOUS_TEMPLATE' if candidates else 'UNMATCHED_TEMPLATE'
        rec={'copy_id':copy,'status':status,'owned_label_observed_at':row.get('observedAt') or None}
        counts[status]+=1
        if len(candidates)==1:
            id=candidates[0];rec['catalog_id']=id
            if id not in refs:
                u=catalog['units'][id];d=catalog['details'][id]
                refs[id]={'name':u[0].strip(),'catalog_rarity':u[1],'element':u[2], 'leader':d['leader'],'extra_skill':d['extra'],'skills':[{k:s[k] for k in ('label','name','desc','bc','hits') if k in s} for s in d['skills']]}
        copies.append(rec)
    return {'scope':'PRIVATE_HISTORICAL_REFERENCE_CANDIDATES_NOT_OWNED_UPGRADES','source':{'name':'BF Companion','version':'5.6.110','apk_sha256':APK_SHA,'details_sha256':PINS['details'][1]},'counts':dict(counts),'copy_candidates':copies,'templates':refs}

def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('apk',type=Path);p.add_argument('units_csv',type=Path);p.add_argument('new_output',type=Path);a=p.parse_args()
    with a.units_csv.open(encoding='utf-8-sig',newline='') as f:out=templates(load(a.apk),csv.DictReader(f))
    out['source']['owned_csv_sha256']=sha(a.units_csv)
    with a.new_output.open('x',encoding='utf-8') as f:json.dump(out,f,ensure_ascii=False,indent=2);f.write('\n')
    print(out['counts'],'distinct templates',len(out['templates']))
if __name__=='__main__':main()
