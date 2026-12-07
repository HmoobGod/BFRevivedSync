package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.*;
/** Preserve the fast values endpoint for normal history scans. On timeout use
 * bounded literal GridData ranges; never skip empty segments or retry writes. */
final class R85HistoryRead {
    static final int VALUE_TIMEOUT=20000, RAW_TIMEOUT=15000, RAW_PAGE=5000;
    static List<List<String>> read(int start,int end,PagedSheetRead.Reader values,PagedSheetRead.Reader raw)throws IOException{
        if(start<1||end<start||end>PagedSheetRead.MAX_ROWS||end-start+1>R80BulkIndex.PAGE)throw new IOException("Invalid managed grid row count");
        try{return values.read(start,end);}
        catch(SocketTimeoutException timeout){
            List<List<String>> out=new ArrayList<>();
            boolean gap=false;
            for(int a=start;a<=end;a+=RAW_PAGE){
                int b=Math.min(end,a+RAW_PAGE-1);
                List<List<String>> rows;
                try{rows=raw.read(a,b);}
                catch(SocketTimeoutException failed){throw new IOException("Raw history fallback timed out",failed);}
                if(rows==null||rows.size()>b-a+1)throw new IOException("Invalid range response");
                for(List<String> row:rows){
                    if(row==null)throw new IOException("Invalid row");
                    boolean empty=true;
                    for(String cell:row){if(cell==null)throw new IOException("Invalid null cell");if(!cell.isEmpty())empty=false;}
                    if(!empty&&gap)throw new IOException("Unexpected managed row shape or gap");
                    if(empty)gap=true;
                    if(!gap)out.add(row);
                }
                if(rows.size()<b-a+1)gap=true;
            }
            return out;
        }
    }
}
