package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;
public final class AiTablesTest {
    static int n;
    static final String SCOPE="bulk-"+String.join("",Collections.nCopies(64,"a"));
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);n++;}
    interface Action{void run()throws IOException;}
    static void reject(Action a)throws IOException{try{a.run();throw new AssertionError("expected refusal");}catch(IOException expected){n++;}}
    static Map<String,String> f(String... a){Map<String,String> m=new TreeMap<>();for(int i=0;i<a.length;i+=2)m.put(a[i],a[i+1]);return m;}
    static R73BulkData.Record rec(String c,String id,String... a)throws IOException{return new R73BulkData.Record(c,id,f(a));}
    static ProvisionalUnitSnapshot snapshot(long at,int first,int last,boolean initial)throws IOException{
        List<R73BulkData.Record> records=new ArrayList<>();
        for(int i=first;i<=last;i++){
            String id=Integer.toString(i);
            if(i==2&&initial)records.add(rec("UNITS",id,"unit_id","123","name","Duplicate","sphere_slots","3","sphere_by_slot","77,empty","sp_spent","100"));
            else if(i==3&&initial)records.add(rec("UNITS",id,"unit_id","123","name","Duplicate","spheres","77","sphere_slots","2"));
            else records.add(rec("UNITS",id,"unit_id","123","name","Duplicate","level","150"));
        }
        if(initial){records.add(rec("SPHERES","77","type","3","owned","2","name","Fixture Sphere"));records.add(rec("SQUADS","1-1","deck_type","1","number","1","slot_1_copy_id","1","slot_1_leader","true","slot_2_copy_id","2","slot_2_leader","false"));}
        else records.add(rec("SQUADS","1-1","deck_type","1","number","1","slot_2_copy_id","3"));
        return ProvisionalUnitSnapshot.createBulk(at,last-first+1,SCOPE,records);
    }
    static void append(R80BulkIndex index,ProvisionalUnitSnapshot s)throws IOException{for(List<String> row:s.rows())index.observe(row);for(List<String> row:R86Membership.from(s).rows())index.observe(row);}
    static List<String> find(List<List<String>> rows,String a,String b){return rows.stream().filter(r->r.get(0).equals(a)&&r.get(1).equals(b)).findFirst().orElseThrow(AssertionError::new);}
    private static void dualBbEvidence() throws IOException {
        R80BulkIndex index = new R80BulkIndex(SCOPE);
        R73BulkData.Record first = rec("UNITS","1","unit_id","123","dual_bb","true");
        R73BulkData.Record second = rec("UNITS","2","unit_id","123","dual_bb","false");
        R73BulkData.Record legacy = rec("UNITS","3","unit_id","123");
        ProvisionalUnitSnapshot initial = ProvisionalUnitSnapshot.createBulk(100,3,SCOPE,Arrays.asList(first,second,legacy));
        append(index,initial);
        AiTables.Proof proof = new AiTables.Proof(null,null);
        List<List<String>> details = AiTables.build(index,index.projection(),proof).get("Unit details");
        check(find(details,"1","dual_bb").subList(2,6).equals(
            Arrays.asList("true",AiTables.OBS,"100",R73BulkData.SOURCE)),"true flag retains its copy and provenance");
        check(find(details,"2","dual_bb").get(2).equals("false"),"explicit false differs from an omitted flag");
        check(details.stream().noneMatch(r -> r.get(0).equals("3") && r.get(1).equals("dual_bb")),
            "legacy copy does not gain a fabricated value");
        reject(() -> rec("UNITS","3","unit_id","123","dual_bb","1"));

        R73BulkData.Record firstWithoutFlag = rec("UNITS","1","unit_id","123");
        ProvisionalUnitSnapshot next = ProvisionalUnitSnapshot.createBulk(101,2,SCOPE,Arrays.asList(firstWithoutFlag,legacy));
        append(index,next);
        details = AiTables.build(index,index.projection(),proof,true).get("Unit details");
        check(find(details,"1","dual_bb").subList(2,5).equals(Arrays.asList("true",AiTables.OBS,"100")),
            "a later omitted flag does not erase previous evidence");
        check(find(details,"2","dual_bb").subList(2,5).equals(Arrays.asList("false","HISTORICAL_"+AiTables.OBS,"100")),
            "a removed copy retains historical flag provenance");
        check(index.delta(next)==null,"unchanged capture does not add observation rows");

        R73BulkData.Record changed = rec("UNITS","1","unit_id","123","dual_bb","false");
        ProvisionalUnitSnapshot replacement = ProvisionalUnitSnapshot.createBulk(102,2,SCOPE,Arrays.asList(changed,legacy));
        ProvisionalUnitSnapshot delta = index.delta(replacement);
        check(delta!=null&&delta.rows().stream().filter(r -> r.get(11).equals("PROVISIONAL_FIELD"))
            .allMatch(r -> r.get(5).equals("bulk-1") && r.get(7).equals("dual_bb") && r.get(8).equals("false")),
            "a changed flag is emitted only for that copy");
    }
    public static void main(String[] args)throws Exception{
        dualBbEvidence();
        R80BulkIndex index=new R80BulkIndex(SCOPE);reject(()->AiTables.build(index,Collections.emptyList(),new AiTables.Proof(null,null)));
        append(index,snapshot(100,1,3887,true));index.version(220);
        List<List<String>> before=index.projection();AiTables.Stage pre=AiTables.Stage.compare(index,before,220,220);
        reject(()->AiTables.Stage.compare(index,before,220,221));
        append(index,snapshot(101,2,3887,false));index.version(221);
        List<List<String>> after=index.projection();reject(()->AiTables.build(index,before,new AiTables.Proof(pre,null)));
        Map<String,List<List<String>>> t=AiTables.build(index,after,new AiTables.Proof(pre,null));
        check(t.get("Current roster").size()==3887,"3886 current rows plus header");
        check(t.get("Current roster").stream().noneMatch(r->r.get(0).equals("1")),"historical copy excluded");
        check(t.get("Current roster").stream().filter(r->r.get(1).equals("123")).count()==3886,"duplicates kept by copy ID");
        List<String> sp=find(t.get("Unit details"),"2","sp_spent");check(sp.get(2).equals("100")&&sp.get(3).equals(AiTables.OBS)&&sp.get(4).equals("100"),"last recorded SP not refreshed");
        List<String> elgif=find(t.get("Unit details"),"2","elgif_id");check(elgif.get(2).isEmpty()&&elgif.get(3).equals(AiTables.UNKNOWN)&&elgif.get(4).isEmpty(),"unknown Elgif");
        List<String> eq=find(t.get("Equipment"),"2","1");check(eq.get(2).equals("77")&&eq.get(3).equals("Fixture Sphere")&&eq.get(5).equals("100"),"equipment slot join and time");
        check(find(t.get("Equipment"),"2","2").get(4).equals("LAST_RECORDED_EMPTY"),"explicit empty distinct");
        check(find(t.get("Equipment"),"2","3").get(4).equals(AiTables.UNKNOWN),"unobserved unlocked slot unknown");
        check(find(t.get("Equipment"),"3","1").get(4).equals(AiTables.UNKNOWN),"unordered sphere list never creates slot assignment");
        List<List<String>> sq=t.get("Squads");check(sq.get(1).get(5).equals("NOT_IN_MANIFEST"),"stale squad copy marked not owned");
        check(sq.get(2).get(3).equals("3")&&sq.get(2).get(8).isEmpty()&&sq.get(2).get(9).equals("UNLINKED_LAST_RECORDED"),"old leader not attached to replacement");
        check(sq.get(3).get(6).equals(AiTables.UNKNOWN),"omitted squad slot unknown");
        check(find(t.get("Metadata"),"comparison_status","PRE_APPEND_DIFFERENT_ROSTER")!=null,"pre proof not final");
        AiTables.Stage finalStage=AiTables.Stage.compare(index,after,221,221);
        Map<String,List<List<String>>> verified=AiTables.build(index,after,new AiTables.Proof(pre,finalStage));
        check(find(verified.get("Metadata"),"comparison_status","OFFLINE_FINAL_COMPARISON_MATCH")!=null,"distinct final comparison");
        check(verified.equals(AiTables.build(index,after,new AiTables.Proof(pre,finalStage))),"deterministic tables");
        List<List<String>> edited=new ArrayList<>(after);List<String> edit=new ArrayList<>(edited.get(2));edit.set(2,"Edited");edited.set(2,edit);reject(()->AiTables.build(index,edited,new AiTables.Proof(null,null)));
        // Same-time disagreement and malformed field values must not be offered as known.
        List<List<String>> extra=snapshot(103,2,3,true).rows();
        for(List<String> r:extra)index.observe(r);
        List<String> header=extra.stream().filter(r->r.get(5).equals("bulk-2")&&r.get(11).equals("PROVISIONAL_RECORD")&&r.get(2).equals("UNITS")).findFirst().orElseThrow(AssertionError::new);
        for(List<String> r:extra)if(r.get(5).equals("bulk-2")&&r.get(7).equals("sp_spent")){
            index.observe(header);
            List<String> conflict=new ArrayList<>(r);conflict.set(8,"99");index.observe(conflict);
        }
        for(List<String> r:extra)if(r.get(5).equals("bulk-2")&&r.get(7).equals("sphere_by_slot")){
            index.observe(header);
            List<String> invalid=new ArrayList<>(r);invalid.set(8,"not-an-id");invalid.set(9,"104");index.observe(invalid);
        }
        Map<String,List<List<String>>> uncertain=AiTables.build(index,index.projection(),new AiTables.Proof(null,null));
        check(find(uncertain.get("Unit details"),"2","sp_spent").get(3).equals("CONFLICT"),"conflicting SP not reported as known");
        check(find(uncertain.get("Equipment"),"2","1").get(4).equals("INVALID"),"invalid slot evidence not offered as assignment");
        List<List<String>> pending=R86Membership.from(snapshot(104,3,3887,false)).rows();index.observe(pending.get(0));reject(()->AiTables.build(index,after,new AiTables.Proof(null,null)));
        System.out.println(n+" offline AI table assertions passed; 3886 current copies, no remote operations");
    }
}
