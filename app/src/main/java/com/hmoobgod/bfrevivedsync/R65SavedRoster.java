package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.util.*;
/** Local, bounded historical roster selection. Observation time, not filesystem
 * modification time, determines recency. Ambiguous or corrupt history fails closed. */
final class R65SavedRoster {
    private static final int MAX_FILE=8*1024*1024,MAX_TOTAL=32*1024*1024;
    interface Reader { InputStream open(File file)throws IOException; }
    static R50DomUnitSweep.Saved load(File dir,Reader reader)throws IOException{
        if(!dir.exists())return null;
        File[] files=dir.listFiles(f->f.isFile()&&f.getName().matches("[0-9a-f-]{36}\\.bin"));
        if(files==null||files.length>128)throw new IOException("history bounds");
        List<R50DomUnitSweep.Saved> scans=new ArrayList<>();long total=0;
        for(File file:files){
            try(InputStream in=reader.open(file);ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buf=new byte[4096];int n;
                while((n=in.read(buf))!=-1){
                    total+=n;if(out.size()+n>MAX_FILE||total>MAX_TOTAL)throw new IOException("history bounds");
                    out.write(buf,0,n);
                }
                R50DomUnitSweep.Saved s=R50DomUnitSweep.decode(out.toByteArray());
                if(!file.getName().equals(s.capture+".bin"))throw new IOException("history identity");
                if(s.listComplete)scans.add(s);
            }
        }
        return latest(scans);
    }
    static R50DomUnitSweep.Saved latest(Collection<R50DomUnitSweep.Saved> scans)throws IOException{
        R50DomUnitSweep.Saved chosen=null;long end=0;
        for(R50DomUnitSweep.Saved s:scans){
            if(!s.listComplete)continue;
            long last=end(s);
            if(chosen==null||last>end){chosen=s;end=last;}
        }
        if(chosen==null)return null;
        long start=Long.MAX_VALUE;for(R50DomUnitSweep.Copy c:chosen.copies)start=Math.min(start,c.at);
        for(R50DomUnitSweep.Saved s:scans)if(s.listComplete&&s!=chosen&&end(s)>=start)throw new IOException("ambiguous history");
        return chosen;
    }
    private static long end(R50DomUnitSweep.Saved s){
        long last=0;for(R50DomUnitSweep.Copy c:s.copies)last=Math.max(last,c.at);return last;
    }
}
