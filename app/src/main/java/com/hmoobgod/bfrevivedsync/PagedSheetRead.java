package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;

/** Read-only scan of the machine-owned tab, retaining only the requested snapshot rows.
 * The API trims trailing empty rows in each range. Scan the full reported grid, not just
 * the first empty page, so gaps or duplicate snapshots cannot silently hide data. */
public final class PagedSheetRead {
    static final int PAGE=5000;
    static final int MAX_ROWS=10000000/12;
    public static final class TooLarge extends IOException {
        public TooLarge(){super("Sheets range response exceeds byte limit");}
    }
    public interface Reader { List<List<String>> read(int start,int end)throws IOException; }
    private final Set<String> ids;
    private final Reader reader;
    private final List<List<String>> result=new ArrayList<>();
    private boolean gap;
    private PagedSheetRead(Set<String> ids,Reader reader){this.ids=ids;this.reader=reader;}
    public static List<List<String>> scan(int gridRows,Set<String> ids,Reader reader)throws IOException{
        if(gridRows<1||gridRows>MAX_ROWS)throw new IOException("Invalid managed grid row count");
        Objects.requireNonNull(ids);Objects.requireNonNull(reader);
        PagedSheetRead scan=new PagedSheetRead(new HashSet<>(ids),reader);
        for(int start=1;start<=gridRows;start+=PAGE)scan.range(start,Math.min(gridRows,start+PAGE-1));
        if(scan.result.isEmpty())throw new IOException("Managed header missing");
        return scan.result;
    }
    private void range(int start,int end)throws IOException{
        List<List<String>> rows;
        try{rows=reader.read(start,end);}catch(TooLarge e){
            if(start==end)throw e;
            int mid=start+(end-start)/2;range(start,mid);range(mid+1,end);return;
        }
        if(rows==null||rows.size()>end-start+1)throw new IOException("Invalid range response");
        for(int i=0;i<rows.size();i++){
            List<String> row=rows.get(i);
            if(start+i==1){if(!SheetsSnapshot.HEADER.equals(row))throw new IOException("Managed header mismatch");result.add(row);continue;}
            if(row==null)throw new IOException("Invalid row");
            boolean empty=true;
            for(String cell:row){if(cell==null)throw new IOException("Invalid null cell");if(!cell.isEmpty())empty=false;}
            if(empty){gap=true;continue;}
            if(gap||row.size()!=SheetsSnapshot.HEADER.size()||row.get(0).isEmpty())throw new IOException("Unexpected managed row shape or gap");
            if(ids.contains(row.get(0)))result.add(row);
        }
        if(rows.size()<end-start+1)gap=true;
        if(start==1&&rows.isEmpty())throw new IOException("Managed header missing");
    }
}
