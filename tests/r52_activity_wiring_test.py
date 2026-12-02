import pathlib
p=pathlib.Path('app/src/main/java/com/hmoobgod/bfrevivedsync')
s=(p/'MainActivity.java').read_text();h=(p/'R52ItemHost.java').read_text();j=pathlib.Path('app/src/main/assets/r52_item_scan.js').read_text();a=pathlib.Path('app/src/main/assets/r52_account_capture.js').read_text()
checks=[
('explicit item route','if(R52ItemHost.allowedUrl(web.getUrl())){offerItemSync();return;}' in s),
('explicit account route','if(accountRoute()){offerAccountSync();return;}' in s),
('confirmed item scan','Confirm same intended account. Only the currently selected Items tab' in s),
('compact layout','setDomScanLayout(true);status.setText("Preparing item scan...")' in s),
('item cancel','if(itemHost!=null)itemHost.cancel()' in s),
('stable reads','if(++stable<3)' in h),
('scope check','active&&g==generation&&allowedUrl(view.getUrl())' in h),
('no new navigation','loadUrl(' not in h and '.click(' not in j and 'fetch(' not in j and 'XMLHttpRequest' not in j),
('account only numeric','return {ok:true,fields}' in a and 'return BFRAccountScan.read(document)' in s),
('account stable result','!first.equals(second)' in s),
('existing private archive','keepCategory(snapshot,navigation,collectionGeneration,url,CaptureMode.RENDERED_CATEGORY_SYNC)' in s),
('no repeated units; save only','showBatchSaved(snapshot,false)' in s and 'confirmCapturedBatch(null,ticket,gen,url,renderedCategoryNote(snapshot))' not in s),
('existing tracker confirmation','pendingProvisional=units;pendingCategories=drafts;startSheetsAuth()' in s),
]
for label,ok in checks:assert ok,label
print(f'{len(checks)}/{len(checks)} R52 static Activity integration assertions PASS (not runtime tests)')
