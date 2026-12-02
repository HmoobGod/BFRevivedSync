from pathlib import Path
s=Path('app/src/main/java/com/hmoobgod/bfrevivedsync/MainActivity.java').read_text()
p=s[s.index('private void schedulePassiveCategoryCapture()'):s.index('private void deleteCategoryDrafts()')]
assert 'openedVisit.observe(current,navigation,categoryEpoch)' in p
assert 'categoryBrowseScanEnabled' in p and 'automaticCategories' in p and 'validCategoryView(ticket,gen,current)' in p
assert 'passive!=passiveCategoryTicket' in p and 'epoch!=categoryEpoch' in p and 'openedVisit.claim(current,ticket,epoch)' in p
assert 'collection.needs(path)' in p
q=s[s.index('private void beginPassiveOpenedEvidence'):s.index('private void beginOpenedEvidence')]
assert 'domPassiveOpened=true' in q and 'readOpenedEvidence()' in q and 'domGeneration=++collectionGeneration' in q
assert all(x not in q+p for x in ['loadUrl(', 'startSheetsAuth(', 'setDomScanLayout(true)', 'new AlertDialog'])
assert 'if(passive){categorySignalSuspended=false;keepCategory(snapshot,navigation,collectionGeneration,url,CaptureMode.PASSIVE);}' in s
assert 'domPassiveOpened=false;domReviewAfter=false;domFlow=false;' in s
assert 'if(R54OpenedEvidence.allowed(web.getUrl()))passiveCategoryTicket++;' in s
assert 'onPause(){cancelDomFlow();batchCaptureConfirmed=false;' in s and 'categoryBrowseScanEnabled=false' in s
print('R57 10 passive visit wiring checks PASS')
