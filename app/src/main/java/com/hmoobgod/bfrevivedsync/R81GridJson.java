package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.*;
import org.json.*;

/** Map Sheets' bounded GridData userEnteredValue to exact RAW text rows. */
final class R81GridJson {
    static List<List<String>> parse(JSONObject result,String tracker,String cells)throws IOException{
        return parse(result,tracker,cells,false);
    }
    static List<List<String>> parse(JSONObject result,String tracker,String cells,boolean header)throws IOException{
        return parse(result,tracker,cells,header,false);
    }
    static List<List<String>> parse(JSONObject result,String tracker,String cells,boolean header,boolean history)throws IOException{
        R81RawReadback.Range range=new R81RawReadback.Range(cells,header,history);
        try{
            if(!tracker.equals(result.getString("spreadsheetId")))throw new IOException("Invalid raw tracker identity");
            JSONArray sheets=result.getJSONArray("sheets");
            if(sheets.length()!=1)throw new IOException("Invalid raw tracker identity");
            JSONObject sheet=sheets.getJSONObject(0);
            if(!SheetsSnapshot.TAB.equals(sheet.getJSONObject("properties").getString("title")))throw new IOException("Invalid raw tracker identity");
            JSONArray data=sheet.getJSONArray("data");
            if(data.length()!=1)throw new IOException("Invalid raw grid shape");
            JSONObject grid=data.getJSONObject(0);
            int start=grid.optInt("startRow",0),column=grid.optInt("startColumn",0);
            JSONArray rowData=grid.optJSONArray("rowData");
            List<List<String>> rows=new ArrayList<>();
            if(rowData!=null){
                if(rowData.length()>range.count())throw new IOException("Invalid raw grid shape");
                for(int i=0;i<rowData.length();i++){
                    JSONObject rd=rowData.getJSONObject(i);JSONArray values=rd.optJSONArray("values");
                    List<String> row=new ArrayList<>();
                    if(values!=null){
                        if(values.length()>12)throw new IOException("Invalid raw grid shape");
                        for(int j=0;j<values.length();j++){
                            JSONObject cell=values.getJSONObject(j);
                            if(!cell.has("userEnteredValue")){row.add("");continue;}
                            JSONObject v=cell.getJSONObject("userEnteredValue");
                            if(v.length()==0){row.add("");continue;}
                            if(v.length()!=1||!(v.opt("stringValue") instanceof String))throw new IOException("Unexpected nonliteral raw cell");
                            row.add((String)v.get("stringValue"));
                        }
                    }rows.add(row);
                }
            }
            return R81RawReadback.normalize(range,start,column,rows);
        }catch(JSONException e){throw new IOException("Invalid raw grid response",e);}
    }
}
