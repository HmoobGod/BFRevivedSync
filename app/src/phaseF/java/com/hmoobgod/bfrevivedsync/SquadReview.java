package com.hmoobgod.bfrevivedsync;

import java.util.*;

/** Session-only source evidence. Never infer empty slots from missing fields. */
final class SquadReview {
    static String render(List<List<String>> rows) {
        return new SquadReview(rows,null).text;
    }
    final String text;
    private final Map<String,Map<String,String>> units=new HashMap<>();
    SquadReview(List<List<String>> rows,SquadReview previous) {
        Map<String,Map<String,String>> squads=new TreeMap<>();
        Set<String> wanted=new HashSet<>();
        for(List<String> r:rows){
            if(!"SQUADS".equals(r.get(2))||!"PROVISIONAL_FIELD".equals(r.get(11))
                ||!r.get(5).matches("bulk-1-[0-9]+")||!r.get(7).matches("slot_[0-9]+_copy_id"))continue;
            squads.computeIfAbsent(r.get(5),k->new HashMap<>()).put(r.get(7),r.get(8));
            wanted.add("bulk-"+r.get(8));
        }
        for(List<String> r:rows){
            if(!"UNITS".equals(r.get(2))||!wanted.contains(r.get(5))||!"PROVISIONAL_FIELD".equals(r.get(11)))continue;
            String k=r.get(7);
            if(r.get(8)==null||r.get(8).trim().isEmpty())continue;
            if("name".equals(k)||"sp_spent".equals(k)||"sphere_by_slot".equals(k)||"sp_skill_ids".equals(k))
                units.computeIfAbsent(r.get(5),key->new HashMap<>()).put(k,r.get(8));
        }
        StringBuilder changes=new StringBuilder();
        if(previous!=null){
            for(String key:new TreeSet<>(units.keySet())){
                Map<String,String> before=previous.units.get(key), now=units.get(key);
                if(before==null)continue;
                StringBuilder delta=new StringBuilder();
                compare(delta,before,now,"sp_spent","SP");
                compare(delta,before,now,"sphere_by_slot","Sphere IDs");
                compare(delta,before,now,"sp_skill_ids","Skill IDs");
                if(delta.length()>0)changes.append(now.getOrDefault("name","Unit")).append(" #")
                    .append(key.substring(5)).append(delta).append("\n");
            }
        }
        StringBuilder out=new StringBuilder();
        for(String squad:squads.keySet()){
            out.append("\nSquad ").append(squad.substring(7)).append("\n");
            for(int i=1;i<=10;i++){
                String id=squads.get(squad).get("slot_"+i+"_copy_id");
                if(id==null)continue;
                Map<String,String> f=units.getOrDefault("bulk-"+id,Collections.emptyMap());
                out.append(i).append(". ").append(f.getOrDefault("name","Unit")).append(" #").append(id)
                    .append("\nSP spent ").append(f.getOrDefault("sp_spent","unknown"))
                    .append(" • Sphere IDs ").append(f.getOrDefault("sphere_by_slot","unknown"))
                    .append("\nSkill IDs ").append(f.getOrDefault("sp_skill_ids","unreported")).append("\n");
            }
        }
        if(changes.length()>0)out.insert(0,"\nChanges since previous capture on this screen\n"+changes);
        text=out.length()==0?"Squad members unavailable.":out.toString();
    }
    private static void compare(StringBuilder delta,Map<String,String> before,Map<String,String> now,String key,String label){
        String a=before.get(key), b=now.get(key);
        if(a!=null && b!=null && !a.equals(b) && !a.contains("unknown") && !b.contains("unknown"))
            delta.append("\n").append(label).append(" ").append(a).append(" → ").append(b);
    }
}
