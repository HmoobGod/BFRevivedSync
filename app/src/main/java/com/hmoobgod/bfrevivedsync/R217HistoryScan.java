package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.*;

/** Exact read-only ordered history proof. Each contiguous response advances a
 * private fork of the digest only; publish that fork after the entire literal
 * response envelope, range and trailing bytes have passed validation. */
final class R217HistoryScan {
    static final int WIDE=2*R85HistoryRead.RAW_PAGE, MIN_GRID=50000, SEGMENTED_MIN_ROWS=200000;
    private static void require(boolean ok)throws IOException{
        if(!ok)throw new IOException("Invalid literal history response");
    }
    interface Reader { void read(Page page)throws IOException; }
    static final class Page {
        final int first,last;
        private final R80BulkIndex.HistoryProof proof;
        private boolean gap,position;
        private int seen;
        private Page(R80BulkIndex.HistoryProof prior,boolean gap,int first,int last){
            this.proof=prior.fork();this.gap=gap;this.first=first;this.last=last;
        }
        void row(List<String> raw)throws IOException{
            require(seen<last-first+1&&raw!=null&&raw.size()<=12&&!raw.contains(null));
            List<String> cells=new ArrayList<>(raw);
            while(cells.size()<12)cells.add("");
            if(first+seen++==1){require(SheetsSnapshot.HEADER.equals(cells));return;}
            boolean empty=true;for(String v:cells)if(!v.isEmpty()){empty=false;break;}
            if(empty){gap=true;return;}
            require(!gap);proof.observe(cells);
        }
        void position(int start,int column)throws IOException{
            require(!position&&start==first-1&&column==0);position=true;
        }
        private void finish()throws IOException{
            require(position&&(first!=1||seen>0));
            if(seen<last-first+1)gap=true;
        }
    }
    static R80BulkIndex.HistoryProof scan(int gridRows,Reader reader)throws IOException{
        require(gridRows>=1&&gridRows<=PagedSheetRead.MAX_ROWS);
        R80BulkIndex.HistoryProof proof=new R80BulkIndex.HistoryProof();boolean gap=false;
        int width=WIDE;
        for(int first=1;first<=gridRows;){
            int last=Math.min(gridRows,first+width-1);
            Page page=new Page(proof,gap,first,last);
            try{reader.read(page);page.finish();}
            catch(PagedSheetRead.TooLarge tooLarge){
                if(first==last)throw tooLarge;
                width=Math.max(1,(last-first+1)/2);continue;
            }catch(SocketTimeoutException timeout){
                if(last-first+1<=R85HistoryRead.RAW_PAGE)throw timeout;
                width=R85HistoryRead.RAW_PAGE;continue;
            }
            proof=page.proof;gap=page.gap;first=last+1;
        }
        return proof;
    }
}
