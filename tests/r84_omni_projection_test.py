import copy
import sys
import unittest
from pathlib import Path
sys.path.insert(0,str(Path('scripts').resolve()))
import r84_omni_projection as omni
import r76_bulk_views as bulk
import managed_views as legacy

def cell(v,kind='stringValue'):
    return {'userEnteredValue':{kind:v}} if v else {}

def fixture():
    meta={'spreadsheetId':omni.TRACKER,'sheets':[]}
    cells=copy.deepcopy(meta)
    for sid,title,width in [(bulk.SOURCE_ID,legacy.SOURCE,12),(bulk.ROSTER_ID,legacy.VIEWS[0][1],24)]:
        props={'sheetId':sid,'title':title,'gridProperties':{'columnCount':width,'rowCount':10000}}
        meta['sheets'].append({'properties':props})
        if sid==bulk.SOURCE_ID:rows=[{'values':list(map(cell,legacy.HEADER))}]
        else:rows=[{}, {'values':[{}]*14+list(map(cell,['Bulk copy ID',*[label for label,_ in bulk.ROSTER_FIELDS],'Account scope']))},
                   {'values':[{}]*14+[cell(bulk.roster_formula(),'formulaValue')]}]
        cells['sheets'].append({'properties':props,'data':[{'rowData':rows}]})
    return meta,cells

class Projection(unittest.TestCase):
    def test_add_only(self):
        requests=omni.generate(*fixture())['requests']
        self.assertEqual(requests[0]['appendDimension']['length'],1)
        self.assertEqual(requests[1]['updateCells']['start']['columnIndex'],24)
        self.assertEqual(requests[1]['updateCells']['fields'],'userEnteredValue')
        self.assertTrue(all(len(r['values'])==1 for r in requests[1]['updateCells']['rows']))
    def test_refuse_changes(self):
        for mutation in [lambda m,c:m.update(spreadsheetId='other'),
                         lambda m,c:m['sheets'][1]['properties']['gridProperties'].update(columnCount=25),
                         lambda m,c:c['sheets'][1]['data'][0]['rowData'][2]['values'].__setitem__(14,{})]:
            m,c=fixture();mutation(m,c)
            with self.assertRaises(ValueError):omni.generate(m,c)
    def test_formula_contract(self):
        f=omni.formula()
        for token in ('omni_boost','O3:O&"|"&X3:X','REVIEW TIED VALUES','REVIEW INVALID BOOST','^[0-3]$','IFNA(VLOOKUP','PROVISIONAL_FIELD'):
            self.assertIn(token,f)
        self.assertEqual(f.count('('),f.count(')'))
if __name__=='__main__':unittest.main()
