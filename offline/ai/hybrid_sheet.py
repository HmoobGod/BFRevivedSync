"""Private tracker projection. Caller supplies authorized Sheets v4 and Drive v3
clients with existing drive.file access. No credential handling or scheduler.
No publication until verified latest and history agree. Keep prior JSON for replay.
"""
import hashlib
import json
from capture_reader import _verify_capture, MAX_BYTES
from staged import require

TRACKER = '9d7068040fb0c4b82acf55b29d42d91871157590bbbb62614aa86164e14aac64'
ROOT = '5d90a05d004e7b2a65c966706c14eb13dd08fbeb7d4a6812c702dc60e1dd818b'
HISTORY = '0ec6f33f2389c6cd2d826cd12a6988a926f927267acd3a46892122ee7e48c600'
TITLE, SID = 'BF JSON Summary v1', 260001
HEADER = ['Category','Stable ID','Name or kind','Level','Type','Owned','Stock',
          'Equipped','SP spent','Unit ID','Cost','Squad members','Account totals']
CATS = {'ACCOUNT','UNITS','ITEMS','SPHERES','SQUADS'}


def digest(s):
    return hashlib.sha256(s.encode()).hexdigest()


def row(key, f):
    details = ''
    if key[0]=='UNITS' and (f.get('level')=='150' or f.get('rarity')=='8'):
        build = {k:f[k] for k in 'sphere_by_slot sphere_slots sp_skill_ids sp_selected_count sp_max sp_available omni_boost elgif_id'.split() if k in f}
        if build:
            details=json.dumps(build,sort_keys=True,separators=(',',':'))
    return [*key, f.get('name', f.get('kind','')),
            *(f.get(k,'') for k in ('level','type','owned','stock','worn','sp_spent','unit_id','cost')),
            ', '.join(f[k] for k in sorted(f) if k.endswith('_copy_id')),
            ' | '.join(k+'='+v for k,v in sorted(f.items())) if key[0]=='ACCOUNT' else details]


def projection(capture, keys):
    report, scope, records = capture
    require(set(k[0] for k in records)==CATS and all(records.values()), 'incomplete categories')
    require(len(keys)==len(records) and set(keys)==records.keys(), 'key mismatch')
    return [['Provisional JSON', report['file_sha256'], str(report['observed_at'])],
            HEADER]+[row(k,records[k]) for k in keys]


def plan(previous, current, existing, cells):
    _, scope, records = current
    keys = []
    if previous:
        before, old_scope, old = previous
        require(scope==old_scope, 'different scope')
        require(current[0]['file_sha256']==before['file_sha256'] or
                int(current[0]['observed_at'])>int(before['observed_at']), 'stale capture')
        require(all(k in records and f.keys()<=records[k].keys() for k,f in old.items()),'coverage loss')
        keys = [tuple(r[:2]) for r in existing[2:]]
        require(existing==projection(previous,keys),'tracker drift')
    else:
        require(not existing,'existing data')
    keys += sorted(records.keys()-set(keys))
    target = projection(current,keys)
    width = len(HEADER)
    require(cells+width*(len(target)-len(existing))<=10000000,'grid budget')
    requests = []
    if not previous:
        requests.append(dict(addSheet=dict(properties=dict(sheetId=SID,title=TITLE,
            gridProperties=dict(rowCount=len(target),columnCount=width,frozenRowCount=2)))))
    elif len(target)>len(existing):
        requests.append(dict(appendDimension=dict(sheetId=SID,dimension='ROWS',length=len(target)-len(existing))))
    for i,r in enumerate(target):
        if i<len(existing) and r==existing[i]:
            continue
        if not i or i<=len(existing) and target[i-1]==existing[i-1]:
            rows=[]
            requests.append(dict(updateCells=dict(start=dict(sheetId=SID,rowIndex=i,columnIndex=0),
                rows=rows,fields='userEnteredValue')))
        rows.append(dict(values=[dict(userEnteredValue=dict(stringValue=v)) if v else {} for v in r]))
    require(len(json.dumps(requests).encode())<6000000,'batch budget')
    return requests,target


def read(api, tracker):
    data=api.get(spreadsheetId=tracker,fields='sheets(properties(sheetId,title,gridProperties(rowCount,columnCount)))').execute()
    cells=0
    found=False
    for entry in data['sheets']:
        p=entry['properties']
        g=p['gridProperties']
        cells+=g['rowCount']*g['columnCount']
        if p['title']==TITLE or p['sheetId']==SID:
            require(p['title']==TITLE and p['sheetId']==SID and g['columnCount']==len(HEADER),'tab collision')
            found=True
            count=g['rowCount']
    if not found:
        return [],cells
    grid=api.get(spreadsheetId=tracker,ranges=["'"+TITLE+"'"],
        fields='sheets(data(rowData(values(userEnteredValue,note))))').execute()
    result=[]
    for i,r in enumerate(grid['sheets'][0]['data'][0]['rowData']):
        values=[]
        for cell in r.get('values',[]):
            v=cell.get('userEnteredValue',{})
            require('note' not in cell and set(v)<={'stringValue'},'manual content')
            values.append(v.get('stringValue',''))
        while values and not values[-1]:
            values.pop()
        width=3 if i==0 else len(HEADER)
        require(len(values)<=width,'unexpected content')
        result.append(values+['']*(width-len(values)))
    require(count==len(result),'grid drift')
    return result,cells


def publish(sheets,drive,tracker,latest_id,history_id,previous=None,*,apply=False):
    """previous is (prior JSON bytes, independently recorded SHA256) or None on bootstrap."""
    require(digest(tracker)==TRACKER,'wrong tracker')
    api=sheets.spreadsheets()
    files=drive.files()

    def proof():
        pair=[]
        for fid,pin in [(latest_id,ROOT),(history_id,HISTORY)]:
            m=files.get(fileId=fid,fields='id,name,parents,trashed,shared,ownedByMe,size,sha256Checksum,version').execute()
            require(m['id']==fid and len(m['parents'])==1 and digest(m['parents'][0])==pin
                    and m['ownedByMe'] and not m['shared'] and not m['trashed']
                    and 0<int(m['size'])<=MAX_BYTES,'unsafe source')
            pair.append(m)
        a,b=pair
        require(a['name']=='latest-account.json' and b['name'].startswith('BF-Revived-')
                and b['name'].endswith('-'+a['sha256Checksum'][:12]+'.json')
                and a['sha256Checksum']==b['sha256Checksum'],'unpublished history')
        return pair

    pair=proof()
    raw=files.get_media(fileId=latest_id).execute()
    current=_verify_capture(raw,pair[0]['sha256Checksum'],collect=True)
    old=_verify_capture(*previous,collect=True) if previous is not None else None
    existing,cells=read(api,tracker)
    requests,target=plan(old,current,existing,cells)
    if apply and requests:
        require(read(api,tracker)==(existing,cells) and proof()==pair,'concurrent change')
        api.batchUpdate(spreadsheetId=tracker,body={'requests':requests}).execute()
        require(read(api,tracker)[0]==target and proof()==pair,'readback mismatch')
    return {'rows':len(target),'updated':sum(len(r.get('updateCells',{}).get('rows',[])) for r in requests),
            'applied':bool(apply and requests),'sha256':pair[0]['sha256Checksum']}
