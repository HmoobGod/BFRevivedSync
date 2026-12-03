#!/usr/bin/env python3
"""Add a read-only historical sphere-dialog view to the existing managed equipment tab."""
import json
import sys

SOURCE = 'BF Sync Observations v1'
TARGET = 'BF Sync Equipment v1'
HEADER = 'snapshot_id account_scope category snapshot_at coverage record_id last_seen_at field value field_observed_at source status'.split()
OLD = ['Unit copy ID','Snapshot ID','Record ID','Equipped sphere names (observed)','Observed at (UTC epoch ms)','Evidence status']
NOTE = 'Sphere dialog history — explicit observations only. Blank copy ID means sphere-level evidence, not an empty slot; absent links are not removals.'
HEADERS = ['Wearer copy ID','Sphere name','Field','Observed value','Observed at (UTC epoch ms)','Snapshot ID','Record ID','Evidence status']
WIDTHS = [125,230,175,180,170,290,125,180]

def formula():
    a,b,c,d,e,f,g,h,i,j,k,l = (f"'{SOURCE}'!{col}2:{col}" for col in 'ABCDEFGHIJKL')
    scope = f'{b}="UNVERIFIED",{c}="SPHERES",{e}="PROVISIONAL_PARTIAL",{k}="MY_SUMMONER_RENDERED_PROVISIONAL",REGEXMATCH({a},"^provisional-[0-9a-f]{{64}}$"),{j}={d},REGEXMATCH(TO_TEXT({j}),"^[0-9]{{1,19}}$")'
    tabs = f'FILTER({{{a},{i},{j}}},{scope},{f}="",{h}="rendered_tab_label",{l}="PROVISIONAL_TAB_LABEL",REGEXMATCH({i},"^Sphere wearers: .{{1,63}}$"))'
    # The native R58 validator puts sphere-level fields in observation-1 and wearer IDs in observation-2..65.
    header = f'({f}="observation-1")*REGEXMATCH({h}&"|"&{i},"^(sphere_evidence\\|(explicit_no_wear|rendered_wearer_links)|sphere_(held|worn|free)_count\\|[0-9]{{1,12}})$")'
    wearer = f'REGEXMATCH({f},"^observation-([2-9]|[1-5][0-9]|6[0-5])$")*({h}="wearer_copy_id")*REGEXMATCH(TO_TEXT({i}),"^[0-9]{{1,32}}$")'
    obs = f'FILTER({{{a},{f},{h},{i},{j},{l}}},{scope},{l}="PROVISIONAL_FIELD",{g}={d},({header}+{wearer})>0)'
    # Join only to a single exact snapshot/time tab label. Duplicate headers are ambiguous, even when identical.
    labels = 'MAP(CHOOSECOLS(entries,1),CHOOSECOLS(entries,5),LAMBDA(sid,stamp,IFNA(LET(matches,FILTER(CHOOSECOLS(tabs,2),CHOOSECOLS(tabs,1)=sid,CHOOSECOLS(tabs,3)=stamp),IF(ROWS(matches)=1,REGEXEXTRACT(INDEX(matches,1,1),"^Sphere wearers: (.{1,63})$"),"")),"")))'
    return '=IFNA(LET(tabs,'+tabs+',entries,'+obs+',labels,'+labels+',kinds,CHOOSECOLS(entries,3),vals,CHOOSECOLS(entries,4),FILTER(HSTACK(ARRAYFORMULA(IF(kinds="wearer_copy_id",vals,"")),labels,kinds,vals,CHOOSECOLS(entries,5,1,2,6)),labels<>"")),"")'


def section():
    """Requests for new columns only; caller must first reserve columns J:Q."""
    sid=2058
    def write(row,col,values):
        return {'updateCells':{'start':{'sheetId':sid,'rowIndex':row,'columnIndex':col},'rows':[{'values':[{'userEnteredValue':v} for v in values]}],'fields':'userEnteredValue'}}
    result=[write(0,9,[{'stringValue':NOTE}]),write(1,9,[{'stringValue':v} for v in HEADERS]),write(2,9,[{'formulaValue':formula()}])]
    result.append({'repeatCell':{'range':{'sheetId':sid,'startRowIndex':1,'endRowIndex':2,'startColumnIndex':9,'endColumnIndex':17},'cell':{'userEnteredFormat':{'backgroundColor':{'red':.89,'green':.91,'blue':.93},'textFormat':{'bold':True},'wrapStrategy':'WRAP'}},'fields':'userEnteredFormat'}})
    for col,width in enumerate(WIDTHS,9):
        result.append({'updateDimensionProperties':{'range':{'sheetId':sid,'dimension':'COLUMNS','startIndex':col,'endIndex':col+1},'properties':{'pixelSize':width},'fields':'pixelSize'}})
    return result


def migrate(meta, header, existing_header):
    """Existing tracker only: refuse schema drift or a prior/partial migration."""
    if header!=HEADER or existing_header!=OLD: raise ValueError('Unexpected header')
    props=[s['properties'] for s in meta['sheets']]
    source=[p for p in props if p['title']==SOURCE and p['sheetId']==2007]
    target=[p for p in props if p['title']==TARGET and p['sheetId']==2058]
    if len(source)!=1 or len(target)!=1: raise ValueError('Managed tabs not matched')
    if source[0]['gridProperties']['columnCount']!=12 or target[0]['gridProperties']['columnCount']!=8 or target[0]['gridProperties']['rowCount']<3: raise ValueError('Unexpected managed grid; do not overwrite')
    return {'requests':[{'appendDimension':{'sheetId':2058,'dimension':'COLUMNS','length':9}}]+section()}

if __name__=='__main__':
    if len(sys.argv)!=4: sys.exit('Usage: r61_equipment_view.py fresh-metadata.json observation-header.json equipment-header.json')
    with open(sys.argv[1]) as m,open(sys.argv[2]) as h,open(sys.argv[3]) as e: print(json.dumps(migrate(json.load(m),json.load(h),json.load(e)),indent=2,ensure_ascii=False))
