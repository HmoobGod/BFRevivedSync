package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;

/** Read-only, private, disposable spool for bounded literal pages. Never persist credentials.
 * The caller owns the enclosing stable source/pointer/ownership fence. No remote writes. */
final class AiCompactSpool implements AiCompactDetails.Rows, Closeable {
    static final int PAGE=1200, MAX_CELL_BYTES=80000;
    interface Pages {List<List<String>> read(int start,int count)throws IOException;}
    private final File path;
    private final long[] offsets;
    private boolean closed;
    private AiCompactSpool(File path,long[] offsets){this.path=path;this.offsets=offsets;}
    static AiCompactSpool capture(File privateDir,AiCompactDetails.Source expected,Pages pages)throws IOException{
        return captureRows(privateDir,expected,(start,count,sink)->{
            List<List<String>> part=pages.read(start,count);
            require(part!=null&&part.size()==count,"spool page count");
            for(List<String> row:part)sink.row(row);
        });
    }
    /** Streaming variant: at most one encoded row is retained by this sink. */
    static AiCompactSpool captureRows(File privateDir,AiCompactDetails.Source expected,AiCompactDetails.Rows rows)throws IOException{
        require(privateDir!=null&&privateDir.isDirectory()&&expected!=null&&expected.rows>0&&(long)expected.rows*6<=AiCompactDetails.MAX_CELLS&&validHash(expected.sha),"spool shape");
        File file=File.createTempFile("bf-compact-",".tmp",privateDir);boolean success=false;
        try{
            long[] offsets=new long[expected.rows+1],pos={0};AiCompactDetails.HashRows h=new AiCompactDetails.HashRows();
            try(FileOutputStream raw=new FileOutputStream(file);DataOutputStream out=new DataOutputStream(new BufferedOutputStream(raw))){
                for(int start=0;start<expected.rows;){int n=Math.min(PAGE,expected.rows-start),end=start+n;
                    rows.read(start,n,row->{require(h.rows<end&&row!=null&&row.size()==6,"spool row shape");for(Object cell:row)require(literal(cell),"spool cell literal");
                        offsets[h.rows]=pos[0];h.add(encode(row));for(String cell:row){byte[] b=cell.getBytes(StandardCharsets.UTF_8);require(b.length<=MAX_CELL_BYTES,"spool cell bytes");out.writeInt(b.length);out.write(b);pos[0]+=4L+b.length;}});
                    require(h.rows==end,"spool page count");start=end;
                }
                require(h.rows==expected.rows&&h.finish().equals(expected.sha),"spool source digest");offsets[expected.rows]=pos[0];out.flush();raw.getFD().sync();
            }
            require(file.length()==pos[0],"spool length");success=true;return new AiCompactSpool(file,offsets);
        }finally{if(!success&&!file.delete()&&file.exists())throw new IOException("Failed to discard incomplete private spool");}
    }
    @Override public void read(int start,int count,AiCompactDetails.Sink sink)throws IOException{
        require(!closed&&start>=0&&count>=0&&(long)start+count<offsets.length&&path.length()==offsets[offsets.length-1],"spool range or length");
        try(FileInputStream f=new FileInputStream(path)){f.getChannel().position(offsets[start]);DataInputStream in=new DataInputStream(new BufferedInputStream(f));long consumed=0;
            for(int i=0;i<count;i++){List<String> row=new ArrayList<>(6);for(int j=0;j<6;j++){int n=in.readInt();require(n>=0&&n<=MAX_CELL_BYTES,"spool cell length");byte[] b=new byte[n];in.readFully(b);consumed+=4L+n;String value=new String(b,StandardCharsets.UTF_8);require(Arrays.equals(b,value.getBytes(StandardCharsets.UTF_8))&&literal(value),"spool UTF8");row.add(value);}sink.row(row);}
            require(offsets[start]+consumed==offsets[start+count],"spool range end");}
    }
    @Override public void close()throws IOException{if(!closed){closed=true;require(path.delete()||!path.exists(),"Failed to discard private spool");}}
}
