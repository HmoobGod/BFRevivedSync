package com.hmoobgod.bfrevivedsync;
import java.util.*;
/** In-session current list from a successful, complete capture only. */
final class R86Roster {
    static List<String> rows(ProvisionalUnitSnapshot snapshot){
        Map<String,Map<String,String>> units=new TreeMap<>();
        for(List<String> row:snapshot.rows())
            if("UNITS".equals(row.get(2))&&"PROVISIONAL_FIELD".equals(row.get(11)))
                units.computeIfAbsent(row.get(5),k->new HashMap<>()).put(row.get(7),row.get(8));
        List<String> result=new ArrayList<>();
        for(Map.Entry<String,Map<String,String>> entry:units.entrySet()){
            Map<String,String> f=entry.getValue();
            result.add(f.getOrDefault("name","Unknown name")+" | unit "+f.getOrDefault("unit_id","?")+" | copy "+entry.getKey().substring(5)+
                " | Lv "+f.getOrDefault("level","?")+" | Omni "+(f.containsKey("omni_boost")?"+"+f.get("omni_boost"):"unknown"));
        }
        return result;
    }
}
