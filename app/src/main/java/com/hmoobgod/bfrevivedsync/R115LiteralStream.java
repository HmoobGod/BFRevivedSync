package com.hmoobgod.bfrevivedsync;

import android.util.JsonReader;
import android.util.JsonToken;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Bounded streaming decoder for literal ledger and roster GridData.
 * Retain compact page rows, not the per-cell JSON object tree or response string.
 * Never admit a page until its entire envelope and positions have been checked. */
final class R115LiteralStream {
    private static void require(boolean ok)throws IOException {
        if(!ok)throw new IOException("Invalid literal grid response");
    }
    private static String string(JsonReader in)throws IOException{
        require(in.peek()==JsonToken.STRING);return in.nextString();
    }
    private static int position(JsonReader in)throws IOException{
        require(in.peek()==JsonToken.NUMBER);
        double value=in.nextDouble();
        require(value>=0&&value<=Integer.MAX_VALUE&&value==(int)value);return (int)value;
    }
    private static String name(JsonReader in,Set<String> seen)throws IOException{
        String key=in.nextName();require(seen.add(key));return key;
    }
    private static final class Grid {
        int start,column;
        List<List<String>> rows=Collections.emptyList();
    }
    static List<List<List<String>>> parse(InputStream source,String tracker,List<R89ReadBatch.Range> ranges)throws IOException{
        return parse(source,tracker,ranges,false);
    }
    static List<List<List<String>>> parseRoster(InputStream source,String tracker,List<R89ReadBatch.Range> ranges)throws IOException{
        return parse(source,tracker,ranges,true);
    }
    private static List<List<List<String>>> parse(InputStream source,String tracker,List<R89ReadBatch.Range> ranges,boolean roster)throws IOException{
        require(!ranges.isEmpty()&&ranges.size()<=(roster?R89ReadBatch.PROJECTION_GROUP:R89ReadBatch.HISTORY_GROUP));
        int maxRows=0;
        for(R89ReadBatch.Range range:ranges){
            if(roster)require(range.last<=R88Projection.MAX_ROWS&&range.size()<=R88Projection.PAGE);
            else new R81RawReadback.Range("A"+range.first+":L"+range.last,false,true);
            maxRows=Math.max(maxRows,range.size());
        }
        try(JsonReader in=new JsonReader(new InputStreamReader(source,StandardCharsets.UTF_8))){
            String identity=null;List<Grid> grids=null;
            Set<String> seen=new HashSet<>();in.beginObject();
            while(in.hasNext()){
                switch(name(in,seen)){
                    case "spreadsheetId":identity=string(in);break;
                    case "sheets":
                        in.beginArray();require(in.hasNext());grids=sheet(in,ranges.size(),maxRows,roster);require(!in.hasNext());in.endArray();break;
                    default:in.skipValue();
                }
            }
            in.endObject();require(in.peek()==JsonToken.END_DOCUMENT);
            require(tracker.equals(identity)&&grids!=null&&grids.size()==ranges.size());
            Map<Integer,Grid> starts=new HashMap<>();
            for(Grid grid:grids)require(starts.put(grid.start,grid)==null);
            List<List<List<String>>> result=new ArrayList<>();
            for(R89ReadBatch.Range range:ranges){
                Grid grid=starts.remove(range.first-1);require(grid!=null);
                if(roster){
                    require(grid.column==0&&grid.rows.size()<=range.size());
                    List<List<String>> padded=new ArrayList<>(range.size());
                    for(List<String> row:grid.rows){
                        while(row.size()<R88Projection.WIDTH)row.add("");
                        padded.add(row);
                    }
                    while(padded.size()<range.size())padded.add(R88Projection.blank());
                    result.add(padded);
                }else result.add(R81RawReadback.normalize(new R81RawReadback.Range("A"+range.first+":L"+range.last,false,true),grid.start,grid.column,grid.rows));
            }
            return result;
        }catch(IllegalStateException|NumberFormatException e){throw new IOException("Invalid literal grid response",e);}
    }
    private static List<Grid> sheet(JsonReader in,int count,int maxRows,boolean roster)throws IOException{
        String title=null;int sheetId=-1;List<Grid> grids=null;Set<String> seen=new HashSet<>();in.beginObject();
        while(in.hasNext())switch(name(in,seen)){
            case "properties":
                Set<String> props=new HashSet<>();in.beginObject();while(in.hasNext()){
                    String key=name(in,props);
                    if(key.equals("title"))title=string(in);
                    else if(roster&&key.equals("sheetId"))sheetId=position(in);
                    else in.skipValue();
                }in.endObject();break;
            case "data":
                grids=new ArrayList<>();in.beginArray();while(in.hasNext()){
                    require(grids.size()<count);grids.add(grid(in,maxRows,roster));
                }in.endArray();break;
            default:in.skipValue();
        }
        in.endObject();require((roster?R88Projection.TAB:SheetsSnapshot.TAB).equals(title)&&grids!=null&&grids.size()==count);
        if(roster)require(sheetId==R88Projection.ID);
        return grids;
    }
    private static Grid grid(JsonReader in,int maxRows,boolean roster)throws IOException{
        Grid grid=new Grid();Set<String> seen=new HashSet<>();in.beginObject();
        while(in.hasNext())switch(name(in,seen)){
            case "startRow":grid.start=position(in);break;
            case "startColumn":grid.column=position(in);break;
            case "rowData":
                grid.rows=new ArrayList<>();in.beginArray();while(in.hasNext()){
                    require(grid.rows.size()<maxRows);grid.rows.add(row(in,roster));
                }in.endArray();break;
            default:in.skipValue();
        }
        in.endObject();return grid;
    }
    private static List<String> row(JsonReader in,boolean roster)throws IOException{
        int width=roster?R88Projection.WIDTH:12;
        List<String> row=new ArrayList<>(width);boolean seenValues=false;in.beginObject();
        while(in.hasNext()){
            if(!in.nextName().equals("values")){in.skipValue();continue;}
            require(!seenValues);seenValues=true;in.beginArray();while(in.hasNext()){
                require(row.size()<width);row.add(cell(in,roster));
            }in.endArray();
        }
        in.endObject();return row;
    }
    private static String cell(JsonReader in,boolean roster)throws IOException{
        String value="";boolean seenValue=false;in.beginObject();while(in.hasNext()){
            String key=in.nextName();
            // Presence of either annotation is forbidden on a managed roster.
            if(roster)require(!key.equals("note")&&!key.equals("dataValidation"));
            if(!key.equals("userEnteredValue")){in.skipValue();continue;}
            require(!seenValue);seenValue=true;in.beginObject();
            if(in.hasNext()){require(in.nextName().equals("stringValue"));value=string(in);require(!in.hasNext());}
            in.endObject();
        }in.endObject();return value;
    }
    /** Limit decompressed bytes, including whitespace/trailing data, as before. */
    static InputStream bounded(InputStream source,int limit){
        return new FilterInputStream(source){
            int remaining=limit;
            @Override public int read()throws IOException{
                int value=in.read();if(value!=-1&&remaining--<=0)throw new PagedSheetRead.TooLarge();return value;
            }
            @Override public int read(byte[] b,int off,int len)throws IOException{
                if(len==0)return 0;
                int n=in.read(b,off,Math.min(len,remaining+1));
                if(n>remaining)throw new PagedSheetRead.TooLarge();if(n>0)remaining-=n;return n;
            }
        };
    }
}
