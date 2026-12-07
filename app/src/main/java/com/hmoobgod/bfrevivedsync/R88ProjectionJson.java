package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Separate bounded native literal grid parser and atomic batchUpdate builder. */
final class R88ProjectionJson {
    static int capacity(JSONObject response,String tracker)throws IOException,JSONException{
        if(!tracker.equals(response.getString("spreadsheetId")))throw new IOException("projection tracker");
        JSONArray sheets=response.getJSONArray("sheets");int capacity=-1;
        for(int i=0;i<sheets.length();i++){
            JSONObject p=sheets.getJSONObject(i).getJSONObject("properties");
            boolean id=p.getInt("sheetId")==R88Projection.ID,title=R88Projection.TAB.equals(p.getString("title"));
            if(!id&&!title)continue;
            if(!id||!title||capacity!=-1||!"GRID".equals(p.getString("sheetType")))throw new IOException("projection ownership");
            JSONObject grid=p.getJSONObject("gridProperties");
            if(grid.getInt("columnCount")!=R88Projection.WIDTH)throw new IOException("projection width");
            capacity=grid.getInt("rowCount");if(capacity<3||capacity>R88Projection.MAX_ROWS)throw new IOException("projection capacity");
        }return capacity;
    }
    static List<List<String>> parse(JSONObject result,String tracker,int first,int last)throws IOException,JSONException{
        if(first<1||last<first||last>R88Projection.MAX_ROWS||last-first+1>R88Projection.PAGE||!tracker.equals(result.getString("spreadsheetId")))throw new IOException("projection raw range");
        JSONArray sheets=result.getJSONArray("sheets");if(sheets.length()!=1)throw new IOException("projection raw identity");
        JSONObject sheet=sheets.getJSONObject(0),p=sheet.getJSONObject("properties");
        if(p.getInt("sheetId")!=R88Projection.ID||!R88Projection.TAB.equals(p.getString("title")))throw new IOException("projection raw identity");
        JSONArray data=sheet.getJSONArray("data");if(data.length()!=1)throw new IOException("projection raw shape");
        JSONObject grid=data.getJSONObject(0);
        if(grid.optInt("startRow",0)!=first-1||grid.optInt("startColumn",0)!=0)throw new IOException("projection raw origin");
        JSONArray rd=grid.optJSONArray("rowData");int n=last-first+1;
        if(rd!=null&&rd.length()>n)throw new IOException("projection raw shape");
        List<List<String>> rows=new ArrayList<>();
        for(int i=0;i<n;i++){
            JSONArray v=rd!=null&&i<rd.length()?rd.getJSONObject(i).optJSONArray("values"):null;
            if(v!=null&&v.length()>R88Projection.WIDTH)throw new IOException("projection raw width");
            List<String> row=new ArrayList<>();
            for(int j=0;j<R88Projection.WIDTH;j++){
                JSONObject c=v!=null&&j<v.length()?v.getJSONObject(j):null;
                if(c!=null&&(c.has("note")||c.has("dataValidation")))throw new IOException("projection manual data");
                JSONObject value=c==null?null:c.optJSONObject("userEnteredValue");
                if(c!=null&&c.has("userEnteredValue")&&value==null)throw new IOException("projection literal");
                if(value==null||value.length()==0)row.add("");
                else if(value.length()==1&&value.opt("stringValue") instanceof String)row.add(value.getString("stringValue"));
                else throw new IOException("projection literal");
            }rows.add(row);
        }return rows;
    }
    static List<List<List<String>>> parsePages(JSONObject result,String tracker,List<R89ReadBatch.Range> ranges)throws IOException,JSONException{
        if(ranges.isEmpty()||ranges.size()>R89ReadBatch.PROJECTION_GROUP||!tracker.equals(result.getString("spreadsheetId")))throw new IOException("projection group identity");
        JSONArray sheets=result.getJSONArray("sheets");if(sheets.length()!=1)throw new IOException("projection group identity");
        JSONObject sheet=sheets.getJSONObject(0);JSONArray data=sheet.getJSONArray("data");
        if(data.length()!=ranges.size())throw new IOException("projection group shape");
        Map<Integer,JSONObject> byStart=new HashMap<>();
        for(int i=0;i<data.length();i++){
            JSONObject grid=data.getJSONObject(i);
            if(byStart.put(grid.optInt("startRow",0),grid)!=null)throw new IOException("projection duplicate range");
        }
        List<List<List<String>>> pages=new ArrayList<>();
        for(R89ReadBatch.Range range:ranges){
            JSONObject grid=byStart.remove(range.first-1);
            if(grid==null)throw new IOException("projection missing range");
            JSONObject single=new JSONObject().put("spreadsheetId",tracker).put("sheets",new JSONArray().put(
                new JSONObject().put("properties",sheet.getJSONObject("properties")).put("data",new JSONArray().put(grid))));
            pages.add(parse(single,tracker,range.first,range.last));
        }
        return pages;
    }
    /** One atomic update of changed contiguous spans, with bounded full fallback. */
    static byte[] deltaPayload(int capacity,List<List<String>> prior,List<List<String>> rows)throws IOException{
        if(capacity<0||prior==null)return payload(capacity,rows);
        try{
            int end=Math.max(capacity,rows.size());
            if(end>R88Projection.MAX_ROWS||prior.size()>capacity)throw new IOException("projection capacity");
            JSONArray requests=new JSONArray();
            if(end>capacity)requests.put(new JSONObject().put("appendDimension",new JSONObject().put("sheetId",R88Projection.ID).put("dimension","ROWS").put("length",end-capacity)));
            List<R90ProjectionDelta.Span> spans=R90ProjectionDelta.spans(prior,rows);
            if(spans.size()>128)return payload(capacity,rows);
            for(R90ProjectionDelta.Span span:spans){
                JSONArray data=new JSONArray();
                for(int i=span.first;i<span.end;i++){
                    List<String> row=i<rows.size()?rows.get(i):R88Projection.blank();
                    JSONArray cells=new JSONArray();
                    for(int j=span.left;j<span.right;j++){
                        String v=row.get(j);cells.put(v.isEmpty()?new JSONObject():new JSONObject().put("userEnteredValue",new JSONObject().put("stringValue",v)));
                    }
                    data.put(new JSONObject().put("values",cells));
                }
                JSONObject range=new JSONObject().put("sheetId",R88Projection.ID).put("startRowIndex",span.first).put("endRowIndex",span.end).put("startColumnIndex",span.left).put("endColumnIndex",span.right);
                requests.put(new JSONObject().put("updateCells",new JSONObject().put("range",range).put("rows",data).put("fields","userEnteredValue")));
            }
            byte[] delta=new JSONObject().put("requests",requests).toString().getBytes(StandardCharsets.UTF_8);
            if(delta.length>R88Projection.MAX_BYTES)return payload(capacity,rows);
            if(R90ProjectionDelta.cells(spans)>Math.max(prior.size(),rows.size())*R88Projection.WIDTH*3/4){
                byte[] full=payload(capacity,rows);return delta.length<full.length?delta:full;
            }
            return delta;
        }catch(JSONException e){throw new IOException("projection delta payload",e);}
    }
    static byte[] payload(int capacity,List<List<String>> rows)throws IOException{
        try{
            int end=Math.max(capacity,rows.size());
            if(end>R88Projection.MAX_ROWS||rows.size()<3||capacity<-1||capacity==0)throw new IOException("projection capacity");
            JSONArray requests=new JSONArray();
            if(capacity==-1)requests.put(new JSONObject().put("addSheet",new JSONObject().put("properties",new JSONObject().put("sheetId",R88Projection.ID).put("title",R88Projection.TAB).put("gridProperties",new JSONObject().put("rowCount",end).put("columnCount",R88Projection.WIDTH).put("frozenRowCount",2)))));
            else if(end>capacity)requests.put(new JSONObject().put("appendDimension",new JSONObject().put("sheetId",R88Projection.ID).put("dimension","ROWS").put("length",end-capacity)));
            JSONArray data=new JSONArray();
            for(List<String> row:rows){
                if(row.size()!=R88Projection.WIDTH)throw new IOException("projection width");
                JSONArray cells=new JSONArray();for(String value:row)cells.put(value.isEmpty()?new JSONObject():new JSONObject().put("userEnteredValue",new JSONObject().put("stringValue",value)));
                data.put(new JSONObject().put("values",cells));
            }
            // Range intentionally includes old tail: unspecified cells clear only
            // userEnteredValue, never formatting, notes or other sheets.
            JSONObject range=new JSONObject().put("sheetId",R88Projection.ID).put("startRowIndex",0).put("endRowIndex",end).put("startColumnIndex",0).put("endColumnIndex",R88Projection.WIDTH);
            requests.put(new JSONObject().put("updateCells",new JSONObject().put("range",range).put("rows",data).put("fields","userEnteredValue")));
            byte[] body=new JSONObject().put("requests",requests).toString().getBytes(StandardCharsets.UTF_8);
            if(body.length>R88Projection.MAX_BYTES)throw new IOException("projection payload limit");
            return body;
        }catch(JSONException e){throw new IOException("projection payload",e);}
    }
}
