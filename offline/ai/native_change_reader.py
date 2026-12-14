"""Read-only native Sheets adapter for the R193 ordered-ledger interval.

Callbacks must use the approved workbook, native developerMetadata and literal
CellData. A Drive version is not the revision-history list identifier. Never
manufacture ownership from titles or a pointer. No write callback is accepted.
"""
import json
import re
from change_reader import observe_anchor, read_interval, PAGE_ROWS
from ledger_archive import HEADER
from reader import _unique
from staged import Grid, require, string_ok, Refused

OWNER = 'bf_revived_ai_grid_owner'
WORKBOOK = 'bf_revived_ai_workbook'
LEDGER = 'BF Sync Observations v1'
POINTER = 'BF AI Pointer'


def _markers(doc, key):
    entries = doc.get('developerMetadata', [])
    require(isinstance(entries,list) and all(isinstance(e,dict) for e in entries),'native metadata shape')
    return [e for e in entries if e.get('metadataKey') == key]


def native_layout(book, tracker):
    require(isinstance(book,dict) and book.get('spreadsheetId') == tracker,'native tracker identity')
    marker = _markers(book,WORKBOOK)
    require(len(marker)==1 and marker[0].get('metadataValue')=='foreground-v1' and marker[0].get('location')=={'spreadsheet':True},'native workbook approval unavailable')
    sheets=book.get('sheets');require(isinstance(sheets,list) and 0<len(sheets)<=1000,'native sheet coverage')
    grids=[]; titles={}; pointer=None; ledger=None
    for tab in sheets:
        require(isinstance(tab,dict) and isinstance(tab.get('properties'),dict),'native sheet properties')
        p=tab['properties'];sid=p.get('sheetId');title=p.get('title');shape=p.get('gridProperties')
        require(type(sid) is int and 0<=sid<2**31 and sid not in titles and isinstance(title,str) and title and title not in titles.values() and p.get('sheetType')=='GRID' and isinstance(shape,dict),'native grid identity')
        nr,nc=shape.get('rowCount'),shape.get('columnCount')
        require(type(nr) is int and type(nc) is int and nr>0 and nc>0 and nr*nc<=10_000_000,'native grid bounds')
        ownership=_markers(tab,OWNER);require(len(ownership)<=1,'duplicate native owner')
        role='manual'
        if ownership:
            entry=ownership[0];role=entry.get('metadataValue')
            require(entry.get('location')=={'sheetId':sid} and isinstance(role,str) and (role=='pointer' or re.fullmatch(r'stage:[A-Za-z0-9_-]{1,64}',role)),'native owner binding')
            require(type(p.get('hidden',False)) is bool,'native visibility')
            if role=='pointer':
                require(pointer is None and title==POINTER and (nr,nc)==(1,1) and not p.get('hidden',False),'native pointer ownership')
                pointer=sid
            else: require(title==f'BF AI {sid} {role[6:]}' and p.get('hidden') is True,'native stage ownership')
        if title==LEDGER:
            require(role=='manual' and nc>=12,'native ledger ownership');ledger=sid
        grids.append(Grid(sid,nr,nc,role));titles[sid]=title
    require(pointer is not None and ledger is not None,'native pointer or ledger unavailable')
    require(sum(g.rows*g.cols for g in grids)<=10_000_000,'native workbook capacity')
    return grids,titles,pointer,ledger


def literal_rows(document,tracker,sid,title,start,count,width):
    """Exact bounded rectangle; no inferred missing rows or formula results."""
    require(isinstance(document,dict) and document.get('spreadsheetId')==tracker,'cell workbook identity')
    sheets=document.get('sheets');require(isinstance(sheets,list) and len(sheets)==1 and isinstance(sheets[0],dict),'cell sheet coverage')
    tab=sheets[0];p=tab.get('properties',{});require(isinstance(p,dict) and type(p.get('sheetId')) is int and p['sheetId']==sid and p.get('title')==title,'cell sheet identity')
    data=tab.get('data');require(isinstance(data,list) and len(data)==1 and isinstance(data[0],dict),'cell block coverage')
    block=data[0];offset=block.get('startRow',0);column=block.get('startColumn',0)
    require(type(offset) is int and offset==start-1 and type(column) is int and column==0,'cell range offset')
    rows=block.get('rowData');require(isinstance(rows,list) and len(rows)==count,'cell row coverage')
    result=[]
    for row in rows:
        require(isinstance(row,dict) and isinstance(row.get('values'),list) and len(row['values'])==width,'cell column coverage')
        values=[]
        for cell in row['values']:
            require(isinstance(cell,dict) and not {'note','dataValidation'}.intersection(cell),'nonliteral cell metadata')
            value=cell.get('userEnteredValue',{})
            require(isinstance(value,dict) and (not value or set(value)=={'stringValue'} and string_ok(value['stringValue'])),'nonliteral cell value')
            values.append(value.get('stringValue',''))
        result.append(values)
    return result


class NativeChangeReader:
    def __init__(self,tracker,revision,metadata,cells,*,synthetic=False):
        self.tracker=tracker;self.revision=revision;self.metadata=metadata;self.cells=cells;self.synthetic=synthetic
        self._ledger=None;self._titles=None
    def _version(self):
        rev=self.revision();require(type(rev) is int and rev>0,'Drive version unavailable');return rev
    def _read(self,sid,title,first,count,width):
        require(1<=count<=PAGE_ROWS and width in (1,2,12),'bounded native read')
        a1="'"+title.replace("'","''")+"'!A"+str(first)+":"+{1:'A',2:'B',12:'L'}[width]+str(first+count-1)
        return literal_rows(self.cells(a1),self.tracker,sid,title,first,count,width)
    def observe(self):
        before=self._version();grids,titles,pointer,ledger=native_layout(self.metadata(),self.tracker)
        raw=self._read(pointer,titles[pointer],1,1,1)[0][0]
        try: p=json.loads(raw,object_pairs_hook=_unique)
        except (ValueError,TypeError,RecursionError) as e: raise Refused('invalid pointer') from e
        require(isinstance(p,dict) and isinstance(p.get('tables'),list),'pointer shape')
        refs=[r for r in p['tables'] if isinstance(r,dict) and r.get('name')=='Metadata'];require(len(refs)==1,'pointer Metadata identity')
        ref=refs[0];sid=ref.get('sheetId');count=ref.get('rows');require(type(sid) is int and type(count) is int and 1<=count<=128 and ref.get('cols')==2,'Metadata bounds')
        require(any(g.id==sid and g.rows==count and g.cols==2 and g.owner==ref.get('owner') and g.owner.startswith('stage:') for g in grids),'Metadata native identity')
        meta=self._read(sid,titles[sid],1,count,2)
        require(self._version()==before,'native anchor moved')
        anchor=observe_anchor(self.tracker,self.tracker,ledger,before,raw,grids,meta,synthetic=self.synthetic)
        self._ledger=ledger;self._titles=titles
        return anchor
    def read_page(self,first,count):
        require(self._ledger is not None and type(first) is int and first>=2,'native observation required')
        rows=self._read(self._ledger,self._titles[self._ledger],first,count,len(HEADER))
        return list(enumerate(rows,first))
    def read(self,reviewed):
        return read_interval(reviewed,self.observe,self.read_page)
