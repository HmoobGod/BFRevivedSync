from pathlib import Path
import unittest
s=Path("app/src/main/java/com/hmoobgod/bfrevivedsync/MainActivity.java").read_text()
class Dashboard(unittest.TestCase):
    def test_only_five_visible_actions(self):
        layout=s.split("dashboardHeader=new LinearLayout(this);",1)[1].split("domCancelButton=new Button(this);",1)[0]
        self.assertEqual(layout.count("add(bar,"),4)
        self.assertEqual(layout.count("add(syncBar,"),1)
        for label in ("My Summoner","Collection","History","Settings"): self.assertIn('"'+label+'"',layout)
    def test_legacy_controls_reachable(self):
        menus=s.split("private void dashboardCollection()",1)[1].split("private boolean route(",1)[0]
        for action in ("chooseTracker","confirmClear","checkUpdates","openExternal","captureUnits","syncRenderedPage","captureCategory","categoryMenu","inspectPage","bulkProbe","chooseSavedAccount","syncCategories","collectionMenu"):
            self.assertIn(action,menus)
    def test_verified_counts_only_and_revoke(self):
        self.assertIn('if(!failed&&R74BulkDelta.validScope(provisional.rows().get(0).get(1))&&!capturedCounts.isEmpty())',s)
        self.assertIn('.remove("r84_confirmed_counts").remove("r84_confirmed_at")',s)
        self.assertIn('dashboardHeader.setVisibility(scanning?',s)
        self.assertIn('root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));',s)
if __name__=="__main__":unittest.main()
