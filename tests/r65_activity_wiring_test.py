from pathlib import Path
s=Path('app/src/main/java/com/hmoobgod/bfrevivedsync/MainActivity.java').read_text()
r=s[s.index('private void syncSavedAll()'):s.index('private void syncCategories()')]
assert 'else if(i==13){syncSavedAll();}' in s
assert 'else if(syncSavedAfter)syncSavedAll()' in s
assert 'R65SavedRoster.load(dir,f->new android.util.AtomicFile(f).openRead())' in r
assert 'ProvisionalUnitSnapshot.createDomList(roster)' in r
assert 'validCategoryView(ticket,gen,url)' in r and r.count('epoch!=categoryEpoch')==2
assert 'if(snapshot==null||saved==null)' in r and 'return;' in r
assert 'pendingProvisional=snapshot;pendingCategories=batch.drafts;startSheetsAuth();' in r
assert 'setPositiveButton("Sync available"' in r and 'Confirm all saved observations' in r
assert 'Historical saved roster' in r and 'No fresh game scan' in r
assert all(x not in r for x in ('evaluateJavascript','loadUrl(','\.click('))
print('10 R65 static wiring checks PASS (not device runtime)')
