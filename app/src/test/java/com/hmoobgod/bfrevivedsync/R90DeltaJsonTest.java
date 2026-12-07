package com.hmoobgod.bfrevivedsync;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class R90DeltaJsonTest {
    @Test public void patchRoundTrip()throws Exception{
        List<List<String>> old=new ArrayList<>();
        for(int i=0;i<4307;i++)old.add(new ArrayList<>(Arrays.asList("id"+i,"2","name","8","Light","1","Anima","0","current")));
        List<List<String>> next=new ArrayList<>();for(List<String> r:old)next.add(new ArrayList<>(r));
        next.get(5).set(5,"150");next.get(6).set(5,"150");next.get(6).set(7,"3");next.remove(next.size()-1);
        byte[] body=R88ProjectionJson.deltaPayload(old.size(),old,next);
        assertTrue(body.length<R88ProjectionJson.payload(old.size(),next).length/100);
        JSONArray req=new JSONObject(new String(body,StandardCharsets.UTF_8)).getJSONArray("requests");
        for(int i=0;i<req.length();i++){
            JSONObject update=req.getJSONObject(i).getJSONObject("updateCells"),range=update.getJSONObject("range");
            assertEquals("userEnteredValue",update.getString("fields"));assertEquals(R88Projection.ID,range.getInt("sheetId"));
            JSONArray data=update.getJSONArray("rows");
            for(int a=range.getInt("startRowIndex");a<range.getInt("endRowIndex");a++){
                JSONArray cells=data.getJSONObject(a-range.getInt("startRowIndex")).getJSONArray("values");
                for(int b=range.getInt("startColumnIndex");b<range.getInt("endColumnIndex");b++){
                    JSONObject value=cells.getJSONObject(b-range.getInt("startColumnIndex")).optJSONObject("userEnteredValue");
                    old.get(a).set(b,value==null?"":value.getString("stringValue"));
                }
            }
        }
        assertEquals(next,old.subList(0,next.size()));assertEquals(R88Projection.blank(),old.get(old.size()-1));
    }
}
