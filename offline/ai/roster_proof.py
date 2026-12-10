"""Limited literal roster/metadata proof, not full bundle or game freshness.
No network client, account writes or inferred bond state. Caller must collect
literal cells with stable pointer/metadata and verify physical grid identity.
"""
import json
import re
from reader import _unique
from staged import NAMES, require, Refused, encode, digest, hash_ok, string_ok
from dbb import CATALOG, validate_catalog
from dbb_bulk import merged_catalog

HEADER = ['copy_id','unit_id','name','rarity','element','level','type','omni_boost','membership','manifest_at']
ID = re.compile('[1-9][0-9]{0,31}')


def literal_page(response, workbook, sheet_id, title, height, width, first, count):
    """Normalize one bounded Sheets CellData response, never formatted values."""
    require(type(first) is int and type(count) is int and first>=0 and 0<count<=500 and first+count<=height and 0<width<=128,'page bounds')
    require(response.get('spreadsheetId')==workbook,'workbook identity')
    sheets=response.get('sheets',[])
    require(len(sheets)==1,'sheet count')
    sheet=sheets[0]; p=sheet.get('properties',{}); gp=p.get('gridProperties',{})
    require(p.get('sheetId')==sheet_id and p.get('title')==title and gp.get('rowCount')==height and gp.get('columnCount')==width,'grid identity or shape')
    blocks=sheet.get('data',[]); require(len(blocks)==1,'grid block count')
    block=blocks[0]; require(block.get('startRow',0)==first and block.get('startColumn',0)==0,'grid origin')
    data=block.get('rowData',[]); require(len(data)<=count,'row overflow')
    rows=[]
    for i in range(count):
        cells=data[i].get('values',[]) if i<len(data) else []
        require(len(cells)<=width,'cell overflow')
        row=[]
        for cell in cells:
            require('note' not in cell and 'dataValidation' not in cell,'annotation')
            v=cell.get('userEnteredValue',{})
            require(isinstance(v,dict) and (not v or set(v)=={'stringValue'} and string_ok(v['stringValue'])),'nonliteral cell')
            row.append(v.get('stringValue',''))
        rows.append(row+['']*(width-len(row)))
    return rows


def report_roster(before, after, roster, metadata, *, synthetic=False, catalog=None):
    """Check two manifest table hashes; no ownership/other six/ledger proof."""
    require(string_ok(before) and before==after,'pointer changed')
    try: p=json.loads(before,object_pairs_hook=_unique)
    except (ValueError,TypeError,RecursionError) as e: raise Refused('malformed pointer') from e
    require(isinstance(p,dict) and p.get('schema')=='bf-ai-stage-v2','pointer schema')
    require(p.get('proof_scope')==('OFFLINE_SYNTHETIC_ONLY' if synthetic else 'FOREGROUND_CONFIRMED_LEDGER'),'pointer scope')
    require(isinstance(p.get('generation'),str) and re.fullmatch('[A-Za-z0-9_-]{1,64}',p['generation']),'generation')
    require(type(p.get('source_revision')) is int and p['source_revision']>0 and all(hash_ok(p.get(k)) for k in ('source_sha256','membership_sha256','roster_sha256')),'source proof')
    refs=p.get('tables'); require(isinstance(refs,list) and len(refs)==8 and all(isinstance(r,dict) for r in refs),'manifest')
    require({r.get('name') for r in refs}==NAMES and all(type(r.get('sheetId')) is int and r['sheetId']>=0 for r in refs) and len({r['sheetId'] for r in refs})==8,'manifest identity')
    by_name={r['name']:r for r in refs}
    for name,rows,width in [('Current roster',roster,10),('Metadata',metadata,2)]:
        t=by_name[name]
        require(type(t.get('rows')) is int and 1<=t['rows']<=5001 and t.get('cols')==width and isinstance(rows,list) and len(rows)==t['rows'],'table bounds')
        require(all(isinstance(row,list) and len(row)==width and all(string_ok(v) for v in row) for row in rows),'literal table shape')
        require(hash_ok(t.get('sha256')) and digest(encode(rows))==t['sha256'],'table digest')
    require(roster[0]==HEADER and metadata[0]==['key','value'] and len({r[0] for r in metadata[1:]})==len(metadata)-1,'header')
    m=dict(metadata[1:]); rev=str(p['source_revision'])
    require(m.get('comparison_status')=='OFFLINE_FINAL_COMPARISON_MATCH' and m.get('ledger_revision')==m.get('final_revision')==rev and all(m.get(k)==p[k] for k in ('membership_sha256','roster_sha256')),'metadata proof')
    require(m.get('membership_count')==str(len(roster)-1) and 0<len(roster)-1<=5000 and len({r[0] for r in roster[1:]})==len(roster)-1,'membership count')
    require(isinstance(m.get('membership_at'),str) and ID.fullmatch(m['membership_at']),'membership timestamp')
    owned={}
    for r in roster[1:]:
        require(ID.fullmatch(r[0]) and (not r[1] or ID.fullmatch(r[1])) and r[8]=='Current at complete capture' and r[9]==m['membership_at'],'roster identity')
        owned.setdefault(r[1],[]).append(r[0])
    pairs=[]
    for a,b,name,tier,urls in validate_catalog(merged_catalog(CATALOG) if catalog is None else catalog):
        x,y=sorted(owned.get(a,[])),sorted(owned.get(b,[]))
        pairs.append(dict(unit_ids=[a,b],copy_ids=[x,y],dbb=name,source_tier=tier,sources=list(urls),ownership='BOTH_OWNED' if x and y else 'ONE_OWNED' if x or y else 'NEITHER_OWNED',candidate_combinations=len(x)*len(y),unlock='UNKNOWN',bond_level=None,golem_requirements='UNKNOWN'))
    return dict(proof='SYNTHETIC_ROSTER_ONLY' if synthetic else 'POINTER_LITERAL_ROSTER_METADATA_ONLY',generation=p['generation'],membership_at=m['membership_at'],current_copies=len(roster)-1,roster_table_sha256=by_name['Current roster']['sha256'],metadata_table_sha256=by_name['Metadata']['sha256'],grid_ownership_verified=False,full_bundle_verified=False,game_freshness_verified=False,pairs=pairs)
