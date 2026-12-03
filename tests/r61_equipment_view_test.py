import copy
import sys
from pathlib import Path
sys.path.insert(0,str(Path('scripts').resolve()))
import r61_equipment_view as v
import managed_views as base

meta={'sheets':[{'properties':{'title':v.SOURCE,'sheetId':2007,'gridProperties':{'columnCount':12}}},{'properties':{'title':v.TARGET,'sheetId':2058,'gridProperties':{'columnCount':8,'rowCount':20000}}},{'properties':{'title':'Manual notes','sheetId':1}}]}
r=v.migrate(meta,v.HEADER,v.OLD)['requests']
assert r[0]=={'appendDimension':{'sheetId':2058,'dimension':'COLUMNS','length':9}}
assert len(r)==13
for req in r[1:]:
    kind,data=next(iter(req.items()))
    where=data.get('start',data.get('range'))
    assert where['sheetId']==2058
    assert where.get('columnIndex',where.get('startColumnIndex',where.get('startIndex')))>=9
    assert where.get('endColumnIndex',where.get('endIndex',17))<=17
for which,key,value in [(0,'sheetId',77),(0,'title','wrong'),(1,'sheetId',77),(1,'title','wrong')]:
    m=copy.deepcopy(meta);m['sheets'][which]['properties'][key]=value
    try:v.migrate(m,v.HEADER,v.OLD);raise AssertionError('wrong sheet accepted')
    except ValueError:pass
for which,width in [(0,11),(1,17),(1,9),(1,7)]:
    m=copy.deepcopy(meta);m['sheets'][which]['properties']['gridProperties']['columnCount']=width
    try:v.migrate(m,v.HEADER,v.OLD);raise AssertionError('wrong grid accepted')
    except ValueError:pass
for h,e in [(['bad'],v.OLD),(v.HEADER,['bad'])]:
    try:v.migrate(meta,h,e);raise AssertionError('wrong header accepted')
    except ValueError:pass
f=v.formula()
for token in ('"UNVERIFIED"','"SPHERES"','"PROVISIONAL_PARTIAL"','"MY_SUMMONER_RENDERED_PROVISIONAL"','"PROVISIONAL_TAB_LABEL"','"PROVISIONAL_FIELD"','Sphere wearers:','ROWS(matches)=1','CHOOSECOLS(tabs,1)=sid','CHOOSECOLS(tabs,3)=stamp','observation-1','wearer_copy_id','explicit_no_wear','sphere_(held|worn|free)_count','IF(kinds="wearer_copy_id",vals,"")'):
    assert token in f,token
assert 'IFERROR' not in f and 'SUM(' not in f and 'SORTN' not in f
assert r[3]['updateCells']['rows'][0]['values'][0]['userEnteredValue']['formulaValue']==f
fresh=base.generate({'sheets':[meta['sheets'][0]]},v.HEADER)['requests']
assert next(x['addSheet']['properties']['gridProperties']['columnCount'] for x in fresh if x.get('addSheet',{}).get('properties',{}).get('sheetId')==2058)==17
assert fresh[-12:]==v.section()
s=Path('app/src/main/java/com/hmoobgod/bfrevivedsync/MainActivity.java').read_text();start=s.index('private void openManagedEquipment()');end=s.index('private void resumeCategories',start);section=s[start:end]
assert 'approved_tracker' in section and 'managedEquipmentUrl' in section and 'Intent.ACTION_VIEW' in section
assert 'web.loadUrl' not in section and 'startSheetsAuth' not in section and 'else if(i==11){openManagedEquipment();}' in s
assert '"/edit#gid=2058"' in Path('app/src/main/java/com/hmoobgod/bfrevivedsync/TrackerTarget.java').read_text()
print('R61 additive equipment projection guards, formula scope, fresh setup and app wiring PASS')
