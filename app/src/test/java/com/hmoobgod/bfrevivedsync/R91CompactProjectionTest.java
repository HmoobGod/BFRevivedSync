package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class R91CompactProjectionTest {
    static List<List<String>> fixture()throws Exception{
        String scope="bulk-"+String.join("",Collections.nCopies(64,"a"));
        Map<String,Map<String,String>> units=new TreeMap<>();List<String> current=new ArrayList<>();
        for(int i=0;i<4549;i++){
            String id=Integer.toString(100000000+i);Map<String,String> f=new TreeMap<>();
            f.put("unit_id","810688");f.put("name","Synthetic Guardian of the Azure Frontier");f.put("rarity","8");f.put("element","light");f.put("level","150");f.put("type","Anima");f.put("omni_boost","3");units.put(id,f);
            if(i<3886)current.add(id);
        }
        return R88Projection.make(new R86Membership(scope,100,current),units);
    }
    @Test public void reproducesOldPayloadLimitAndCompactRoundTrip()throws Exception{
        List<List<String>> rows=fixture();assertEquals(4551,rows.size());assertEquals("3886",rows.get(0).get(3));
        try{R88ProjectionJson.payload(4307,rows);fail("legacy oversized payload accepted");}
        catch(IOException expected){assertEquals("projection payload limit",expected.getMessage());}
        byte[] bytes=R91ProjectionJson.rawPayload(rows.size(),rows);assertTrue(bytes.length<1000000);
        JSONObject body=new JSONObject(new String(bytes,StandardCharsets.UTF_8));assertEquals("RAW",body.getString("valueInputOption"));
        JSONObject entry=body.getJSONArray("data").getJSONObject(0);JSONObject grid=entry.getJSONObject("dataFilter").getJSONObject("gridRange");
        assertEquals(2088,grid.getInt("sheetId"));assertEquals(4551,grid.getInt("endRowIndex"));assertEquals(9,grid.getInt("endColumnIndex"));
        JSONArray values=entry.getJSONArray("values");assertEquals(rows.size(),values.length());
        for(int i=0;i<rows.size();i++)for(int j=0;j<9;j++)assertEquals(rows.get(i).get(j),values.getJSONArray(i).get(j));
        System.out.println("R91 synthetic 4551-row RAW payload bytes: "+bytes.length);
    }
    @Test public void stringsAndTailRemainExact()throws Exception{
        List<List<String>> rows=Arrays.asList(Arrays.asList("=1+1","001","TRUE","","é","1/2","a\tb","\"quote\"","\\slash"),R88Projection.HEADER,R88Projection.blank());
        JSONObject body=new JSONObject(new String(R91ProjectionJson.rawPayload(4,rows),StandardCharsets.UTF_8));
        JSONArray v=body.getJSONArray("data").getJSONObject(0).getJSONArray("values");
        for(int j=0;j<9;j++){assertEquals(rows.get(0).get(j),v.getJSONArray(0).get(j));assertEquals("",v.getJSONArray(3).get(j));}
        try{R91ProjectionJson.rawPayload(2,rows);fail("truncated grid");}catch(IOException expected){}
        try{R91ProjectionJson.rawPayload(R88Projection.MAX_ROWS+1,rows);fail("oversized grid");}catch(IOException expected){}
    }
    @Test public void expansionOnlyAddsRowsToExactSheet()throws Exception{
        JSONObject req=new JSONObject(new String(R91ProjectionJson.expansion(4307,4551),StandardCharsets.UTF_8)).getJSONArray("requests").getJSONObject(0).getJSONObject("appendDimension");
        assertEquals(2088,req.getInt("sheetId"));assertEquals("ROWS",req.getString("dimension"));assertEquals(244,req.getInt("length"));
        try{R91ProjectionJson.expansion(4551,4307);fail("shrink");}catch(IOException expected){}
    }
}
