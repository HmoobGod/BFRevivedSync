import sys,unittest
sys.path.insert(0,"scripts")
import r86_current_roster as r
SCOPE="bulk-"+"a"*64
def fields(i,boost):
    base=["provisional-"+"b"*64,SCOPE,"UNITS","100","PROVISIONAL_PARTIAL","bulk-"+i,"100"]
    return [base+["","","","MY_SUMMONER_BULK_PROFILE","PROVISIONAL_RECORD"],
            base+["unit_id","123","100","MY_SUMMONER_BULK_PROFILE","PROVISIONAL_FIELD"],
            base+["omni_boost",boost,"100","MY_SUMMONER_BULK_PROFILE","PROVISIONAL_FIELD"]]
class Current(unittest.TestCase):
    def test_current_history(self):
        rows=fields("1","3")+fields("2","0")+r.manifest(SCOPE,101,["1","2"])+r.manifest(SCOPE,102,["2"])
        result=r.project(rows,SCOPE)
        self.assertEqual([x["copy_id"] for x in result["current"]],["2"])
        self.assertEqual(result["historical_not_current"][0]["omni_boost"],"3")
        self.assertEqual(result["current"][0]["omni_boost"],"0")
    def test_incomplete_does_not_replace(self):
        rows=fields("1","3")+fields("2","0")+r.manifest(SCOPE,101,["1","2"])+r.manifest(SCOPE,102,["2"])[:-1]
        self.assertEqual(len(r.project(rows,SCOPE)["current"]),2)
    def test_invalid_completion(self):
        rows=fields("1","3")+r.manifest(SCOPE,101,["1"])
        rows[-2][8]="2"
        with self.assertRaises(ValueError):r.project(rows,SCOPE)
    def test_no_manifest(self):
        with self.assertRaises(ValueError):r.project(fields("1","3"),SCOPE)
if __name__=="__main__":unittest.main()
