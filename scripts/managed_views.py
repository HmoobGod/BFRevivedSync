#!/usr/bin/env python3
"""Generate additive Sheets batchUpdate requests. No authentication or network access.
Run with fresh metadata and source header JSON from the explicitly approved tracker.
Refuse existing view names/IDs; never edit a pre-existing tab.
"""
import json, sys
import r61_equipment_view as wearer_view
SOURCE = 'BF Sync Observations v1'
HEADER = 'snapshot_id account_scope category snapshot_at coverage record_id last_seen_at field value field_observed_at source status'.split()
def c(col): return f"'{SOURCE}'!{col}2:{col}"
a,b,cat,d,e,r,g,h,i,j,k,l = map(c,'ABCDEFGHIJKL')
roster = f'=IFNA(SORTN(SORT(FILTER({{REGEXREPLACE({r},"^dom-copy-",""),{i},{j},{a},{l}}},{b}="UNVERIFIED",{cat}="UNITS",{h}="rendered_entry_label",REGEXMATCH({r},"^dom-copy-[0-9]+$"),{k}="MY_SUMMONER_DOM_COPY_LINK"),3,FALSE),9^9,2,1,TRUE),"")'
regexes = [r'^(.+), (?:Omni|[1-7]★) (?:fire|water|earth|thunder|light|dark), level ',r', (Omni|[1-7]★) (?:fire|water|earth|thunder|light|dark), level ',r', (?:Omni|[1-7]★) (fire|water|earth|thunder|light|dark), level ',r', level (max|[0-9]+)(?:,|$)',r', power ([0-9]+) tier ',r' tier ([A-Z])(?:,|$)']
parsed = [f'=ARRAYFORMULA(IF(B3:B="","",IFNA(REGEXEXTRACT(B3:B,"{p}"), "")))' for p in regexes]
conflicts = f'=ARRAYFORMULA(IF(A3:A="","",IF(COUNTIFS({r},"dom-copy-"&A3:A,{j},C3:C,{b},"UNVERIFIED",{cat},"UNITS",{h},"rendered_entry_label",{i},"<>"&B3:B)>0,"REVIEW TIED LABELS","")))'
# Join only within the same immutable snapshot and record. Never infer copy IDs from row position.
def copy_lookup(strict=False):
    extra=f',{b}="UNVERIFIED",{l}="PROVISIONAL_FIELD"' if strict else ''
    return f'ARRAYFORMULA(IFNA(VLOOKUP({a}&"|"&{r},FILTER({{{a}&"|"&{r},{i}}},{cat}="UNIT_DETAILS",{h}="detail_copy_id"{extra}),2,FALSE),""))'
details = f'=IFNA(FILTER({{{copy_lookup(True)},{a},{r},{h},{i},{j},{l}}},{b}="UNVERIFIED",{cat}="UNIT_DETAILS",{l}="PROVISIONAL_FIELD"),"")'
squads = f'=IFNA(FILTER({{{a},{r},{h},{i},{j},{l}}},{b}="UNVERIFIED",{cat}="SQUADS",{h}<>""),"")'
equipment = f'=IFNA(FILTER({{{copy_lookup(True)},{a},{r},{i},{j},{l}}},{b}="UNVERIFIED",{cat}="UNIT_DETAILS",{h}="equipped_sphere_names",{l}="PROVISIONAL_FIELD"),"")'
VIEWS = [
 (2055,'BF Sync Roster v1',10000,'Observed copies only; latest recorded label per copy, provisional account identity. Missing copies are not confirmed removals; equal-time conflicts require raw history review.',
 ['Copy ID','Rendered unit label','Observed at (UTC epoch ms)','Snapshot ID','Evidence status','Name (parsed)','Rarity','Element','Level label','Power','Tier','Detail field rows','Observed at (UTC)','Same-time conflicts'],
 [roster,None,None,None,None,*parsed,'=ARRAYFORMULA(IF(A3:A="","",COUNTIF(\'BF Sync Details v1\'!A3:A,A3:A)))','=ARRAYFORMULA(IF(C3:C="","",IFERROR(TEXT(DATE(1970,1,1)+VALUE(C3:C)/86400000,"yyyy-mm-dd hh:mm:ss"),"")))',conflicts],
 [110,420,160,290,185,220,85,95,95,80,80,125,170,180]),
 (2056,'BF Sync Details v1',20000,'Provisional detail history. Blank = unknown; no inferred slots, equipment or SP choices.', ['Copy ID','Snapshot ID','Record ID','Field','Observed value','Observed at (UTC epoch ms)','Evidence status'],[details],[110,290,120,160,260,170,180]),
 (2057,'BF Sync Squads v1',20000,'Historical rendered formation evidence. Display order is not a server position; missing members are unknown.', ['Snapshot ID','Record ID','Field','Observed value','Observed at (UTC epoch ms)','Evidence status'],[squads],[290,120,160,350,170,180]),
 (2058,'BF Sync Equipment v1',20000,'Only explicit rendered equipment fields; unknown is not an empty slot. Historical evidence, not current assignment.', ['Unit copy ID','Snapshot ID','Record ID','Equipped sphere names (observed)','Observed at (UTC epoch ms)','Evidence status'],[equipment],[110,290,120,350,170,180])]
def generate(meta,header):
    if header != HEADER: raise ValueError('Unexpected observation header')
    props=[x['properties'] for x in meta['sheets']]
    if sum(x['title']==SOURCE for x in props)!=1: raise ValueError('Expected one observation tab')
    for sid,title,*_ in VIEWS:
        if any(x['title']==title or x['sheetId']==sid for x in props): raise ValueError('Managed view already exists; do not overwrite')
    result=[]
    for sid,title,n,note,headers,formulas,widths in VIEWS:
        result.append({'addSheet':{'properties':{'sheetId':sid,'title':title,'gridProperties':{'rowCount':n,'columnCount':17 if sid==2058 else max(8,len(headers)),'frozenRowCount':2,'frozenColumnCount':1 if sid==2055 else 0}}}})
    for sid,title,n,note,headers,formulas,widths in VIEWS:
        def write(row,col,val,formula=False):
            return {'updateCells':{'start':{'sheetId':sid,'rowIndex':row,'columnIndex':col},'rows':[{'values':[{'userEnteredValue':{'formulaValue' if formula else 'stringValue':val}}]}],'fields':'userEnteredValue'}}
        result.append(write(0,0,note))
        for col,label in enumerate(headers): result.append(write(1,col,label))
        for col,f in enumerate(formulas):
            if f is not None: result.append(write(2,col,f,True))
        result.append({'repeatCell':{'range':{'sheetId':sid,'startRowIndex':1,'endRowIndex':2,'startColumnIndex':0,'endColumnIndex':len(headers)},'cell':{'userEnteredFormat':{'backgroundColor':{'red':.89,'green':.91,'blue':.93},'textFormat':{'bold':True},'wrapStrategy':'WRAP'}},'fields':'userEnteredFormat'}})
        for col,width in enumerate(widths): result.append({'updateDimensionProperties':{'range':{'sheetId':sid,'dimension':'COLUMNS','startIndex':col,'endIndex':col+1},'properties':{'pixelSize':width},'fields':'pixelSize'}})
    result.extend(wearer_view.section())
    return {'requests':result}
if __name__=='__main__':
    if len(sys.argv)!=3: sys.exit('Usage: managed_views.py fresh-metadata.json observation-header.json')
    with open(sys.argv[1]) as m, open(sys.argv[2]) as h: print(json.dumps(generate(json.load(m),json.load(h)),ensure_ascii=False,indent=2))
