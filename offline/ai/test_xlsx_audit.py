import io
import unittest
import zipfile
from staged import Refused, digest, encode
from xlsx_audit import _rows, _hash_rows, _shared

class XlsxAuditTests(unittest.TestCase):
    def book(self, xml):
        b=io.BytesIO()
        with zipfile.ZipFile(b,'w') as z:
            z.writestr('xl/sharedStrings.xml','<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><si><t>René</t></si></sst>')
            z.writestr('sheet.xml','<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>'+xml+'</sheetData></worksheet>')
        return zipfile.ZipFile(b)
    def test_exact_literal_padding_and_digest(self):
        with self.book('<row r="2"><c r="B2" t="s"><v>0</v></c><c r="C2" t="inlineStr"><is><t>001</t></is></c></row>') as z:
            rows=list(_rows(z,'sheet.xml',_shared(z),3,3))
            self.assertEqual(rows,[['','',''],['','René','001'],['','','']])
            self.assertEqual(_hash_rows(iter(rows)),digest(encode(rows)))
    def test_formula_numeric_and_duplicate_refusal(self):
        for cells in ('<c r="A1"><f>1+1</f><v>2</v></c>','<c r="A1"><v>1</v></c>','<c r="A1"/><c r="A1"/>','<c r="B1"/>'):
            with self.book('<row r="1">'+cells+'</row>') as z:
                with self.assertRaises(Refused): list(_rows(z,'sheet.xml',[],1,1))
