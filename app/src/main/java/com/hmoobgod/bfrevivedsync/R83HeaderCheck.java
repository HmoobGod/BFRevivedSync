package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.*;
/** Read-only schema gate. A mismatch never triggers the alternate endpoint. */
final class R83HeaderCheck {
    static List<String> read(R81RawReadback.Reader raw,R81RawReadback.Reader alternate)throws IOException{
        List<List<String>> rows;
        try{rows=raw.read("A1:L1");}
        catch(SocketTimeoutException timeout){rows=alternate.read("A1:L1");}
        return rows!=null&&rows.size()==1&&SheetsSnapshot.HEADER.equals(rows.get(0))
            ? SheetsSnapshot.HEADER : Collections.emptyList();
    }
}
