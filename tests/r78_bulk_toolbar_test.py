"""Regression checks for distinct Android bulk and rendered upload entry points."""
from pathlib import Path
import unittest


ACTIVITY = Path("app/src/main/java/com/hmoobgod/bfrevivedsync/MainActivity.java").read_text()


def between(start, end):
    return ACTIVITY.split(start, 1)[1].split(end, 1)[0]


class BulkToolbarTest(unittest.TestCase):
    def test_sync_all_is_dispatched_before_the_rendered_scan_controls(self):
        self.assertIn('add(syncBar,SYNC_ALL_LABEL,this::syncAllCaptured);', ACTIVITY)
        handler = between("private void add(", "private boolean route(")
        self.assertLess(handler.index("if(SYNC_ALL_LABEL.equals(text)){action.run();return;}"),
                        handler.index("if(unitSweepActive)"))
        self.assertIn("scanPage&&!unitSweepPublish", handler)
        self.assertIn("scanPage&&!categorySweepPublish", handler)

    def test_bulk_preflight_keeps_rate_limits_and_does_not_switch_to_scan_page(self):
        bulk = between("private void syncAllCaptured()", "private String bulkInstallationKey()")
        self.assertNotIn("syncRenderedPage()", bulk)
        self.assertIn("Bulk capture could not start. Use Scan page", bulk)
        for gate in ("bulkCapture.rateLimited()", "GoogleSheetsTransport.checkQuota()", "BULK_TRACKER.equals("):
            self.assertLess(bulk.index(gate), bulk.index("bulkCapture.start(source)"))
        for cancel in ("cancelUnitSweep();", "cancelCategorySweep();"):
            self.assertLess(bulk.index(cancel), bulk.index("bulkCapture.start(source)"))

    def test_bulk_and_rendered_publications_have_distinct_review_and_payloads(self):
        review = between("private void reviewBulk(", "private void syncRenderedPage()")
        self.assertIn('.setPositiveButton("Upload bulk"', review)
        self.assertIn("pendingProvisional=snapshot;pendingCategories=null", review)
        batch = between("private void syncCategories()", "private void showBatchSaved(")
        self.assertIn("Upload batch sends saved page scans.", batch)
        self.assertIn("pendingProvisional=null;pendingCategories=drafts", batch)
        self.assertIn('this::captureUnits,this::syncRenderedPage,this::captureCategory', ACTIVITY)
        self.assertIn('dispatchAction(names[i],actions[i])', ACTIVITY)
        scan = between("private void syncRenderedPage()", "private void syncAllLegacy()")
        for route in ("offerDomSync()", "offerItemSync()", "offerAccountSync()", "offerOpenedEvidence()"):
            self.assertIn(route, scan)


if __name__ == "__main__":
    unittest.main()
