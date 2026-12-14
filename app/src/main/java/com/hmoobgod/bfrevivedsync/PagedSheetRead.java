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
    private final Visitor visitor;
    private final List<List<String>> result=new ArrayList<>();
    private boolean gap;
    public interface Visitor { void accept(List<String> row)throws IOException; }
    private PagedSheetRead(Set<String> ids,Reader reader,Visitor visitor){this.ids=ids;this.reader=reader;this.visitor=visitor;}
    public static List<List<String>> scan(int gridRows,Set<String> ids,Reader reader)throws IOException{
        if(gridRows<1||gridRows>MAX_ROWS)throw new IOException("Invalid managed grid row count");
        Objects.requireNonNull(ids);Objects.requireNonNull(reader);
        PagedSheetRead scan=new PagedSheetRead(new HashSet<>(ids),reader,null);
        for(int start=1;start<=gridRows;start+=PAGE)scan.range(start,Math.min(gridRows,start+PAGE-1));
        if(scan.result.isEmpty())throw new IOException("Managed header missing");
        return scan.result;
    }
    /** Stream validated rows without retaining the whole remote history. */
    public static void visit(int gridRows,Reader reader,Visitor visitor)throws IOException{
        visit(gridRows,PAGE,reader,visitor);
    }
    static void visit(int gridRows,int page,Reader reader,Visitor visitor)throws IOException{
        if(gridRows<1||gridRows>MAX_ROWS||page<1||page>20000)throw new IOException("Invalid managed grid row count or page size");
        PagedSheetRead scan=new PagedSheetRead(Collections.emptySet(),Objects.requireNonNull(reader),Objects.requireNonNull(visitor));
        for(int start=1;start<=gridRows;start+=page)scan.range(start,Math.min(gridRows,start+page-1));
        if(scan.result.isEmpty())throw new IOException("Managed header missing");
    }
    interface GroupReader { List<List<List<String>>> read(List<R89ReadBatch.Range> ranges)throws IOException; }
    static void visitGrouped(int gridRows,int page,Reader reader,GroupReader grouped,Visitor visitor)throws IOException{
        visitGrouped(gridRows,page,reader,grouped,()->true,visitor);
    }
    static void visitGrouped(int gridRows,int page,Reader reader,GroupReader grouped,java.util.function.BooleanSupplier allowGroup,Visitor visitor)throws IOException{
        if(gridRows<1||gridRows>MAX_ROWS||page<1||page>20000)throw new IOException("Invalid managed grid row count or page size");
        PagedSheetRead scan=new PagedSheetRead(Collections.emptySet(),Objects.requireNonNull(reader),Objects.requireNonNull(visitor));
        for(int start=1;start<=gridRows;start+=page*R89ReadBatch.HISTORY_GROUP){
            List<R89ReadBatch.Range> ranges=R89ReadBatch.ranges(start,gridRows,page,R89ReadBatch.HISTORY_GROUP);
            if(ranges.size()>1&&!allowGroup.getAsBoolean()){
                for(R89ReadBatch.Range r:ranges)scan.range(r.first,r.last);
                continue;
            }
            List<List<List<String>>> pages;
            try{pages=grouped.read(ranges);}
            catch(TooLarge|java.net.SocketTimeoutException bounded){
                for(R89ReadBatch.Range r:ranges)scan.range(r.first,r.last);
                continue;
            }
            R89ReadBatch.checkShape(ranges,pages,false);
            for(int i=0;i<ranges.size();i++)scan.acceptRows(ranges.get(i).first,ranges.get(i).last,pages.get(i));
        }
        if(scan.result.isEmpty())throw new IOException("Managed header missing");
    }
    /** Learn a smaller bounded request window across exact scans in one transport.
     * A failed group is never admitted, and the next read starts at the same row. */
    static final class AdaptiveWindow {
        private final int initial;
        private int page;
        private boolean singles;
        private boolean wideEnabled,wideRejected;
        private int group=R89ReadBatch.HISTORY_GROUP;
        private int reductions;
        AdaptiveWindow(int initial){
            if(initial<4||initial>20000)throw new IllegalArgumentException("group window");
            this.initial=initial;this.page=initial;
        }
        int page(){return page;}
        boolean singles(){return singles;}
        int reductions(){return reductions;}
        int group(){return group;}
        void enableWideGroups(){wideEnabled=true;}
        /** Learn only from a complete, successful pair of full-sized pages.
         * The estimate changes request planning, never the proof or byte cap. */
        void observeGroup(List<R89ReadBatch.Range> ranges,List<List<List<String>>> pages,long decodedBytes){
            if(!wideEnabled||wideRejected||singles||group!=R89ReadBatch.HISTORY_GROUP||
                ranges.size()!=2||pages.size()!=2||decodedBytes<=0||decodedBytes>R89ReadBatch.WIDE_PAIR_BYTES)return;
            for(int i=0;i<2;i++)if(ranges.get(i).size()!=page||pages.get(i).size()!=page)return;
            group=R89ReadBatch.WIDE_HISTORY_GROUP;
        }
        void reduce(){
            reductions++;
            // Reject a wide attempt without shrinking the known pair window.
            // Do not try wide again on this transport, including later scans.
            if(group==R89ReadBatch.WIDE_HISTORY_GROUP){group=R89ReadBatch.HISTORY_GROUP;wideRejected=true;return;}
            int smaller=page*3/4;
            // Below half the original page, two ranges offer no request-count gain.
            if(smaller<=initial/2){singles=true;return;}
            page=smaller;
        }
    }
    static void visitAdaptiveGrouped(int gridRows,int page,Reader reader,GroupReader grouped,
            java.util.function.BooleanSupplier allowGroup,AdaptiveWindow window,Visitor visitor)throws IOException{
        if(gridRows<1||gridRows>MAX_ROWS||page<4||page>20000||window.initial!=page)
            throw new IOException("Invalid managed grid row count or page size");
        PagedSheetRead scan=new PagedSheetRead(Collections.emptySet(),Objects.requireNonNull(reader),Objects.requireNonNull(visitor));
        for(int start=1;start<=gridRows;){
            if(window.singles()||!allowGroup.getAsBoolean()||gridRows-start+1<=page){
                int last=Math.min(gridRows,start+page-1);
                scan.range(start,last);start=last+1;continue;
            }
            List<R89ReadBatch.Range> ranges=R89ReadBatch.ranges(start,gridRows,window.page(),window.group());
            List<List<List<String>>> pages;
            try{pages=grouped.read(ranges);}
            catch(TooLarge|java.net.SocketTimeoutException bounded){window.reduce();continue;}
            R89ReadBatch.checkShape(ranges,pages,false);
            for(int i=0;i<ranges.size();i++)scan.acceptRows(ranges.get(i).first,ranges.get(i).last,pages.get(i));
            start=ranges.get(ranges.size()-1).last+1;
        }
        if(scan.result.isEmpty())throw new IOException("Managed header missing");
    }
    private void range(int start,int end)throws IOException{
        List<List<String>> rows;
        try{rows=reader.read(start,end);}catch(TooLarge e){
            if(start==end)throw e;
            int mid=start+(end-start)/2;range(start,mid);range(mid+1,end);return;
        }catch(java.net.SocketTimeoutException e){
            if(end-start+1<=PAGE)throw e;
            int mid=start+(end-start)/2;range(start,mid);range(mid+1,end);return;
        }
        acceptRows(start,end,rows);
    }
    private void acceptRows(int start,int end,List<List<String>> rows)throws IOException{
        if(rows==null||rows.size()>end-start+1)throw new IOException("Invalid range response");
        for(int i=0;i<rows.size();i++){
            List<String> row=rows.get(i);
            if(start+i==1){if(!SheetsSnapshot.HEADER.equals(row))throw new IOException("Managed header mismatch");result.add(row);continue;}
            if(row==null)throw new IOException("Invalid row");
            boolean empty=true;
            for(String cell:row){if(cell==null)throw new IOException("Invalid null cell");if(!cell.isEmpty())empty=false;}
            if(empty){gap=true;continue;}
            if(gap||row.size()!=SheetsSnapshot.HEADER.size()||row.get(0).isEmpty())throw new IOException("Unexpected managed row shape or gap");
            if(visitor!=null)visitor.accept(row);
            if(ids.contains(row.get(0)))result.add(row);
        }
        if(rows.size()<end-start+1)gap=true;
        if(start==1&&rows.isEmpty())throw new IOException("Managed header missing");
    }
}
