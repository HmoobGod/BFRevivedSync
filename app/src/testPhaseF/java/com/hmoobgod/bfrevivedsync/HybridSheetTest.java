package com.hmoobgod.bfrevivedsync;
import org.junit.Test;
import java.util.*;
import org.json.*;
import static org.junit.Assert.*;
public class HybridSheetTest {
    @Test public void guardAndDelta()throws Exception{
        assertFalse(HybridSheet.ENABLED);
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
}
