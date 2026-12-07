package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Deterministic all-string JSON. Bounded streaming, atomic local file publication. */
final class AiExport {
    static final long MAX_BYTES=32L*1024*1024, MAX_CELLS=2000000;
    static String save(Map<String,List<List<String>>> tables,Path path)throws IOException{
        Path target=path.toAbsolutePath();if(Files.exists(target))throw new IOException("export exists");
        Path temp=Files.createTempFile(target.getParent(),".bf-ai-",".tmp");
        try{
            String hash;try(OutputStream out=Files.newOutputStream(temp)){hash=write(tables,out,MAX_BYTES);}
            // Hard link publishes an already completed file without overwriting a race-created target.
            Files.createLink(target,temp);return hash;
        }finally{Files.deleteIfExists(temp);}
    }
    static String write(Map<String,List<List<String>>> tables,OutputStream out,long limit)throws IOException{
        if(limit<1||limit>MAX_BYTES||tables==null||tables.isEmpty()||tables.size()>16)throw new IOException("export limit");
        MessageDigest hash;try{hash=MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new AssertionError(e);}
        final long[] size={0};
        OutputStream bounded=new OutputStream(){
            public void write(int b)throws IOException{byte[] a={(byte)b};write(a,0,1);}
            public void write(byte[] b,int off,int n)throws IOException{if(n>limit-size[0])throw new IOException("export byte limit");out.write(b,off,n);hash.update(b,off,n);size[0]+=n;}
        };
        Writer w=new BufferedWriter(new OutputStreamWriter(bounded,StandardCharsets.UTF_8));
        w.write('{');boolean first=true;long cells=0;
        for(Map.Entry<String,List<List<String>>> e:new TreeMap<>(tables).entrySet()){
            List<List<String>> rows=e.getValue();if(rows==null||rows.isEmpty())throw new IOException("export table shape");
            int width=rows.get(0).size();if(width<1||width>128||new HashSet<>(rows.get(0)).size()!=width||rows.get(0).contains(""))throw new IOException("export header");
            if(!first)w.write(',');first=false;quote(w,e.getKey());w.write(":[");
            for(int i=0;i<rows.size();i++){
                List<String> row=rows.get(i);if(row==null||row.size()!=width||(cells+=width)>MAX_CELLS)throw new IOException("export shape or cell limit");
                if(i>0)w.write(',');w.write('[');
                for(int j=0;j<width;j++){if(j>0)w.write(',');quote(w,row.get(j));}w.write(']');
            }w.write(']');
        }
        w.write("}\n");w.flush();return R90Fast.hex(hash.digest());
    }
    private static void quote(Writer w,String s)throws IOException{
        if(s==null||s.length()>20000)throw new IOException("export cell limit");w.write('"');
        for(int i=0;i<s.length();i++){
            char c=s.charAt(i);if(c=='"'||c=='\\'){w.write('\\');w.write(c);}
            else if(c<32){w.write(String.format(Locale.ROOT,"\\u%04x",(int)c));}
            else if(Character.isHighSurrogate(c)){if(i+1>=s.length()||!Character.isLowSurrogate(s.charAt(i+1)))throw new IOException("invalid Unicode");w.write(c);w.write(s.charAt(++i));}
            else if(Character.isLowSurrogate(c))throw new IOException("invalid Unicode");else w.write(c);
        }w.write('"');
    }
}
