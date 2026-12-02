from pathlib import Path
s=Path('app/src/main/java/com/hmoobgod/bfrevivedsync/MainActivity.java').read_text()
j=Path('app/src/main/assets/r54_opened_capture.js').read_text()
checks={
 'explicit dispatch':'if(R54OpenedEvidence.allowed(web.getUrl())){offerOpenedEvidence();return;}' in s,
 'existing unit and item dispatch':'if(R50DomUnitHost.allowedUrl(web.getUrl())){offerDomSync();return;}' in s and 'if(R52ItemHost.allowedUrl(web.getUrl())){offerItemSync();return;}' in s,
 'same foreground consent':'if(batchCaptureConfirmed){beginOpenedEvidence();return;}' in s and 'if(!openedEvidenceCurrent()){cancelDomFlow();return;}' in s,
 'exact route scope':'R54OpenedEvidence.allowed(web.getUrl())&&java.util.Objects.equals(domUrl,web.getUrl())' in s,
 'epoch guard':'domNav==navigation&&domGeneration==collectionGeneration&&domCategoryEpoch==categoryEpoch' in s,
 'two stable callbacks':'!first.equals(second)' in s[s.index('private void readOpenedEvidence()'):s.index('private void syncAllCaptured()')],
 'native validation':'R54OpenedEvidence.create(domUrl,o.getString("category"),o.getString("tab"),rows,System.currentTimeMillis())' in s,
 'save only':'keepCategory(snapshot,navigation,collectionGeneration,url,CaptureMode.RENDERED_CATEGORY_SYNC)' in s[s.index('private void readOpenedEvidence()'):s.index('private void syncAllCaptured()')],
 'raid query category attachment':'if(collectionPath(web.getUrl())==null&&!R54OpenedEvidence.squad(web.getUrl())){detachCategories();return;}' in s,
 'batch category summary':'"SQUADS","ACCOUNT","UNIT_DETAILS"' in s,
 'no new requests':all(x not in j for x in ['fetch(','XMLHttpRequest','window.location=','.click(']),
 'readiness and private data boundaries':'SQUAD_TITLE_MISMATCH' in j and 'FORMATION_SCOPE_UNKNOWN' in j and 'DETAIL_BOX_NOT_READY' in j,
}
for k,v in checks.items():assert v,k
print(f'{len(checks)}/{len(checks)} R54 static wiring checks PASS (not runtime)')
