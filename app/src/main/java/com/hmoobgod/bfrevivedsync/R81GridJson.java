package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.*;
import org.json.*;

/** Map Sheets' bounded GridData userEnteredValue to exact RAW text rows. */
final class R81GridJson {
    private static int position(JSONObject grid,String key)throws IOException{
        if(!grid.has(key))return 0;
        Object value=grid.opt(key);
        if(!(value instanceof Number))throw new IOException("Invalid raw grid position");
        double n=((Number)value).doubleValue();
        if(n<0||n>Integer.MAX_VALUE||n!=(int)n)throw new IOException("Invalid raw grid position");
        return (int)n;
    }
    /** Group at most two existing raw pages, retaining literal and positional checks. */
    static List<List<List<String>>> parsePages(JSONObject result,String tracker,List<R89ReadBatch.Range> ranges)throws IOException{
        try{
            if(ranges.isEmpty()||ranges.size()>R89ReadBatch.HISTORY_GROUP||!tracker.equals(result.getString("spreadsheetId")))throw new IOException("Invalid raw grouped identity");
            JSONArray sheets=result.getJSONArray("sheets");
            if(sheets.length()!=1)throw new IOException("Invalid raw grouped identity");
            JSONObject sheet=sheets.getJSONObject(0),properties=sheet.getJSONObject("properties");
            if(!SheetsSnapshot.TAB.equals(properties.getString("title")))throw new IOException("Invalid raw grouped identity");
            JSONArray data=sheet.getJSONArray("data");
            if(data.length()!=ranges.size())throw new IOException("Invalid raw grouped shape");
            Map<Integer,JSONObject> byStart=new HashMap<>();
            for(int i=0;i<data.length();i++){
                JSONObject grid=data.getJSONObject(i);
                if(byStart.put(position(grid,"startRow"),grid)!=null)throw new IOException("Invalid raw duplicate range");
            }
            List<List<List<String>>> pages=new ArrayList<>();
            for(R89ReadBatch.Range r:ranges){
                JSONObject grid=byStart.remove(r.first-1);
                if(grid==null)throw new IOException("Invalid raw missing range");
                JSONObject single=new JSONObject().put("spreadsheetId",tracker).put("sheets",new JSONArray().put(
                    new JSONObject().put("properties",properties).put("data",new JSONArray().put(grid))));
                pages.add(parse(single,tracker,"A"+r.first+":L"+r.last,false,true));
            }
            return pages;
        }catch(JSONException e){throw new IOException("Invalid raw grouped response",e);}
    }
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
            int start=position(grid,"startRow"),column=position(grid,"startColumn");
            JSONArray rowData=grid.optJSONArray("rowData");
            if(grid.has("rowData")&&rowData==null)throw new IOException("Invalid raw grid shape");
            List<List<String>> rows=new ArrayList<>();
            if(rowData!=null){
                if(rowData.length()>range.count())throw new IOException("Invalid raw grid shape");
                for(int i=0;i<rowData.length();i++){
                    JSONObject rd=rowData.getJSONObject(i);JSONArray values=rd.optJSONArray("values");
                    if(rd.has("values")&&values==null)throw new IOException("Invalid raw grid shape");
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
