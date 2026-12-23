package com.hmoobgod.bfrevivedsync;
import java.util.*;
public class SquadReviewTest {
    static List<String> field(String cat,String key,String name,String value){
        return Arrays.asList("","",cat,"","", "bulk-"+key,"",name,value,"","","PROVISIONAL_FIELD");
    }
    public static void main(String[] args){
        String s=SquadReview.render(Arrays.asList(
            field("SQUADS","1-3","slot_4_copy_id","4"),
            field("SQUADS","1-3","slot_5_copy_id","5"),
            field("UNITS","4","name","Test"),
            field("UNITS","4","sp_spent","100"),
            field("UNITS","4","sphere_by_slot","819270,empty"),
            field("UNITS","5","name","Test"),
            field("UNITS","5","sp_spent","0"),
            field("UNITS","6","name","Unassigned")));
        if(!s.contains("Squad 3\n4. Test #4\nSP spent 100 • Sphere IDs 819270,empty")||
            !s.contains("5. Test #5\nSP spent 0 • Sphere IDs unknown")||s.contains("Unassigned"))
            throw new AssertionError(s);
        if(!AutoPolicy.summary("Verified unchanged • Squad review").contains("Check SP"))throw new AssertionError();
        List<List<String>> rows=Arrays.asList(
            field("SQUADS","1-3","slot_4_copy_id","4"),
            field("SQUADS","1-2","slot_2_copy_id","4"),
            field("UNITS","4","sp_spent","0"),
            field("UNITS","4","sphere_by_slot","empty,empty"));
        SquadReview first=new SquadReview(rows,null);
        rows.set(2,field("UNITS","4","sp_spent","100"));
        rows.set(3,field("UNITS","4","sphere_by_slot","819270,empty"));
        SquadReview second=new SquadReview(rows,first);
        String changed=second.text;
        if(!changed.contains("#4\nSP 0 → 100\nSphere IDs empty,empty → 819270,empty")
            ||changed.indexOf("SP 0 →")!=changed.lastIndexOf("SP 0 →")
            ||new SquadReview(rows,second).text.contains("→"))throw new AssertionError(changed);
        rows.set(2,field("UNITS","4","sp_spent",""));
        rows.set(3,field("UNITS","4","sphere_by_slot","unknown"));
        if(new SquadReview(rows,second).text.contains("→"))throw new AssertionError();
        System.out.println("Squad review passed");
    }
}
