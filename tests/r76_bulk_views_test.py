import copy
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path('scripts').resolve()))
import managed_views as legacy
import r61_equipment_view as wearer
import r76_bulk_views as bulk


def cell(value, formula=False):
    return {'userEnteredValue': {'formulaValue' if formula else 'stringValue': value}} if value else {}


def fixture():
    info = (
        (bulk.SOURCE_ID, legacy.SOURCE, legacy.HEADER),
        (bulk.ROSTER_ID, legacy.VIEWS[0][1], legacy.VIEWS[0][4]),
        (bulk.EQUIPMENT_ID, wearer.TARGET, wearer.OLD + [''] * 3 + wearer.HEADERS),
    )
    meta = {'spreadsheetId': 'fixture', 'sheets': []}
    cells = copy.deepcopy(meta)
    for sid, title, header in info:
        props = {'sheetId': sid, 'title': title, 'gridProperties': {'rowCount': 10000, 'columnCount': len(header)}}
        meta['sheets'].append({'properties': props})
        rows = [{'values': list(map(cell, header))}]
        if sid != bulk.SOURCE_ID:
            formulas = [cell(legacy.roster, True)] if sid == bulk.ROSTER_ID else [
                cell(legacy.equipment, True), *[{} for _ in range(8)], cell(wearer.formula(), True)]
            rows = [{}, *rows, {'values': formulas}]
        cells['sheets'].append({'properties': props, 'data': [{'rowData': rows}]})
    return meta, cells


class BulkViews(unittest.TestCase):
    def test_only_new_columns_are_touched(self):
        requests = bulk.generate(*fixture())['requests']
        starts = {bulk.ROSTER_ID: 14, bulk.EQUIPMENT_ID: 17}
        stops = {bulk.ROSTER_ID: 24, bulk.EQUIPMENT_ID: 22}
        for request in requests:
            (kind, data), = request.items()
            if kind == 'appendDimension':
                self.assertEqual(data['length'], stops[data['sheetId']] - starts[data['sheetId']])
            elif kind == 'updateCells':
                coord = data['start']
                self.assertGreaterEqual(coord['columnIndex'], starts[coord['sheetId']])
                self.assertTrue(all(coord['columnIndex'] + len(row['values']) <= stops[coord['sheetId']]
                                    for row in data['rows']))
                self.assertEqual(data['fields'], 'userEnteredValue')
            else:
                bounds = data['range']
                first = bounds.get('startColumnIndex', bounds.get('startIndex'))
                last = bounds.get('endColumnIndex', bounds.get('endIndex'))
                self.assertGreaterEqual(first, starts[bounds['sheetId']])
                self.assertLessEqual(last, stops[bounds['sheetId']])

    def test_refuses_changed_tracker_grid_and_legacy_formula(self):
        for mutate in [
            lambda m, c: c.update(spreadsheetId='other'),
            lambda m, c: m['sheets'][1]['properties']['gridProperties'].update(columnCount=24),
            lambda m, c: c['sheets'][0]['data'][0]['rowData'][0]['values'].__setitem__(4, cell('wrong')),
            lambda m, c: c['sheets'][1]['data'][0]['rowData'][2]['values'].__setitem__(0, {}),
            lambda m, c: c['sheets'][2]['data'][0]['rowData'][2]['values'].__setitem__(9, {}),
        ]:
            meta, cells = fixture()
            mutate(meta, cells)
            with self.assertRaises(ValueError):
                bulk.generate(meta, cells)

    def test_formula_matches_scoped_incremental_observations(self):
        roster, equipment = bulk.roster_formula(), bulk.equipment_formula()
        for formula in (roster, equipment):
            for element in ('"MY_SUMMONER_BULK_PROFILE"', '"UNITS"', '"PROVISIONAL_PARTIAL"',
                            '"PROVISIONAL_FIELD"', '^bulk-[0-9a-f]{64}$', '^bulk-[1-9][0-9]{0,31}$',
                            'copykeys,CHOOSECOLS(history,1)&"|"&CHOOSECOLS(history,2)',
                            'fieldkeys,copykeys&"|"&CHOOSECOLS(history,3)',
                            'eventkeys,fieldkeys&"|"&CHOOSECOLS(history,5)',
                            'IF(SUM(eligible)=0,"",LET(', 'UNIQUE(FILTER(', 'SORT(HSTACK(fieldkeys,eventkeys,history),7,FALSE)',
                            'REVIEW TIED VALUES'):
                self.assertIn(element, formula)
            self.assertNotIn('UNVERIFIED', formula)
        self.assertIn('CHOOSECOLS(latest,5)="unit_id"', roster)
        self.assertIn('IF(COUNTIF(CHOOSECOLS(latest,5),"unit_id")=0,"",LET(', roster)
        self.assertIn('^(' + '|'.join(bulk.EQUIPMENT_FIELDS) + ')$', equipment)
        self.assertNotIn('SPLIT(', equipment)

    def test_android_shortcuts_only_retarget_designated_tracker(self):
        activity = Path('app/src/main/java/com/hmoobgod/bfrevivedsync/MainActivity.java').read_text()
        for name, cell in [('Roster', 'O1'), ('Equipment', 'R1')]:
            self.assertIn(f'managed{name}Url(target)+(BULK_TRACKER.equals(target)?"&range={cell}":"")', activity)


if __name__ == '__main__':
    unittest.main()
