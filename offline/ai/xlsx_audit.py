"""Read-only OOXML export audit; no Google ownership or deletion proof."""
import hashlib
import json
import re
import zipfile
import xml.etree.ElementTree as ET
from staged import encode, require, string_ok, EXPORT_CELLS

NS = '{http://schemas.openxmlformats.org/spreadsheetml/2006/main}'
REL = '{http://schemas.openxmlformats.org/officeDocument/2006/relationships}id'


def _text(element):
    return ''.join(t.text or '' for t in element.iter(NS+'t'))


def _shared(z):
    if 'xl/sharedStrings.xml' not in z.namelist(): return []
    with z.open('xl/sharedStrings.xml') as f:
        strings=[]
        for _,e in ET.iterparse(f,events=('end',)):
            if e.tag==NS+'si':
                strings.append(_text(e)); e.clear()
        return strings


def _sheet_paths(z):
    rels={e.attrib['Id']:e.attrib['Target'] for e in ET.fromstring(z.read('xl/_rels/workbook.xml.rels'))}
    result={}
    for s in ET.fromstring(z.read('xl/workbook.xml')).iter(NS+'sheet'):
        name=s.attrib['name']; path=rels[s.attrib[REL]]
        path=path.lstrip('/') if path.startswith('/') else 'xl/'+path
        require(name not in result and re.fullmatch(r'xl/worksheets/sheet[0-9]+\.xml',path),'sheet identity')
        result[name]=path
    return result


def _col(label):
    n=0
    for c in label: n=n*26+ord(c)-64
    return n-1


def _rows(z,path,strings,height,width):
    require(type(height) is int and type(width) is int and 0<height*width<=EXPORT_CELLS and height>0 and 0<width<=128,'grid bounds')
    prior=0
    with z.open(path) as f:
        for _,e in ET.iterparse(f,events=('end',)):
            if e.tag!=NS+'row': continue
            n=int(e.attrib['r']); require(prior<n<=height,'row position')
            for _ in range(prior+1,n): yield ['']*width
            row=['']*width; seen=set()
            for c in e.findall(NS+'c'):
                m=re.fullmatch(r'([A-Z]+)([1-9][0-9]*)',c.attrib.get('r',''))
                require(m is not None and int(m[2])==n,'cell position')
                col=_col(m[1]); require(0<=col<width and col not in seen,'column position'); seen.add(col)
                require(c.find(NS+'f') is None,'formula in exported AI grid')
                v=c.find(NS+'v'); kind=c.attrib.get('t')
                if kind=='s':
                    require(v is not None and v.text is not None and v.text.isdecimal() and int(v.text)<len(strings),'shared string index')
                    value=strings[int(v.text)]
                elif kind=='inlineStr': value=_text(c)
                elif v is None or v.text is None: value=''
                else: require(False,'nonliteral exported cell')
                require(string_ok(value),'exported string'); row[col]=value
            yield row; prior=n; e.clear()
        for _ in range(prior+1,height+1): yield ['']*width


def _hash_rows(rows):
    h=hashlib.sha256(); h.update(b'['); first=True
    for row in rows:
        if not first: h.update(b',')
        h.update(encode(row)); first=False
    h.update(b']'); return h.hexdigest()


def audit(path, observed, expected_pointer):
    """Observed list: Google ID,title,rows,cols. Excel IDs are not Google IDs."""
    ids={r[0] for r in observed}; titles={r[1] for r in observed}
    require(len(ids)==len(titles)==len(observed),'observed grid identity')
    with zipfile.ZipFile(path) as z:
        require(z.testzip() is None,'export CRC')
        paths=_sheet_paths(z); require(set(paths)==titles,'export sheet coverage')
        strings=_shared(z)
        p=list(_rows(z,paths['BF AI Pointer'],strings,1,1))[0][0]
        require(p==expected_pointer,'export pointer mismatch')
        refs={t['sheetId']:t for t in json.loads(p)['tables']}; result=[]
        for sid,title,h,w in observed:
            if not re.fullmatch(r'BF AI [0-9]+ [A-Za-z0-9_-]+',title): continue
            require(title.split()[2]==str(sid),'staging title mismatch')
            sha=_hash_rows(_rows(z,paths[title],strings,h,w))
            active=sid in refs
            if active:
                t=refs[sid]; require((h,w,sha)==(t['rows'],t['cols'],t['sha256']),'active export digest')
            result.append(dict(sheet_id=sid,title=title,rows=h,cols=w,sha256=sha,active=active,
                               published_digest_verified=active))
        require({r['sheet_id'] for r in result if r['active']}==set(refs),'active export coverage')
        return dict(sheet_count=len(paths),generation=json.loads(p)['generation'],grids=result,
                    ownership_verified=False,pending_state_verified=False,delete_authorized=False)
