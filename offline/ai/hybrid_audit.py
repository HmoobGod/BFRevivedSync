"""Read-only verification of the Android summary against published captures.

Use verify_live with existing authorized Sheets/Drive clients and the pinned IDs
from the private project checkpoint. Retain the returned baseline privately.
A readback can prove resulting values and version stability, not HTTP call counts.
"""
from collections import Counter
from dataclasses import dataclass, field

from hybrid_sheet import HEADER, ROOT, HISTORY, TRACKER, digest, projection, plan, read
from capture_reader import _verify_capture, MAX_BYTES
from staged import require, hash_ok


@dataclass(repr=False)
class Baseline:
    capture: tuple = field(repr=False)
    rows: list = field(repr=False)
    latest: str
    history: str
    versions: tuple
    cells: int


def normalize(values):
    """Range connectors can return null for blank cells and omit trailing blanks."""
    require(isinstance(values,list) and 7<=len(values)<=7603,'summary length')
    result=[]
    for i,source in enumerate(values):
        require(isinstance(source,list) and len(source)<=len(HEADER),'summary width')
        require(all(x is None or isinstance(x,str) for x in source),'nonliteral value')
        width=3 if i==0 else len(HEADER)
        row=['' if x is None else x for x in source]
        require(not any(row[width:]),'unexpected data')
        result.append(row[:width]+['']*max(0,width-len(row)))
    return result


HISTORICAL = 'UNITS_HISTORY'
ARCHIVED = {HISTORICAL:'UNITS','ITEMS_HISTORY':'ITEMS'}


def history_target(prior, capture):
    """Readback expectation only. Never grants permission to write or remove."""
    old, scope, before = prior.capture
    report, current_scope, records = capture
    require(scope == current_scope and scope != 'UNVERIFIED', 'different scope')
    require(report['file_sha256']==old['file_sha256'] or
            int(report['observed_at'])>int(old['observed_at']), 'stale capture')
    require(all((k[0] in ARCHIVED.values() if k not in records else fields.keys()<=records[k].keys())
                for k,fields in before.items()), 'coverage loss')
    active=[r for r in prior.rows if r[0] not in ARCHIVED]
    require(active==projection(prior.capture,[tuple(r[:2]) for r in active[2:]]),'baseline drift')
    ordered=projection(capture,sorted(records))
    pending={tuple(r[:2]):r for r in ordered[2:]}
    target=ordered[:2]
    seen=set()
    for row in prior.rows[2:]:
        key=(ARCHIVED.get(row[0],row[0]),row[1])
        require(key not in seen,'duplicate historical key')
        seen.add(key)
        if key in pending:
            target.append(pending.pop(key))
        else:
            require(key[0] in ARCHIVED.values(),'missing protected category')
            target.append([key[0]+"_HISTORY"]+row[1:])
    target.extend(pending.values())
    require(len(target)<=7603,'summary length')
    return target


def audit(capture, values, latest, history, versions, cells, prior=None):
    rows=normalize(values)
    versions=tuple(versions)
    report,_,records=capture
    require(latest and history and latest!=history and len(versions)==3,'source identity')
    active=[r for r in rows if r[0] not in ARCHIVED]
    require(prior is not None or len(active)==len(rows),'history requires prior evidence')
    require(active==projection(capture,[tuple(r[:2]) for r in active[2:]]),'summary mismatch')
    result={'records':len(records),'categories':dict(Counter(k[0] for k in records)),
            'grid_rows':len(rows),'status':'matched'}
    if prior is not None:
        require(prior.latest==latest,'latest replaced')
        if len(active)!=len(rows) or any(r[0] in ARCHIVED for r in prior.rows):
            target=history_target(prior,capture)
            updates=sum(i>=len(prior.rows) or r!=prior.rows[i] for i,r in enumerate(target))
            result['historical_units']=sum(r[0]==HISTORICAL for r in rows)
            result['historical_items']=sum(r[0]=='ITEMS_HISTORY' for r in rows)
        else:
            requests,target=plan(prior.capture,capture,prior.rows,prior.cells)
            updates=sum(len(r.get("updateCells",{}).get("rows",[])) for r in requests)
        require(target==rows,'unexpected order or delta')
        changed=Counter(k[0] for k,v in records.items() if prior.capture[2].get(k)!=v)
        result.update(changed_records=sum(changed.values()),changed_by_category=dict(changed),
                      expected_rows_written=updates)
        if updates:
            require(history!=prior.history and versions[0]!=prior.versions[0]
                    and versions[2]!=prior.versions[2],'missing publication revision')
            result['status']='incremental result matched'
        else:
            require(history==prior.history and versions==prior.versions,'revision drift')
            result['status']='unchanged versions'
    return result,Baseline(capture,rows,latest,history,tuple(versions),cells)


def verify_live(sheets,drive,tracker,latest,history,prior=None):
    """Verify supplied latest and matching archive IDs. No mutation, no credentials saved."""
    require(digest(tracker)==TRACKER,'wrong tracker')
    files=drive.files()
    def meta(fid):
        return files.get(fileId=fid,fields='id,name,parents,trashed,shared,ownedByMe,size,sha256Checksum,version').execute()
    ids=[latest,history,tracker]
    if prior and prior.history!=history:
        ids.append(prior.history)
    before=[meta(fid) for fid in ids]
    for fid,m in zip(ids,before):
        require(m['id']==fid and m['ownedByMe'] is True and m['trashed'] is False and
                m['shared'] is False and m['version'],'private source required')
    for i,m in enumerate(before):
        if i==2:
            continue
        require(len(m['parents'])==1 and digest(m['parents'][0])==(ROOT if i==0 else HISTORY),
                'wrong parent')
        expected=before[0]['sha256Checksum'] if i<2 else prior.capture[0]['file_sha256']
        require(hash_ok(expected) and m['sha256Checksum']==expected and 0<int(m['size'])<=MAX_BYTES,
                'source checksum')
        if i==0:
            require(m['name']=='latest-account.json','wrong latest')
        else:
            require(m['name'].startswith('BF-Revived-') and m['name'].endswith('-'+expected[:12]+'.json'),
                    'wrong archive')
    raw=files.get_media(fileId=latest).execute()
    require(len(raw)==int(before[0]['size'])==int(before[1]['size']),'size mismatch')
    capture=_verify_capture(raw,before[0]['sha256Checksum'],collect=True)
    values,cells=read(sheets.spreadsheets(),tracker)
    require(before==[meta(fid) for fid in ids],'changed during read')
    return audit(capture,values,latest,history,[m['version'] for m in before[:3]],cells,prior)
