from pathlib import Path
s=Path('app/src/main/java/com/hmoobgod/bfrevivedsync/MainActivity.java').read_text()
checks={
 'batch control': 'dashboardMenu("Recovery",new String[]{"Upload saved","Upload batch","Saved categories"}' in s and 'this::chooseSavedAccount,this::syncCategories,this::categoryMenu' in s,
 'private save only': 'if(mode==CaptureMode.RENDERED_CATEGORY_SYNC){showBatchSaved(snapshot,true);return;}' in s and 'if(mode==CaptureMode.RENDERED_CATEGORY_SYNC&&validCategoryView(ticket,gen,url))showBatchSaved(snapshot,false);' in s,
 'save after disk readback': s.index('disk.write(data);ok=true')<s.index('showBatchSaved(snapshot,false)'),
 'quiet completion': 'Open next tab or Upload batch.' in s,
 'initial confirmation': 'if(batchCaptureConfirmed){beginItemBatchScan();return;}' in s and 'if(batchCaptureConfirmed){beginAccountBatchScan();return;}' in s,
 'consent after scope gate': 'if(!itemCurrent()){cancelDomFlow();return;}\n        batchCaptureConfirmed=true;' in s and 'if(!accountCurrent()){cancelDomFlow();return;}\n        batchCaptureConfirmed=true;' in s,
 'consent reset': 'onPause(){cancelDomFlow();batchCaptureConfirmed=false;' in s and 'private void detachCategories(){\n        batchCaptureConfirmed=false;' in s,
 'batch review': 'setTitle("Upload saved batch?")' in s and 'setPositiveButton("Upload batch"' in s,
 'immutable batch scope': 'epoch!=categoryEpoch||!summonerPage()||!url.equals(web.getUrl())||!drafts.equals' in s,
 'existing authorized writer': 'publishCapturedGrouped(provisional,categories)' in s and 'pendingProvisional=null;pendingCategories=drafts;startSheetsAuth();' in s,
 'nonmodal successful result': 'if(failed&&foreground&&(uploadAccount!=null||provisional!=null||categories!=null))' in s and 'finishCheck(brief);' in s,
 'manual details': 'setTitle("Last upload result")' in s and 'lastUploadDetails=shown;' in s,
 'no redundant units': 'Units already in Sheets are unchanged.' in s,
}
for name,ok in checks.items(): assert ok,name
print(f'{len(checks)}/{len(checks)} R53 static wiring checks PASS (not runtime)')
