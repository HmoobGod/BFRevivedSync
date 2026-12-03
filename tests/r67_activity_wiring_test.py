from pathlib import Path
s=Path('app/src/main/java/com/hmoobgod/bfrevivedsync/MainActivity.java').read_text()
for start,end in [('private void syncSavedAll()', 'private void syncCategories()'),('private void reviewDomResult(', 'private void probeUnitsForBrowse(')]:
    r=s[s.index(start):s.index(end)]
    assert 'R67RosterMembership.prepare(' in r and 'batch.summary()' in r
    assert 'pendingProvisional=snapshot;pendingCategories=batch.drafts;startSheetsAuth();' in r
    assert 'drafts.equals(new java.util.ArrayList<>(categoryDrafts.values()))' in r
    assert 'setPositiveButton("Sync available"' in r
    assert 'web.loadUrl(' not in r and 'evaluateJavascript(' not in r
print('10/10 R67 activity wiring checks PASS (not runtime)')
