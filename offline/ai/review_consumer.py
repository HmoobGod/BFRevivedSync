"""Read-only Google REST consumer. No credential acquisition, refresh or writes.
A caller supplies an already-authorized read-only access-token provider. No
live calls occur until a consumer is explicitly invoked. Local review state is
private; one caller must serialize access to a given store across processes.
"""
import json
import re
from urllib.parse import quote, urlencode
from urllib.request import Request, build_opener, HTTPRedirectHandler
from urllib.error import URLError
from native_change_reader import NativeChangeReader
from classified_changes import ReviewReplayStore, seed_reviewed
from reader import _unique
from staged import require, Refused

MAX_RESPONSE = 16 * 1024 * 1024
META_FIELDS = 'spreadsheetId,developerMetadata(metadataKey,metadataValue,location),sheets(properties(sheetId,title,sheetType,hidden,gridProperties(rowCount,columnCount)),developerMetadata(metadataKey,metadataValue,location))'
CELL_FIELDS = 'spreadsheetId,sheets(properties(sheetId,title),data(startRow,startColumn,rowData(values(userEnteredValue,note,dataValidation))))'

class _NoRedirect(HTTPRedirectHandler):
    def redirect_request(self,*args,**kwargs):
        return None

class GoogleReadOnly:
    def __init__(self, tracker, token_provider):
        require(isinstance(tracker,str) and re.fullmatch(r'[A-Za-z0-9_-]{15,200}',tracker),'approved workbook required')
        require(callable(token_provider),'read-only authorization provider required')
        self.tracker=tracker;self._token=token_provider;self._opener=build_opener(_NoRedirect())
    def _get(self,url,params):
        token=self._token()
        require(isinstance(token,str) and 0<len(token)<=8192 and re.fullmatch(r'[A-Za-z0-9._~+/=-]+',token),'authorization unavailable')
        req=Request(url+'?'+urlencode(params),headers={'Authorization':'Bearer '+token,'Accept':'application/json'},method='GET')
        try:
            with self._opener.open(req,timeout=60) as response:
                require(response.status==200,'read-only response status')
                raw=response.read(MAX_RESPONSE+1)
            require(len(raw)<=MAX_RESPONSE,'native response limit')
            obj=json.loads(raw,object_pairs_hook=_unique)
            require(isinstance(obj,dict),'native response shape');return obj
        except (URLError,OSError,ValueError,RecursionError) as exc:
            raise Refused('native read unavailable') from None
    def revision(self):
        doc=self._get('https://www.googleapis.com/drive/v3/files/'+quote(self.tracker,safe=''),{'fields':'id,version'})
        rev=doc.get('version');require(doc.get('id')==self.tracker and isinstance(rev,str) and re.fullmatch(r'[1-9][0-9]{0,18}',rev) and int(rev)<=2**63-1,'native Drive version unavailable')
        return int(rev)
    def metadata(self):
        return self._get('https://sheets.googleapis.com/v4/spreadsheets/'+quote(self.tracker,safe=''),{'fields':META_FIELDS})
    def cells(self,a1):
        return self._get('https://sheets.googleapis.com/v4/spreadsheets/'+quote(self.tracker,safe=''),{'ranges':a1,'includeGridData':'true','fields':CELL_FIELDS})
    def reader(self):
        return NativeChangeReader(self.tracker,self.revision,self.metadata,self.cells)

class ReviewConsumer:
    """Single-session consumer; only explicit review of the displayed hash advances.
    On restart the caller re-reads the interval. Pending reports are not persisted.
    The trusted local caller must serialize access to this store across processes.
    """
    def __init__(self,reader,store_path):
        require(isinstance(reader,NativeChangeReader),'native reader required')
        self.reader=reader;self.store=ReviewReplayStore(store_path);self._pending=None
    def bootstrap(self,anchor,rows,*,explicit=False):
        require(explicit is True and self.store.load() is None,'explicit initial review required')
        require(anchor==self.reader.observe(),'reviewed bootstrap anchor moved')
        checkpoint=seed_reviewed(anchor,rows)
        require(anchor==self.reader.observe(),'reviewed bootstrap anchor moved')
        self.store.initialize(checkpoint,explicit=True)
        return checkpoint.sha256
    def preview(self):
        self._pending=None
        expected=self.store.load();require(expected is not None,'reviewed bootstrap required')
        result=self.reader.read_classified(expected)
        self._pending=(expected,result)
        return {'report':result.report,'review_sha256':result.report_sha256}
    def acknowledge(self,review_sha256,*,explicit=False):
        require(explicit is True and self._pending is not None,'explicit pending review required')
        expected,result=self._pending
        require(review_sha256==result.report_sha256,'review report differs')
        self.store.acknowledge(expected,result,explicit=True)
        self._pending=None
        return result.checkpoint.sha256
