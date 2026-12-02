import sys
from pathlib import Path
sys.path.insert(0,str(Path('scripts').resolve()))
import managed_views as v
meta={'sheets':[{'properties':{'title':v.SOURCE,'sheetId':2007}},{'properties':{'title':'Manual notes','sheetId':1}}]}
b=v.generate(meta,v.HEADER)['requests']; ids={x[0] for x in v.VIEWS}
assert len([x for x in b if 'addSheet' in x])==4
assert all(len(x)==1 for x in b)
for x in b:
 k,d=next(iter(x.items())); target=d['properties']['sheetId'] if k=='addSheet' else d.get('start',d.get('range'))['sheetId'];assert target in ids
for s in v.VIEWS:
 for p in ({'sheetId':s[0],'title':'Collision'},{'sheetId':999,'title':s[1]}):
  try:v.generate({'sheets':meta['sheets']+[{'properties':p}]},v.HEADER);raise AssertionError('overwrite accepted')
  except ValueError:pass
for m,h in [(meta,['bad']),({'sheets':[]},v.HEADER)]:
 try:v.generate(m,h);raise AssertionError('invalid source accepted')
 except ValueError:pass
assert 'SORTN' in v.roster and 'dom-copy-' in v.roster and 'UNVERIFIED' in v.roster
assert 'REVIEW TIED LABELS' in v.conflicts and 'COUNTIFS' in v.conflicts
assert 'detail_copy_id' in v.details and '"|"' in v.details and 'PROVISIONAL_FIELD' in v.details
assert 'equipped_sphere_names' in v.equipment and 'detail_copy_id' in v.equipment
assert 'SQUADS' in v.squads and 'UNVERIFIED' in v.squads
s=Path('app/src/main/java/com/hmoobgod/bfrevivedsync/MainActivity.java').read_text();section=s[s.index('private void openManagedRoster()'):s.index('private void resumeCategories(boolean captureAfter)')]
assert 'approved_tracker' in section and 'managedRosterUrl' in section and 'Intent.ACTION_VIEW' in section
assert 'openExternal(' not in section and 'web.loadUrl' not in section and 'startSheetsAuth' not in section
assert 'else if(i==9){openManagedRoster();}' in s
print('R55 managed view generation, conflict guards and native wiring PASS')
