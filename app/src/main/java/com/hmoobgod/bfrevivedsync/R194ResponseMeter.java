package com.hmoobgod.bfrevivedsync;

import java.io.FilterInputStream;
import java.io.InputStream;
import java.io.IOException;

/** Counts decoded bytes consumed by the existing response parser, including
 * partially read failed responses. No extra reads, buffering, or cell logging. */
final class R194ResponseMeter extends FilterInputStream {
    private long bytes;
    R194ResponseMeter(InputStream in){super(in);}
    long bytes(){return bytes;}
    @Override public int read()throws IOException{
        int result=in.read();if(result>=0)bytes++;return result;
    }
    @Override public int read(byte[] data,int offset,int count)throws IOException{
        int result=in.read(data,offset,count);if(result>0)bytes+=result;return result;
    }
    @Override public long skip(long n)throws IOException{
        long result=in.skip(n);if(result>0)bytes+=result;return result;
    }
}
