package com.hmoobgod.bfrevivedsync;

import android.util.JsonReader;
import android.util.JsonToken;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Bounded streaming decoder for the same literal ledger GridData as R81GridJson.
 * Retain compact page rows, not the per-cell JSON object tree or response string.
 * Never admit a page until its entire envelope and positions have been checked. */
final class R115LiteralStream {
    private static void require(boolean ok)throws IOException {
        if(!ok)throw new IOException("Invalid literal history response");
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
        require(!ranges.isEmpty()&&ranges.size()<=R89ReadBatch.HISTORY_GROUP);
        int maxRows=0;
        for(R89ReadBatch.Range range:ranges){
            new R81RawReadback.Range("A"+range.first+":L"+range.last,false,true);
            maxRows=Math.max(maxRows,range.size());
        }
        try(JsonReader in=new JsonReader(new InputStreamReader(source,StandardCharsets.UTF_8))){
            String identity=null;List<Grid> grids=null;
            Set<String> seen=new HashSet<>();in.beginObject();
            while(in.hasNext()){
                switch(name(in,seen)){
                    case "spreadsheetId":identity=string(in);break;
                    case "sheets":
                        in.beginArray();require(in.hasNext());grids=sheet(in,ranges.size(),maxRows);require(!in.hasNext());in.endArray();break;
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
                result.add(R81RawReadback.normalize(new R81RawReadback.Range("A"+range.first+":L"+range.last,false,true),grid.start,grid.column,grid.rows));
            }
            return result;
        }catch(IllegalStateException|NumberFormatException e){throw new IOException("Invalid literal history response",e);}
    }
    private static List<Grid> sheet(JsonReader in,int count,int maxRows)throws IOException{
        String title=null;List<Grid> grids=null;Set<String> seen=new HashSet<>();in.beginObject();
        while(in.hasNext())switch(name(in,seen)){
            case "properties":
                Set<String> props=new HashSet<>();in.beginObject();while(in.hasNext()){
                    if(name(in,props).equals("title"))title=string(in);else in.skipValue();
                }in.endObject();break;
            case "data":
                grids=new ArrayList<>();in.beginArray();while(in.hasNext()){
                    require(grids.size()<count);grids.add(grid(in,maxRows));
                }in.endArray();break;
            default:in.skipValue();
        }
        in.endObject();require(SheetsSnapshot.TAB.equals(title)&&grids!=null&&grids.size()==count);return grids;
    }
    private static Grid grid(JsonReader in,int maxRows)throws IOException{
        Grid grid=new Grid();Set<String> seen=new HashSet<>();in.beginObject();
        while(in.hasNext())switch(name(in,seen)){
            case "startRow":grid.start=position(in);break;
            case "startColumn":grid.column=position(in);break;
            case "rowData":
                grid.rows=new ArrayList<>();in.beginArray();while(in.hasNext()){
                    require(grid.rows.size()<maxRows);grid.rows.add(row(in));
                }in.endArray();break;
            default:in.skipValue();
        }
        in.endObject();return grid;
    }
    private static List<String> row(JsonReader in)throws IOException{
        List<String> row=new ArrayList<>(12);boolean seenValues=false;in.beginObject();
        while(in.hasNext()){
            if(!in.nextName().equals("values")){in.skipValue();continue;}
            require(!seenValues);seenValues=true;in.beginArray();while(in.hasNext()){
                require(row.size()<12);row.add(cell(in));
            }in.endArray();
        }
        in.endObject();return row;
    }
    private static String cell(JsonReader in)throws IOException{
        String value="";boolean seenValue=false;in.beginObject();while(in.hasNext()){
            if(!in.nextName().equals("userEnteredValue")){in.skipValue();continue;}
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
