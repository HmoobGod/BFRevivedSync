package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
public final class R211CaptureExportTest {
    private static int checks;
    private static void check(boolean value){if(!value)throw new AssertionError("R211 check "+checks);checks++;}
    private static void refuse(File dir,ProvisionalUnitSnapshot s)throws IOException{try{R211CaptureExport.stage(dir,s);throw new AssertionError("invalid capture accepted");}catch(IOException expected){checks++;}}
    public static void main(String[] args)throws Exception{
        File dir=Files.createTempDirectory("r211-test").toFile();try{
            List<R73BulkData.Record> rows=new ArrayList<>();Map<String,String> unit=new TreeMap<>();unit.put("unit_id","100");unit.put("name","Synthetic unit \ud83e\udd8b");unit.put("level","150");unit.put("dual_bb","true");
            for(int i=1;i<=5000;i++)rows.add(new R73BulkData.Record("UNITS",Integer.toString(i),unit));
            rows.add(new R73BulkData.Record("ACCOUNT","current",Collections.singletonMap("unit_box_used","5000")));
            ProvisionalUnitSnapshot full=ProvisionalUnitSnapshot.createBulk(1796710000000L,5000,R80BulkIndexTest.scope(),rows);
            check(full.completeBulk());check(full.details==5000);check(full.rows().size()==25003);
            R210VerifiedExport stage=R211CaptureExport.stage(dir,full);byte[] expected=Files.readAllBytes(stage.file.toPath());String json=new String(expected,"UTF-8");
            if(args.length>=1)Files.write(new File(args[0]).toPath(),expected);
            check(json.contains("PROFILE_MEMBERSHIP_MATCHED_PROVISIONAL_FIELDS"));check(json.contains("NOT_CONTACTED_OR_VERIFIED"));check(json.contains("NOT_ACKNOWLEDGED"));check(json.contains("\"owned_copy_count\",\"5000\""));check(json.contains("\"dual_bb\",\"true\""));check(json.contains("\"bulk-5000\""));check(stage.sha256.equals(AiStageJson.digest(expected)));check(!stage.changes);
            R210VerifiedExportTest.Memory good=new R210VerifiedExportTest.Memory();stage.save(good);check(Arrays.equals(expected,good.bytes.toByteArray()));check(good.opens==1&&good.reads==1);stage.discard();
            refuse(dir,full.bulkSubset(full.rows().subList(1,full.rows().size())));refuse(dir,null);check(dir.list().length==0);
            ProvisionalUnitSnapshot unknown=ProvisionalUnitSnapshot.createBulk(1796710000000L,5000,"UNVERIFIED",rows);
            R210VerifiedExport second=R211CaptureExport.stage(dir,unknown);check(new String(Files.readAllBytes(second.file.toPath()),"UTF-8").contains("\"scope_status\",\"UNVERIFIED\""));second.discard();
            check(dir.list().length==0);System.out.println("R211 capture-only JSON: "+checks+" assertions PASS, 5000 copies, "+expected.length+" exact bytes; deltas rejected; Sheets not contacted.");
            if(args.length==2){
                List<R73BulkData.Record> later=new ArrayList<>();Map<String,String> changed=new TreeMap<>(unit);
                changed.put("level","149");changed.remove("dual_bb");changed.put("locked","false");
                for(int i=1;i<5000;i++)later.add(new R73BulkData.Record("UNITS",Integer.toString(i),i==1?changed:unit));
                later.add(new R73BulkData.Record("UNITS","5001",unit));
                later.add(new R73BulkData.Record("ACCOUNT","current",Collections.singletonMap("unit_box_used","5000")));
                ProvisionalUnitSnapshot newer=ProvisionalUnitSnapshot.createBulk(1796710000001L,5000,R80BulkIndexTest.scope(),later);
                R210VerifiedExport staged=R211CaptureExport.stage(dir,newer);
                Files.copy(staged.file.toPath(),new File(args[1]).toPath());
                System.out.println("R213 second Java capture: 5000 copies, "+staged.file.length()+" bytes; one copy replaced and one observed field value changed.");staged.discard();
            }

        }finally{for(File f:dir.listFiles())f.delete();dir.delete();}
    }
}
