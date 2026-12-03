from pathlib import Path
s=Path('app/src/main/java/com/hmoobgod/bfrevivedsync/MainActivity.java').read_text()
j=Path('app/src/main/assets/category_window_signal.js').read_text()
p=s[s.index('private boolean passiveSphereCurrent'):s.index('private void deleteCategoryDrafts')]
assert 'passive==passiveCategoryTicket' in p and 'epoch==categoryEpoch' in p and 'validCategoryView(ticket,gen,url)' in p
assert 'categoryBrowseScanEnabled' in p and 'R52ItemHost.allowedUrl(url)' in p
assert p.count('web.evaluateJavascript(js,')==2 and '!first.equals(second)' in p
assert 'R58SphereEvidence.create' in p and 'keepCategory(snapshot,ticket,gen,url,CaptureMode.PASSIVE)' in p
assert 'if("NO_DIALOG".equals(initial.optString("code")))continuePassiveCategory' in p
assert all(x not in p for x in ('loadUrl(', 'startSheetsAuth(', '.click(', 'fetch('))
assert 'if(R52ItemHost.allowedUrl(web.getUrl()))passiveCategoryTicket++;' in s
assert 'dialog[open]' in j and 'itemDialog' in j
assert 'readOpenedEvidence(attempt+1)' in s and 'R66ReadRetry.allowed(attempt,code)' in s
assert 'openedEvidenceCurrent()&&run==domGeneration' in s and '},8000)' in s
print('10/10 R66 static wiring checks PASS (not runtime)')
