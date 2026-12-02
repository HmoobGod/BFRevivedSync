from pathlib import Path
s=Path('app/src/main/java/com/hmoobgod/bfrevivedsync/MainActivity.java').read_text()
assert s.count('boolean review=domReviewAfter;endDomFlow();')==3
assert 'domReviewAfter=false;domFlow=false;' in s
assert 'if(mode==CaptureMode.RENDERED_CATEGORY_UPLOAD&&validCategoryView(ticket,gen,url))reviewSavedOpened' in s
assert 'if(mode==CaptureMode.RENDERED_CATEGORY_UPLOAD){reviewSavedOpened(snapshot,ticket,gen,url);return;}' in s
r=s[s.index('private void reviewSavedOpened'):s.index('private void syncAllCaptured')]
assert 'R56OpenedUpload.select(candidate,categoryDrafts.values())!=saved' in r and 'epoch!=categoryEpoch' in r and 'validCategoryView(ticket,gen,url)' in r
assert 'pendingProvisional=null;pendingCategories=java.util.Collections.singletonList(saved);startSheetsAuth();' in r
assert 'setPositiveButton("Upload view"' in r and 'setNegativeButton("Cancel",null)' in r
assert 'web.loadUrl' not in r and 'evaluateJavascript' not in r
assert 'else if(syncOpenedAfter)syncOpenedAndReview()' in s
print('R56 9 static wiring checks PASS')
