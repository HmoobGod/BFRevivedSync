package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.util.*;
import java.nio.file.Files;
final class R163ArchiveExportTest {
    interface Work {void run()throws IOException;}
    static int n;
    static void yes(boolean b){if(!b)throw new AssertionError("assertion "+n);n++;}
    static void refuse(Work w)throws IOException{try{w.run();throw new AssertionError("accepted "+n);}catch(IOException expected){n++;}}
    static final class Memory implements R163ArchiveExport.Destination {
        ByteArrayOutputStream out=new ByteArrayOutputStream();boolean corrupt,truncate;int opens;
        public OutputStream openWrite(){opens++;return out;}
        public InputStream openRead(){byte[] b=out.toByteArray();if(corrupt)b[0]^=1;if(truncate)b=Arrays.copyOf(b,b.length-1);return new ByteArrayInputStream(b);}
    }
    public static void main(String[] args)throws Exception{
        R163ArchiveExport.requireReadOnly(true,"GET",null);yes(true);
        for(String method:Arrays.asList("POST","PUT","PATCH","DELETE","get"))refuse(()->R163ArchiveExport.requireReadOnly(true,method,null));
        refuse(()->R163ArchiveExport.requireReadOnly(true,"GET",new byte[0]));
        R163ArchiveExport.requireReadOnly(false,"POST",new byte[]{1});yes(true);
        File f=File.createTempFile("bf-archive-export-",".zip");
        try{byte[] data=new byte[917523];new Random(163).nextBytes(data);Files.write(f.toPath(),data);
            R161LedgerArchive.Receipt r=new R161LedgerArchive.Receipt(Collections.emptyMap(),AiStageJson.digest(data),data.length);
            Memory good=new Memory();R163ArchiveExport.save(f,r,good);yes(Arrays.equals(data,good.out.toByteArray()));yes(good.opens==1);
            Memory corrupt=new Memory();corrupt.corrupt=true;refuse(()->R163ArchiveExport.save(f,r,corrupt));
            Memory truncate=new Memory();truncate.truncate=true;refuse(()->R163ArchiveExport.save(f,r,truncate));
            Memory wrong=new Memory();data[0]^=1;Files.write(f.toPath(),data);refuse(()->R163ArchiveExport.save(f,r,wrong));yes(wrong.opens==0);
        }finally{f.delete();}
        System.out.println("R163 archive export: "+n+" assertions PASS");
    }
}
