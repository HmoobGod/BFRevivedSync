package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.util.*;
import java.util.zip.*;
public final class R194ResponseMeterTest {
    static int checks;
    static void check(boolean b){if(!b)throw new AssertionError();checks++;}
    public static void main(String[] args)throws Exception{
        byte[] input=new byte[32768];new Random(194).nextBytes(input);
        R194ResponseMeter m=new R194ResponseMeter(new ByteArrayInputStream(input));
        check(m.bytes()==0);check(m.read()==(input[0]&255));check(m.bytes()==1);
        byte[] out=new byte[1024];check(m.read(out)==1024);check(m.bytes()==1025);check(Arrays.equals(out,Arrays.copyOfRange(input,1,1025)));
        check(m.skip(17)==17);check(m.bytes()==1042);check(m.read(out,0,0)==0);check(m.bytes()==1042);
        while(m.read(out)!=-1){}check(m.bytes()==input.length);check(m.read()==-1);check(m.bytes()==input.length);
        ByteArrayOutputStream gz=new ByteArrayOutputStream();try(GZIPOutputStream z=new GZIPOutputStream(gz)){z.write(input);}
        R194ResponseMeter decoded=new R194ResponseMeter(new GZIPInputStream(new ByteArrayInputStream(gz.toByteArray())));
        ByteArrayOutputStream copy=new ByteArrayOutputStream();int n;while((n=decoded.read(out))!=-1)copy.write(out,0,n);
        check(Arrays.equals(input,copy.toByteArray()));check(decoded.bytes()==input.length);
        R194ResponseMeter interrupted=new R194ResponseMeter(new InputStream(){int left=3;public int read()throws IOException{if(left--<=0)throw new IOException("fixture interrupted");return 42;}});
        check(interrupted.read()==42);check(interrupted.read()==42);check(interrupted.read()==42);try{interrupted.read();throw new AssertionError();}catch(IOException expected){check(interrupted.bytes()==3);}
        System.out.println("R194 decoded response meter: "+checks+" assertions PASS; exact gzip decoded bytes="+decoded.bytes());
    }
}
