#!/usr/bin/env python3
"""Add bulk-profile projections beside the existing managed history views."""
import json
import sys

import managed_views as legacy
import r61_equipment_view as wearer_view

SOURCE_ID = 2007
ROSTER_ID = 2055
EQUIPMENT_ID = 2058
ROSTER_FIELDS = (
    ('Unit ID', 'unit_id'),
    ('Name', 'name'),
    ('Rarity', 'rarity'),
    ('Element', 'element'),
    ('Level', 'level'),
    ('Type', 'type'),
    ('BB level', 'bb_level'),
    ('SBB level', 'sbb_level'),
)
EQUIPMENT_FIELDS = ('sphere_by_slot', 'spheres', 'elgif_id')


def latest_fields(field_names):
    """Use one observation per scope, copy and field, keeping disagreements visible."""
    a, b, cat, d, e, rec, g, h, i, j, k, status = map(legacy.c, 'ABCDEFGHIJKL')
    selector = '|'.join(field_names)
    eligible = (
        f'({k}="MY_SUMMONER_BULK_PROFILE")*({cat}="UNITS")*({e}="PROVISIONAL_PARTIAL")*'
        f'({status}="PROVISIONAL_FIELD")*REGEXMATCH({a},"^provisional-[0-9a-f]{{64}}$")*'
        f'REGEXMATCH({b},"^bulk-[0-9a-f]{{64}}$")*REGEXMATCH({rec},"^bulk-[1-9][0-9]{{0,31}}$")*'
        f'({g}={j})*({d}={j})*REGEXMATCH(TO_TEXT({j}),"^[1-9][0-9]{{12}}$")*'
        f'REGEXMATCH({h},"^({selector})$")*({i}<>"")'
    )
    source = f'FILTER(HSTACK({b},REGEXREPLACE({rec},"^bulk-",""),{h},{i},IFERROR(VALUE({j}),0)),eligible=1)'
    # Exact repeats are harmless. Distinct values at the same newest timestamp remain a conflict.
    return (
        f'eligible,{eligible},IF(SUM(eligible)=0,"",LET('
        f'history,UNIQUE({source}),'
        'copykeys,CHOOSECOLS(history,1)&"|"&CHOOSECOLS(history,2),'
        'fieldkeys,copykeys&"|"&CHOOSECOLS(history,3),'
        'eventkeys,fieldkeys&"|"&CHOOSECOLS(history,5),'
        'frequencies,QUERY(eventkeys,"select Col1,count(Col1) group by Col1 label Col1 \'\',count(Col1) \'\'",0),'
        'latest,SORTN(SORT(HSTACK(fieldkeys,eventkeys,history),7,FALSE),9^9,2,1,TRUE),'
        'observed,IF(VLOOKUP(CHOOSECOLS(latest,2),frequencies,2,FALSE)>1,'
        '"REVIEW TIED VALUES",CHOOSECOLS(latest,6)),'
    )


def roster_formula():
    fields = [field for _, field in ROSTER_FIELDS]
    columns = ','.join(
        f'IFNA(VLOOKUP(rosterkeys&"|{field}",lookup,2,FALSE),"")' for field in fields
    )
    return (
        '=ARRAYFORMULA(LET(' + latest_fields(fields) +
        'IF(COUNTIF(CHOOSECOLS(latest,5),"unit_id")=0,"",LET('
        'copies,SORT(FILTER(CHOOSECOLS(latest,3,4),CHOOSECOLS(latest,5)="unit_id"),1,TRUE,2,TRUE),'
        'rosterkeys,CHOOSECOLS(copies,1)&"|"&CHOOSECOLS(copies,2),'
        'lookup,HSTACK(CHOOSECOLS(latest,1),observed),'
        'HSTACK(CHOOSECOLS(copies,2),' + columns +
        ',CHOOSECOLS(copies,1))))))))'
    )


def equipment_formula():
    return (
        '=ARRAYFORMULA(LET(' + latest_fields(EQUIPMENT_FIELDS) +
        'SORT(HSTACK(CHOOSECOLS(latest,4,5),observed,CHOOSECOLS(latest,7,3)),5,TRUE,1,TRUE,2,TRUE)'
        '))))'
    )


def area(sheet_id, start, note, headers, formula, widths):
    end = start + len(headers)
    return [
        {'appendDimension': {'sheetId': sheet_id, 'dimension': 'COLUMNS', 'length': len(headers)}},
        {'updateCells': {
            'start': {'sheetId': sheet_id, 'rowIndex': 0, 'columnIndex': start},
            'rows': [
                {'values': [{'userEnteredValue': {'stringValue': note}}]},
                {'values': [{'userEnteredValue': {'stringValue': title}} for title in headers]},
                {'values': [{'userEnteredValue': {'formulaValue': formula}}]},
            ],
            'fields': 'userEnteredValue',
        }},
        {'repeatCell': {
            'range': {'sheetId': sheet_id, 'startRowIndex': 1, 'endRowIndex': 2,
                      'startColumnIndex': start, 'endColumnIndex': end},
            'cell': {'userEnteredFormat': {'backgroundColor': {'red': .89, 'green': .91, 'blue': .93},
                                          'textFormat': {'bold': True}, 'wrapStrategy': 'WRAP'}},
            'fields': 'userEnteredFormat',
        }},
        *[
            {'updateDimensionProperties': {
                'range': {'sheetId': sheet_id, 'dimension': 'COLUMNS', 'startIndex': col, 'endIndex': col + 1},
                'properties': {'pixelSize': width},
                'fields': 'pixelSize',
            }}
            for col, width in enumerate(widths, start)
        ],
    ]


def generate(meta, cells):
    if not meta.get('spreadsheetId') or meta['spreadsheetId'] != cells.get('spreadsheetId'):
        raise ValueError('Observation and view inspection must come from the same tracker')
    live = {s['properties']['sheetId']: s['properties'] for s in meta['sheets']}
    inspected = {s['properties']['sheetId']: s for s in cells['sheets']}
    expectations = (
        (SOURCE_ID, legacy.SOURCE, legacy.HEADER, 0, ()),
        (ROSTER_ID, legacy.VIEWS[0][1], legacy.VIEWS[0][4], 1, (0,)),
        (EQUIPMENT_ID, wearer_view.TARGET, wearer_view.OLD + [''] * 3 + wearer_view.HEADERS,
         1, (0, 9)),
    )
    for sheet_id, title, header, row, anchors in expectations:
        sheet = live.get(sheet_id, {})
        detail = inspected.get(sheet_id, {})
        if (sheet.get('title') != title or detail.get('properties', {}).get('title') != title or
                sheet.get('gridProperties', {}).get('columnCount') != len(header) or
                sheet.get('gridProperties', {}).get('rowCount', 0) < 3):
            raise ValueError(f'Unexpected managed tab or column count for {title}')
        grid, = detail.get('data', [])
        if grid.get('startRow', 0) or grid.get('startColumn', 0):
            raise ValueError(f'Expected inspection from A1 on {title}')
        rows = grid.get('rowData', [])
        values = rows[row].get('values', []) if len(rows) > row else []
        actual = [c.get('userEnteredValue', {}).get('stringValue', '') for c in values]
        if actual != header:
            raise ValueError(f'Unexpected header for {title}')
        if anchors:
            values = rows[2].get('values', []) if len(rows) > 2 else []
            for col in anchors:
                if len(values) <= col or not values[col].get('userEnteredValue', {}).get('formulaValue'):
                    raise ValueError(f'Unexpected historical formula for {title}')
    return {'requests': [
        *area(ROSTER_ID, 14, 'Bulk profile roster. Latest observed fields per copy and account scope. Missing fields are unknown.',
              ['Bulk copy ID', *[label for label, _ in ROSTER_FIELDS], 'Account scope'],
              roster_formula(), [130, 110, 240, 80, 105, 80, 105, 90, 90, 490]),
        *area(EQUIPMENT_ID, 17,
              'Bulk profile equipment. sphere_by_slot is ordered. spheres lists IDs without positions. Values marked empty were observed.',
              ['Bulk copy ID', 'Field', 'Observed value', 'Observed at (UTC epoch ms)', 'Account scope'],
              equipment_formula(), [130, 160, 340, 175, 490]),
    ]}


if __name__ == '__main__':
    if len(sys.argv) != 3:
        sys.exit('Usage: r76_bulk_views.py fresh-metadata.json managed-cells.json')
    with open(sys.argv[1]) as metadata, open(sys.argv[2]) as inspected_cells:
        print(json.dumps(generate(json.load(metadata), json.load(inspected_cells)), ensure_ascii=False))
