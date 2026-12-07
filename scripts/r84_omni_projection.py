#!/usr/bin/env python3
"""Prepare an additive Omni+ projection; never rewrite existing roster formula.
Use fresh inspection from the designated tracker. Preview only; deployment
requires validation of the formula in Sheets and owner-approved destination."""
import json
import sys
import r76_bulk_views as bulk
import managed_views as legacy

TRACKER = '12sx7-_t9T0k2UdcNzR6ofUT4jUaHvh_mhGjFenxFoEo'

def formula():
    return ('=ARRAYFORMULA(LET(' + bulk.latest_fields(['omni_boost']) +
            'keys,O3:O&"|"&X3:X,'
            'lookup,HSTACK(CHOOSECOLS(latest,4)&"|"&CHOOSECOLS(latest,3),'
            'IF(REGEXMATCH(TO_TEXT(observed),"^[0-3]$"),observed,'
            'IF(observed="REVIEW TIED VALUES",observed,"REVIEW INVALID BOOST"))),'
            'IF(O3:O="","",IFNA(VLOOKUP(keys,lookup,2,FALSE),""))))))')

def generate(meta,cells):
    if meta.get('spreadsheetId') != TRACKER or cells.get('spreadsheetId') != TRACKER:
        raise ValueError('wrong tracker')
    sheets={s['properties']['sheetId']:s['properties'] for s in meta['sheets']}
    inspected={s['properties']['sheetId']:s for s in cells['sheets']}
    roster=sheets[bulk.ROSTER_ID]; source=sheets[bulk.SOURCE_ID]
    if roster['title']!=legacy.VIEWS[0][1] or roster['gridProperties']['columnCount']!=24 or source['title']!=legacy.SOURCE:
        raise ValueError('unexpected managed grid')
    def grid(sid):
        detail=inspected[sid]
        if detail['properties']['title']!=sheets[sid]['title']: raise ValueError('wrong tab')
        g,=detail['data']
        if g.get('startRow',0) or g.get('startColumn',0): raise ValueError('wrong origin')
        return g['rowData']
    def value(rows,r,c,kind='stringValue'):
        values=rows[r].get('values',[])
        return values[c].get('userEnteredValue',{}).get(kind,'') if c<len(values) else ''
    source_rows=grid(bulk.SOURCE_ID)
    if [value(source_rows,0,c) for c in range(12)]!=legacy.HEADER:raise ValueError('source header')
    rows=grid(bulk.ROSTER_ID)
    expected=['Bulk copy ID',*[label for label,_ in bulk.ROSTER_FIELDS],'Account scope']
    if [value(rows,1,c) for c in range(14,24)]!=expected or value(rows,2,14,'formulaValue')!=bulk.roster_formula():
        raise ValueError('roster not exact expected projection')
    return {'requests':bulk.area(bulk.ROSTER_ID,24,'Latest observed Omni boost; blank is unknown, conflicts require review.',
                ['Omni boost'],formula(),[115])}

if __name__=='__main__':
    if len(sys.argv)!=3:sys.exit('Usage: r84_omni_projection.py metadata.json cells.json')
    with open(sys.argv[1]) as m,open(sys.argv[2]) as c:
        print(json.dumps(generate(json.load(m),json.load(c))))
