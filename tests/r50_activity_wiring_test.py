import pathlib
p=pathlib.Path("app/src/main/java/com/hmoobgod/bfrevivedsync")
s=(p/"MainActivity.java").read_text()
h=(p/"R50DomUnitHost.java").read_text()
checks=[
("explicit host setup","domHost=new R50DomUnitHost(this,web" in s),
("explicit Units route","if(R50DomUnitHost.allowedUrl(web.getUrl())){offerDomSync();return;}" in s),
("account confirmation","Confirm you are signed into the intended Revived account" in s),
("same route and epochs","domNav==navigation&&domGeneration==collectionGeneration&&domCategoryEpoch==categoryEpoch" in s),
("foreground gate","domFlow&&!destroyed&&foreground" in s),
("touch cancel","web.setOnTouchListener((view,event)->{if(domFlow){cancelDomFlow();return false;}" in s),
("page start cancel","onPageStarted(WebView view, String url, android.graphics.Bitmap icon) {\n                cancelDomFlow();" in s),
("history cancel","doUpdateVisitedHistory(WebView view,String url,boolean reload){\n                cancelDomFlow();" in s),
("pause cancel","onPause(){cancelDomFlow();" in s),
("destroy close","if(domHost!=null)domHost.close();" in s),
("HTTP 429 stop","response.getStatusCode()==429" in s),
("private nonbackup","getNoBackupFilesDir()" in h),
("atomic checkpoint","atomic.readFully()" in h and "atomic.finishWrite(out)" in h),
("no persistent bridge","addJavascriptInterface(" not in h and "addJavascriptInterface(" not in s),
("validated complete result","ProvisionalUnitSnapshot.createDomList(result)" in s and "!result.listComplete" in s),
("approved tracker recheck","!target.equals(getPreferences(MODE_PRIVATE).getString(\"approved_tracker\",\"\"))" in s),
("existing authorization","pendingProvisional=snapshot;pendingCategories=batch.drafts;startSheetsAuth();" in s),
("retry saved immutable snapshot","domHost.reviewLatest(true)" in s and "candidate.listComplete" in h),
("legacy preserved","syncAllLegacy()" in s and "scanCollectionList(false,true,true)" in s),
("clear checkpoint scope","domHost.clearCheckpoints()" in s),
]
for name,ok in checks:
    assert ok,name
print(f"{len(checks)}/{len(checks)} R50 static Activity wiring assertions PASS (not runtime tests)")
