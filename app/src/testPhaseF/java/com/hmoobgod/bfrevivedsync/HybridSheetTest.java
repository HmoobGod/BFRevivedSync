package com.hmoobgod.bfrevivedsync;
import org.junit.Test;
import java.util.*;
import org.json.*;
import static org.junit.Assert.*;
public class HybridSheetTest {
    @Test public void guardAndDelta()throws Exception{
        assertTrue(HybridSheet.ENABLED);assertFalse(HybridSheet.accepts("wrong"));
        assertEquals(13,HybridSheet.HEADER.length);
        Map<String,List<String>> map=new TreeMap<>();
        map.put("UNITS:bulk-1",HybridSheet.project("UNITS","bulk-1",Collections.singletonMap("name","=literal")));
        List<List<String>> a=HybridSheet.target(Collections.emptyList(),map,"abc",1);
        JSONArray init=HybridSheet.plan(Collections.emptyList(),a,100);
        assertTrue(init.getJSONObject(0).has("addSheet"));
        assertTrue(init.toString().contains("=literal"));
        assertFalse(init.toString().contains("formulaValue"));
        assertEquals(0,HybridSheet.plan(a,a,100).length());
        map.put("UNITS:bulk-2",HybridSheet.project("UNITS","bulk-2",Collections.emptyMap()));
        List<List<String>> b=HybridSheet.target(a,map,"def",2);
        assertEquals(3,HybridSheet.plan(a,b,100).length());
        assertEquals(a.get(2),b.get(2));
        try{HybridSheet.plan(a,b,10000000);fail();}catch(java.io.IOException ok){}
        try{HybridSheet.target(b,new TreeMap<>(),"ghi",3);fail();}catch(java.io.IOException ok){}
        try{new HybridSheet("wrong","unused");fail();}catch(java.io.IOException ok){}
    }
    @Test public void unchangedBootstrapAndDrift()throws Exception{
        SyncReceipt a=new SyncReceipt(),b=new SyncReceipt();
        a.at=1;b.at=2;a.scope=b.scope="same";a.sha="old";b.sha="new";
        a.hashes.put("ACCOUNT:bulk-1","a");b.hashes.putAll(a.hashes);
        assertTrue(HybridSheet.sameData(a,b));
        b.scope="other";assertFalse(HybridSheet.sameData(a,b));b.scope=a.scope;
        b.at=0;assertFalse(HybridSheet.sameData(a,b));b.at=2;
        b.coverage.put("extra","x");assertFalse(HybridSheet.sameData(a,b));b.coverage.clear();
        b.hashes.clear();assertFalse(HybridSheet.sameData(a,b));
        assertFalse(HybridSheet.sameData(null,b));
        assertFalse(HybridSheet.accepts(null));
        assertTrue(HybridSheet.error(new HybridSheet.SheetError(403)).contains("403"));
    }
}
