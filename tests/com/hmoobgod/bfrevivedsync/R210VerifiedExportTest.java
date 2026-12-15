package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.nio.file.Files;
import java.util.Arrays;

/** Staging and destination faults; actual historical report bytes. */
public final class R210VerifiedExportTest {
    private static int checks;
    interface Work {void run()throws IOException;}
    static void check(boolean value){if(!value)throw new AssertionError("R210 check "+checks);checks++;}
    static void refuse(Work w)throws IOException{try{w.run();throw new AssertionError("accepted invalid export");}catch(IOException expected){checks++;}}
    static final class Memory implements R163ArchiveExport.Destination {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();int opens,reads;String fault="";
        public OutputStream openWrite()throws IOException{opens++;if(fault.equals("write"))throw new IOException("fixture");return bytes;}
        public InputStream openRead()throws IOException{reads++;byte[] b=bytes.toByteArray();switch(fault){
            case "read":throw new IOException("fixture");case "null":return null;
            case "corrupt":b[0]^=1;break;case "short":b=Arrays.copyOf(b,b.length-1);break;case "extra":b=Arrays.copyOf(b,b.length+1);break;
        }return new ByteArrayInputStream(b);}
    }
    public static void main(String[] args)throws Exception{
        File dir=Files.createTempDirectory("r210-test").toFile();
        try{
            R191ChangeJournalTest.Store store=new R191ChangeJournalTest.Store();R191ChangeJournalTest.Fake f=new R191ChangeJournalTest.Fake(20,store);
            f.run(101,"151",20);R80BulkIndex end=R190ChangeIndexTest.index(f.rows.subList(1,f.rows.size()),f.revision);
            String tracker=R192ChangeReceiptTest.T,scope=R192ChangeReceiptTest.S;
            byte[] journal=store.read(),receipt=R192ChangeReceipt.bind(journal,tracker,scope,end,"fixture-pointer",end.version());
            byte[] expected=R192ChangeReceiptTest.export(receipt,journal,tracker,scope);
            R210VerifiedExport staged=R210VerifiedExport.stage(dir,true,out->R192ChangeReceipt.export(receipt,journal,tracker,scope,out));
            check(staged.changes&&staged.bytes==expected.length&&staged.sha256.equals(AiStageJson.digest(expected)));
            Memory good=new Memory();staged.save(good);check(Arrays.equals(expected,good.bytes.toByteArray()));check(good.opens==1&&good.reads==1);
            for(String fault:Arrays.asList("write","read","null","corrupt","short","extra")){Memory bad=new Memory();bad.fault=fault;refuse(()->staged.save(bad));}
            byte[] bad=expected.clone();bad[0]^=1;Files.write(staged.file.toPath(),bad);Memory untouched=new Memory();refuse(()->staged.save(untouched));check(untouched.opens==0);staged.discard();check(!staged.file.exists());
            refuse(()->R210VerifiedExport.stage(dir,true,out->R192ChangeReceipt.export(null,journal,tracker,scope,out)));check(dir.list().length==0);
            refuse(()->R210VerifiedExport.stage(dir,false,out->{}));check(dir.list().length==0);
            refuse(()->R210VerifiedExport.stage(dir,false,out->{out.write(123);throw new IOException("fixture");}));check(dir.list().length==0);
            byte[] large=new byte[1024*1024];refuse(()->R210VerifiedExport.stage(dir,false,out->{for(int i=0;i<33;i++)out.write(large);}));check(dir.list().length==0);
            byte[] literal="{\"data\":\"inventory\"}".getBytes("UTF-8");R210VerifiedExport inventory=R210VerifiedExport.stage(dir,false,out->{out.write(literal[0]);out.write(literal,1,literal.length-1);});
            check(!inventory.changes&&inventory.sha256.equals(AiStageJson.digest(literal)));Memory saved=new Memory();inventory.save(saved);check(Arrays.equals(literal,saved.bytes.toByteArray()));inventory.discard();check(dir.list().length==0);
            System.out.println("R210 verified JSON export: "+checks+" assertions PASS; actual bound historical report "+expected.length+" bytes; staging and destination readback faults refused");
        }finally{for(File f:dir.listFiles())f.delete();dir.delete();}
    }
}
