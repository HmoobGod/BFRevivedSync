package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class R89ProjectionGroupJsonTest {
    static JSONObject grid(int start,String value)throws Exception{
        return new JSONObject().put("startRow",start).put("rowData",new JSONArray().put(new JSONObject().put("values",new JSONArray().put(new JSONObject().put("userEnteredValue",new JSONObject().put("stringValue",value))))));
    }
    static JSONObject result(JSONObject... data)throws Exception{
        JSONArray grids=new JSONArray();for(JSONObject g:data)grids.put(g);
        JSONObject sheet=new JSONObject().put("properties",new JSONObject().put("sheetId",R88Projection.ID).put("title",R88Projection.TAB)).put("data",grids);
        return new JSONObject().put("spreadsheetId","tracker").put("sheets",new JSONArray().put(sheet));
    }
    static List<R89ReadBatch.Range> ranges(){return R89ReadBatch.ranges(1,2000,1000,5);}
    static void reject(JSONObject value)throws Exception{
        try{R88ProjectionJson.parsePages(value,"tracker",ranges());fail("unsafe group accepted");}catch(IOException expected){}
    }
    @Test public void reorderByExactOrigin()throws Exception{
        List<List<List<String>>> pages=R88ProjectionJson.parsePages(result(grid(1000,"B"),grid(0,"A")),"tracker",ranges());
        assertEquals(2,pages.size());assertEquals("A",pages.get(0).get(0).get(0));assertEquals("B",pages.get(1).get(0).get(0));assertEquals(1000,pages.get(0).size());
    }
    @Test public void refuseMissingDuplicateAndManualCells()throws Exception{
        reject(result(grid(0,"A")));reject(result(grid(0,"A"),grid(0,"B")));reject(result(grid(0,"A"),grid(1001,"B")));
        JSONObject manual=grid(1000,"B");manual.getJSONArray("rowData").getJSONObject(0).getJSONArray("values").getJSONObject(0).put("note","manual");
        reject(result(grid(0,"A"),manual));
    }
}
