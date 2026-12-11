package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.util.*;

public final class R161LedgerArchiveTest {
    static final String TRACKER="BFRevivedAcceptanceFixture";
    static int checks;
    static void check(boolean ok){if(!ok)throw new AssertionError();checks++;}
    static final class Mock implements R161LedgerArchive.Source {
        final int rows;int scans,inspections,mode;Mock(int rows,int mode){this.rows=rows;this.mode=mode;}
        public R161LedgerArchive.Observation inspect()throws IOException{inspections++;return new R161LedgerArchive.Observation(TRACKER,1,rows+10,12,mode==2&&inspections>1?21:20);}
        public void scan(PagedSheetRead.Visitor v)throws IOException{
            scans++;for(int i=1;i<rows;i++){
                if(mode==3&&i==2)throw new IOException("interrupted scan");
                String value=mode==1&&scans==2&&i==2?"changed":"Unit 🦋\n=1";
                v.accept(Arrays.asList(""+i,"fictional","UNITS","100","complete",""+i,"100","name",value,"100","fixture","PROVISIONAL_FIELD"));
            }
        }
    }
    public static void main(String[] args)throws Exception{
        File root=new File(args[0]);root.mkdirs();File small=new File(root,"small.zip");Mock source=new Mock(30,0);
        R161LedgerArchive.Receipt r=R161LedgerArchive.acquire(small,source);check(source.scans==2);check(source.inspections==4);check(r.source.get("rows").equals(30));
        check(r.source.get("history_sha256").equals("4db573bdbf32e643d43802ac69ca814f45eaa138b7d69520bc511756da664525"));
        try{R161LedgerArchive.acquire(small,new Mock(30,0));throw new AssertionError();}catch(IOException e){check(small.isFile()&&small.length()==r.bytes);}
        for(int mode=1;mode<=3;mode++){
            File f=new File(root,"bad"+mode+".zip");try{R161LedgerArchive.acquire(f,new Mock(30,mode));throw new AssertionError();}catch(IOException e){check(!f.exists());}
        }
        File scale=new File(root,"scale.zip");Mock big=new Mock(162534,0);R161LedgerArchive.Receipt b=R161LedgerArchive.acquire(scale,big);check(big.scans==2&&b.source.get("rows").equals(162534));
        System.out.println(checks+" R161 assertions passed; scale archive "+b.bytes+" bytes; SHA256 "+b.sha256);
    }
}
