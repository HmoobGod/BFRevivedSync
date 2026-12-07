package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
public final class AiBuildViewTest {
    static int n;
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);n++;}
    interface Action{void run()throws IOException;}
    static void reject(Action a)throws IOException{try{a.run();throw new AssertionError("expected refusal");}catch(IOException expected){n++;}}
    static String cell(List<List<String>> rows,List<String> r,String col){return r.get(rows.get(0).indexOf(col));}
    static List<String> find(List<List<String>> rows,String id){return rows.stream().filter(r->r.get(0).equals(id)).findFirst().orElseThrow(AssertionError::new);}
    public static void main(String[] args)throws Exception{
        String copy="12345678901234567890123456789012",sphere="98765432109876543210987654321098";
        List<R73BulkData.Record> records=new ArrayList<>();
        for(int i=1;i<5000;i++)records.add(AiTablesTest.rec("UNITS",Integer.toString(i),"unit_id","123","name","Duplicate","level","150"));
        records.add(AiTablesTest.rec("UNITS",copy,"unit_id","123","name","Fixture","level","150","omni_boost","3","sp_spent","100","imp_hp","900","sphere_slots","3","sphere_by_slot",sphere+",empty"));
        records.add(AiTablesTest.rec("SPHERES",sphere,"type","3","owned","2","stock","1","worn","1","name","Fixture sphere"));
        records.add(AiTablesTest.rec("SQUADS","1-1","deck_type","1","number","1","slot_1_copy_id",copy,"slot_1_leader","true"));
        R80BulkIndex index=new R80BulkIndex(AiTablesTest.SCOPE);
        AiTablesTest.append(index,ProvisionalUnitSnapshot.createBulk(100,5000,AiTablesTest.SCOPE,records));index.version(221);
        List<List<String>> roster=index.projection();AiTables.Stage pre=AiTables.Stage.compare(index,roster,221,221);
        Map<String,List<List<String>>> tables=AiBuildView.build(index,roster,new AiTables.Proof(pre,null));
        check(tables.size()==8,"eight tables");List<List<String>> wide=tables.get("Unit builds");List<String> r=find(wide,copy);
        check(wide.size()==5001,"5000 copies plus header");check(wide.get(0).size()==68,"68 column view");
        check(cell(wide,r,"omni_boost").equals("3")&&cell(wide,r,"sp_spent").equals("100")&&cell(wide,r,"imp_hp").equals("900"),"wide build fields");
        check(cell(wide,r,"slot_1_sphere_id").equals(sphere)&&cell(wide,r,"slot_1_sphere_name").equals("Fixture sphere"),"32 digit sphere ID join");
        check(cell(wide,r,"slot_2_state").equals("LAST_RECORDED_EMPTY")&&cell(wide,r,"slot_3_state").equals("UNKNOWN"),"empty versus unknown");
        check(cell(wide,r,"slot_8_state").equals("UNKNOWN"),"no invented locked slot");
        check(cell(wide,r,"unknown_or_invalid_fields").contains("elgif_id:UNKNOWN"),"missing field flag");
        check(cell(wide,r,"squad_positions_last_recorded").equals("1-1:1:LEADER_LAST_RECORDED"),"leader join");
        check(cell(wide,r,"squad_coverage").equals("NOT_COMPLETE"),"squad incomplete");
        List<List<String>> supply=tables.get("Sphere availability");List<String> s=find(supply,sphere);
        check(cell(supply,s,"stock_last_recorded").equals("1")&&cell(supply,s,"available_now").isEmpty()&&cell(supply,s,"availability_state").equals("UNKNOWN"),"no false free stock");
        check(cell(supply,s,"assigned_slots_last_recorded_current_copies").equals("1"),"last recorded assignment count");
        check(cell(supply,s,"unresolved_slot_or_copy_rows").equals("5000"),"unresolved row count");
        check(AiTablesTest.find(tables.get("Metadata"),"comparison_status","PRE_APPEND_ONLY")!=null,"preappend not final");
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();String hash=AiExport.write(tables,bytes,AiExport.MAX_BYTES);
        String json=new String(bytes.toByteArray(),StandardCharsets.UTF_8);
        check(json.contains("\""+copy+"\"")&&json.contains("\""+sphere+"\""),"IDs quoted in JSON");
        check(hash.equals(R90Fast.hex(EvidenceStore.hash(bytes.toByteArray()))),"exact bytes hash");
        ByteArrayOutputStream second=new ByteArrayOutputStream();check(hash.equals(AiExport.write(tables,second,AiExport.MAX_BYTES))&&Arrays.equals(bytes.toByteArray(),second.toByteArray()),"deterministic export");
        reject(()->AiExport.write(tables,new ByteArrayOutputStream(),100));
        Map<String,List<List<String>>> special=new HashMap<>();special.put("test",Arrays.asList(Arrays.asList("id","value"),Arrays.asList(copy,"=1+1\n\"\\🙂")));
        ByteArrayOutputStream b=new ByteArrayOutputStream();AiExport.write(special,b,1024);String escaped=new String(b.toByteArray(),StandardCharsets.UTF_8);
        check(escaped.contains("=1+1\\u000a\\\"\\\\🙂"),"literal and Unicode escaping");
        special.put("test",Arrays.asList(Arrays.asList("id","id")));reject(()->AiExport.write(special,b,1024));
        special.put("test",Arrays.asList(Arrays.asList("id"),Arrays.asList("\uD800")));reject(()->AiExport.write(special,b,1024));
        Map<String,List<List<String>>> excessive=new HashMap<>();
        List<String> columns=new ArrayList<>();for(int j=0;j<128;j++)columns.add("c"+j);
        excessive.put("too_many_cells",Collections.nCopies(15626,columns));
        reject(()->AiExport.write(excessive,new OutputStream(){public void write(int b){}public void write(byte[] b,int o,int n){}},AiExport.MAX_BYTES));
        Path dir=Files.createTempDirectory("bf-ai-test"),target=dir.resolve("builds.json");
        try{
            check(AiDesktopExport.save(tables,target).equals(hash)&&Files.size(target)==bytes.size(),"local export published");
            reject(()->AiDesktopExport.save(tables,target));
            Path bad=dir.resolve("bad.json");reject(()->AiDesktopExport.save(special,bad));check(!Files.exists(bad),"failed export not published");
        }finally{Files.deleteIfExists(target);Files.deleteIfExists(dir);}
        System.out.println(n+" wide AI build/export assertions passed; 5000 copies; "+bytes.size()+" bytes; SHA256 "+hash);
    }
}
