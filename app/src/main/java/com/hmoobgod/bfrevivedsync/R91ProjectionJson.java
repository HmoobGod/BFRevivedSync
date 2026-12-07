package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
/** Compact literal values, targeting an exact sheet ID rather than its title. */
final class R91ProjectionJson {
    static byte[] rawPayload(int capacity,List<List<String>> rows)throws IOException{
        if(capacity<rows.size()||capacity<3||capacity>R88Projection.MAX_ROWS)throw new IOException("projection capacity");
        try{
            JSONArray values=new JSONArray();
            for(int i=0;i<capacity;i++){
                List<String> row=i<rows.size()?rows.get(i):R88Projection.blank();
                if(row.size()!=R88Projection.WIDTH||row.contains(null))throw new IOException("projection shape");
                JSONArray data=new JSONArray();for(String cell:row)data.put(cell);values.put(data);
            }
            JSONObject grid=new JSONObject().put("sheetId",R88Projection.ID).put("startRowIndex",0).put("endRowIndex",capacity).put("startColumnIndex",0).put("endColumnIndex",R88Projection.WIDTH);
            JSONObject entry=new JSONObject().put("dataFilter",new JSONObject().put("gridRange",grid)).put("majorDimension","ROWS").put("values",values);
            byte[] body=new JSONObject().put("valueInputOption","RAW").put("includeValuesInResponse",false).put("data",new JSONArray().put(entry)).toString().getBytes(StandardCharsets.UTF_8);
            if(body.length>R88Projection.MAX_BYTES)throw new IOException("projection raw payload limit");
            return body;
        }catch(JSONException e){throw new IOException("projection raw payload",e);}
    }
    static byte[] expansion(int capacity,int needed)throws IOException{
        if(capacity<3||needed<=capacity||needed>R88Projection.MAX_ROWS)throw new IOException("projection capacity");
        try{
            JSONObject append=new JSONObject().put("sheetId",R88Projection.ID).put("dimension","ROWS").put("length",needed-capacity);
            return new JSONObject().put("requests",new JSONArray().put(new JSONObject().put("appendDimension",append))).toString().getBytes(StandardCharsets.UTF_8);
        }catch(JSONException e){throw new IOException("projection expansion payload",e);}
    }
}
