package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

/** Synthetic fixture modeled on the live CellData shape; no account data. */
public class R81GridJsonTest {
    static final String TRACKER="synthetic-tracker-id", RANGE="A85900:L85902";
    static JSONObject fixture()throws JSONException{
        JSONArray rows=new JSONArray();
        for(int i=0;i<3;i++){
            JSONArray cells=new JSONArray();
            for(int j=0;j<12;j++){
                JSONObject c=new JSONObject();
                if(j==0||j==11)c.put("userEnteredValue",new JSONObject().put("stringValue","row-"+i+"-"+j));
                if(i==2&&j==8)c.put("userEnteredValue",new JSONObject().put("stringValue","63"));
                cells.put(c);
            }
            rows.put(new JSONObject().put("values",cells));
        }
        JSONObject grid=new JSONObject().put("startRow",85899).put("rowData",rows);
        JSONObject sheet=new JSONObject().put("properties",new JSONObject().put("title",SheetsSnapshot.TAB))
            .put("data",new JSONArray().put(grid));
        return new JSONObject().put("spreadsheetId",TRACKER).put("sheets",new JSONArray().put(sheet));
    }
    static JSONObject grid(JSONObject fixture)throws JSONException{return fixture.getJSONArray("sheets").getJSONObject(0).getJSONArray("data").getJSONObject(0);}
    static JSONObject cell(JSONObject fixture,int r,int c)throws JSONException{return grid(fixture).getJSONArray("rowData").getJSONObject(r).getJSONArray("values").getJSONObject(c);}
    static void rejects(JSONObject data)throws Exception {
        try{R81GridJson.parse(data,TRACKER,RANGE);fail("Expected rejection");}
        catch(IOException expected){}
    }
    @Test public void literalAndOmittedBlanks()throws Exception{
        List<List<String>> rows=R81GridJson.parse(fixture(),TRACKER,RANGE);
        assertEquals(3,rows.size());assertEquals(12,rows.get(0).size());
        assertEquals("",rows.get(0).get(5));assertEquals("63",rows.get(2).get(8));
        assertEquals("row-2-11",rows.get(2).get(11));
    }
    @Test public void incorrectTrackerRejected()throws Exception{rejects(fixture().put("spreadsheetId","wrong"));}
    @Test public void wrongOffsetRejected()throws Exception{JSONObject f=fixture();grid(f).put("startRow",85900);rejects(f);}
    @Test public void wrongColumnRejected()throws Exception{JSONObject f=fixture();grid(f).put("startColumn",1);rejects(f);}
    @Test public void formulaCannotPassAsLiteral()throws Exception{
        JSONObject f=fixture();cell(f,2,8).put("userEnteredValue",new JSONObject().put("formulaValue","=63"));rejects(f);
    }
    @Test public void numericCannotPassAsString()throws Exception{
        JSONObject f=fixture();cell(f,2,8).put("userEnteredValue",new JSONObject().put("numberValue",63));rejects(f);
    }
    @Test public void truncatedGridNotComplete()throws Exception{
        JSONObject f=fixture();grid(f).getJSONArray("rowData").remove(2);
        assertEquals(2,R81GridJson.parse(f,TRACKER,RANGE).size());
    }
}
