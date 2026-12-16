package com.hmoobgod.bfrevivedsync;

import android.util.JsonReader;
import android.util.JsonToken;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Bounded streaming decoder for literal ledger, roster and AI GridData.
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
        return parse(source,tracker,ranges,false,R89ReadBatch.HISTORY_GROUP,null);
    }
    static List<List<List<String>>> parseRoster(InputStream source,String tracker,List<R89ReadBatch.Range> ranges)throws IOException{
        return parse(source,tracker,ranges,true,R89ReadBatch.PROJECTION_GROUP,null);
    }
    /** The private decoder enforces the same hard decoded-byte and per-page caps. */
    static List<List<List<String>>> parseWideHistory(InputStream source,String tracker,List<R89ReadBatch.Range> ranges)throws IOException{
        return parse(bounded(source,R89ReadBatch.HISTORY_GROUP_BYTES),tracker,ranges,false,R89ReadBatch.WIDE_HISTORY_GROUP,new R209LiteralPool());
    }
    /** Same single-page parser and caller-owned response cap, with a fresh
     * bounded pool even when the private heap policy forbids grouping. */
    static List<List<List<String>>> parseSharedHistory(InputStream source,String tracker,List<R89ReadBatch.Range> ranges)throws IOException{
        require(ranges.size()==1);
        return parse(source,tracker,ranges,false,1,new R209LiteralPool());
    }
    private static List<List<List<String>>> parse(InputStream source,String tracker,List<R89ReadBatch.Range> ranges,boolean roster,int maxRanges,R209LiteralPool pool)throws IOException{
        require(!ranges.isEmpty()&&ranges.size()<=maxRanges);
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
                        in.beginArray();require(in.hasNext());grids=sheet(in,ranges.size(),maxRows,roster,pool);require(!in.hasNext());in.endArray();break;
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
    private static List<Grid> sheet(JsonReader in,int count,int maxRows,boolean roster,R209LiteralPool pool)throws IOException{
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
                    require(grids.size()<count);grids.add(grid(in,maxRows,roster,pool));
                }in.endArray();break;
            default:in.skipValue();
        }
        in.endObject();require((roster?R88Projection.TAB:SheetsSnapshot.TAB).equals(title)&&grids!=null&&grids.size()==count);
        if(roster)require(sheetId==R88Projection.ID);
        return grids;
    }
    private static Grid grid(JsonReader in,int maxRows,boolean roster,R209LiteralPool pool)throws IOException{
        return grid(in,maxRows,roster?R88Projection.WIDTH:12,roster,false,pool);
    }
    private static Grid grid(JsonReader in,int maxRows,int width,boolean annotated,boolean strict,R209LiteralPool pool)throws IOException{
        Grid grid=new Grid();Set<String> seen=new HashSet<>();in.beginObject();
        while(in.hasNext())switch(name(in,seen)){
            case "startRow":grid.start=strict?integerPosition(in):position(in);break;
            case "startColumn":grid.column=strict?integerPosition(in):position(in);break;
            case "rowData":
                grid.rows=new ArrayList<>();in.beginArray();while(in.hasNext()){
                    require(grid.rows.size()<maxRows);grid.rows.add(row(in,width,annotated,pool));
                }in.endArray();break;
            default:in.skipValue();
        }
        in.endObject();return grid;
    }
    private static List<String> row(JsonReader in,int width,boolean annotated,R209LiteralPool pool)throws IOException{
        List<String> row=new ArrayList<>(width);boolean seenValues=false;in.beginObject();
        while(in.hasNext()){
            if(!in.nextName().equals("values")){in.skipValue();continue;}
            require(!seenValues);seenValues=true;in.beginArray();while(in.hasNext()){
                require(row.size()<width);String value=cell(in,annotated);row.add(pool==null?value:pool.share(value));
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
    /** A contiguous proof-only response can be processed in row order without
     * keeping a page of literal strings. The caller commits the fork only after
     * this method returns, including the identity and END_DOCUMENT check. */
    static void parseHistoryProof(InputStream source,String tracker,R217HistoryScan.Page page)throws IOException{
        require(page.first>=1&&page.last>=page.first&&page.last<=PagedSheetRead.MAX_ROWS
            &&page.last-page.first+1<=R217HistoryScan.WIDE);
        try(JsonReader in=new JsonReader(new InputStreamReader(bounded(source,R89ReadBatch.HISTORY_GROUP_BYTES),StandardCharsets.UTF_8))){
            String identity=null,title=null;boolean sheet=false,block=false;
            Set<String> seen=new HashSet<>();in.beginObject();
            while(in.hasNext())switch(name(in,seen)){
                case "spreadsheetId":identity=string(in);break;
                case "sheets":
                    in.beginArray();require(in.hasNext());sheet=true;
                    Set<String> sheetKeys=new HashSet<>();in.beginObject();
                    while(in.hasNext())switch(name(in,sheetKeys)){
                        case "properties":
                            Set<String> props=new HashSet<>();in.beginObject();
                            while(in.hasNext()){if(name(in,props).equals("title"))title=string(in);else in.skipValue();}in.endObject();break;
                        case "data":
                            in.beginArray();require(in.hasNext());block=true;
                            int start=0,column=0;Set<String> keys=new HashSet<>();in.beginObject();
                            while(in.hasNext())switch(name(in,keys)){
                                case "startRow":start=position(in);break;
                                case "startColumn":column=position(in);break;
                                case "rowData":in.beginArray();while(in.hasNext())page.row(row(in,12,false,null));in.endArray();break;
                                default:in.skipValue();
                            }
                            in.endObject();page.position(start,column);require(!in.hasNext());in.endArray();break;
                        default:in.skipValue();
                    }
                    in.endObject();require(!in.hasNext());in.endArray();break;
                default:in.skipValue();
            }
            in.endObject();require(in.peek()==JsonToken.END_DOCUMENT&&tracker.equals(identity)&&sheet&&block&&SheetsSnapshot.TAB.equals(title));
        }catch(IllegalStateException|NumberFormatException e){throw new IOException("Invalid literal history response",e);}
    }
    static final class AiRange {
        final int sheet,start,count,width;
        AiRange(int sheet,int start,int count,int width){this.sheet=sheet;this.start=start;this.count=count;this.width=width;}
        long key(){return ((long)sheet<<32)|start;}
    }
    private static int integerPosition(JsonReader in)throws IOException{
        require(in.peek()==JsonToken.NUMBER);
        String token=in.nextString();require(token.matches("0|[1-9][0-9]{0,9}"));
        long value=Long.parseLong(token);require(value<=Integer.MAX_VALUE);return (int)value;
    }
    /** Same AI range identity and literal-cell checks as the object decoder.
     * Retain only compact rows; no response tree, string or byte buffer. */
    static List<List<List<String>>> parseAi(InputStream source,String tracker,List<AiRange> ranges)throws IOException{
        require(!ranges.isEmpty()&&ranges.size()<=AiStagePlan.VERIFY_CHUNKS);
        Map<Long,AiRange> pending=new HashMap<>();int maxRows=0,maxWidth=0,cells=0;
        for(AiRange r:ranges){
            require(r.sheet>=0&&r.start>=0&&r.count>0&&r.count<=AiStagePlan.MAX_ROWS&&r.width>0
                &&(long)r.count*r.width<=AiStagePlan.MAX_CELLS&&(long)r.start+r.count<=Integer.MAX_VALUE);
            require(pending.put(r.key(),r)==null);maxRows=Math.max(maxRows,r.count);maxWidth=Math.max(maxWidth,r.width);cells+=r.count*r.width;
        }
        require(cells<=AiStagePlan.VERIFY_CELLS);
        Map<Long,List<List<String>>> received=new HashMap<>();Set<Integer> ids=new HashSet<>();
        try(JsonReader in=new JsonReader(new InputStreamReader(source,StandardCharsets.UTF_8))){
            String identity=null;Set<String> seen=new HashSet<>();in.beginObject();
            while(in.hasNext())switch(name(in,seen)){
                case "spreadsheetId":identity=string(in);break;
                case "sheets":
                    in.beginArray();while(in.hasNext()){
                        require(ids.size()<ranges.size());int id=-1;List<Grid> blocks=null;Set<String> tabKeys=new HashSet<>();
                        in.beginObject();while(in.hasNext())switch(name(in,tabKeys)){
                            case "properties":
                                Set<String> props=new HashSet<>();in.beginObject();while(in.hasNext()){
                                    if(name(in,props).equals("sheetId"))id=integerPosition(in);else in.skipValue();
                                }in.endObject();break;
                            case "data":
                                blocks=new ArrayList<>();in.beginArray();while(in.hasNext()){
                                    require(blocks.size()<pending.size());blocks.add(grid(in,maxRows,maxWidth,true,true,null));
                                }in.endArray();break;
                            default:in.skipValue();
                        }in.endObject();require(id>=0&&ids.add(id)&&blocks!=null&&!blocks.isEmpty());
                        for(Grid block:blocks){
                            long key=((long)id<<32)|block.start;AiRange r=pending.remove(key);
                            require(r!=null&&block.column==0&&block.rows.size()<=r.count);
                            List<List<String>> padded=new ArrayList<>(r.count);
                            for(List<String> row:block.rows){require(row.size()<=r.width);while(row.size()<r.width)row.add("");padded.add(row);}
                            while(padded.size()<r.count)padded.add(Collections.nCopies(r.width,""));
                            received.put(key,padded);
                        }
                    }in.endArray();break;
                default:in.skipValue();
            }
            in.endObject();require(in.peek()==JsonToken.END_DOCUMENT&&tracker.equals(identity)&&pending.isEmpty());
            List<List<List<String>>> result=new ArrayList<>(ranges.size());for(AiRange r:ranges)result.add(received.get(r.key()));return result;
        }catch(IllegalStateException|NumberFormatException e){throw new IOException("Invalid literal AI response",e);}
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
