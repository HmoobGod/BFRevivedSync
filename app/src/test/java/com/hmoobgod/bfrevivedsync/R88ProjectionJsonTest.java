package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class R88ProjectionJsonTest {
    static final String TRACKER="synthetic-tracker";
    static JSONObject fixture(JSONObject cell)throws JSONException{
        return new JSONObject().put("spreadsheetId",TRACKER).put("sheets",new JSONArray().put(
            new JSONObject().put("properties",new JSONObject().put("sheetId",R88Projection.ID).put("title",R88Projection.TAB))
            .put("data",new JSONArray().put(new JSONObject().put("startRow",9).put("rowData",new JSONArray().put(new JSONObject().put("values",new JSONArray().put(cell))))))));
    }
    static void rejects(JSONObject f)throws Exception{try{R88ProjectionJson.parse(f,TRACKER,10,12);fail("accepted unsafe cell");}catch(IOException expected){}}
    @Test public void rawLiteralAndBlankPadding()throws Exception{
        List<List<String>> rows=R88ProjectionJson.parse(fixture(new JSONObject().put("userEnteredValue",new JSONObject().put("stringValue","=literal"))),TRACKER,10,12);
        assertEquals(3,rows.size());assertEquals("=literal",rows.get(0).get(0));assertEquals(R88Projection.blank(),rows.get(2));
    }
    @Test public void rejectManualData()throws Exception{
        rejects(fixture(new JSONObject().put("note","manual")));rejects(fixture(new JSONObject().put("dataValidation",new JSONObject())));
        rejects(fixture(new JSONObject().put("userEnteredValue",new JSONObject().put("formulaValue","=1"))));
        rejects(fixture(new JSONObject().put("userEnteredValue",new JSONObject().put("numberValue",1))));
    }
    @Test public void atomicCreationAndReplacement()throws Exception{
        List<List<String>> rows=Arrays.asList(R88Projection.blank(),R88Projection.HEADER,R88Projection.blank());
        JSONObject created=new JSONObject(new String(R88ProjectionJson.payload(-1,rows),StandardCharsets.UTF_8));
        JSONArray req=created.getJSONArray("requests");assertEquals(2,req.length());assertTrue(req.getJSONObject(0).has("addSheet"));
        JSONObject update=req.getJSONObject(1).getJSONObject("updateCells");assertEquals("userEnteredValue",update.getString("fields"));
        assertEquals(R88Projection.ID,update.getJSONObject("range").getInt("sheetId"));
        JSONArray replaced=new JSONObject(new String(R88ProjectionJson.payload(5,rows),StandardCharsets.UTF_8)).getJSONArray("requests");
        assertEquals(1,replaced.length());assertEquals(5,replaced.getJSONObject(0).getJSONObject("updateCells").getJSONObject("range").getInt("endRowIndex"));
    }
    @Test public void realisticLargePayloadBounded()throws Exception{
        String scope="bulk-"+String.join("",Collections.nCopies(64,"a"));
        Map<String,Map<String,String>> units=new TreeMap<>();List<String> ids=new ArrayList<>();
        for(int i=1;i<=4250;i++){String id=Integer.toString(100000000+i);Map<String,String> f=new TreeMap<>();
            f.put("unit_id","810688");f.put("name","Synthetic Great of Magic");f.put("rarity","8");f.put("element","Light");f.put("level","150");f.put("type","Anima");f.put("omni_boost","3");units.put(id,f);if(i<=3632)ids.add(id);}
        List<List<String>> rows=R88Projection.make(new R86Membership(scope,100,ids),units);
        byte[] payload=R88ProjectionJson.payload(-1,rows);
        assertTrue(payload.length<R88Projection.MAX_BYTES);assertEquals(4252,rows.size());
    }
}
