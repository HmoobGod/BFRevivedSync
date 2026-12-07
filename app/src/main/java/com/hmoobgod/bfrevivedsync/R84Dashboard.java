package com.hmoobgod.bfrevivedsync;
import java.util.*;
/** Display only counts from a validated complete capture. Persist only after readback. */
final class R84Dashboard {
    static String counts(ProvisionalUnitSnapshot snapshot){
        if(snapshot==null||snapshot.rows().isEmpty()||!R73BulkData.SOURCE.equals(snapshot.rows().get(0).get(10)))return "";
        int units=0,items=0,spheres=0,squads=0,boost3=0,knownBoost=0;
        for(List<String> row:snapshot.rows()){
            if("PROVISIONAL_RECORD".equals(row.get(11))){
                switch(row.get(2)){
                    case "UNITS": units++;break;
                    case "ITEMS": items++;break;
                    case "SPHERES": spheres++;break;
                    case "SQUADS": squads++;break;
                }
            }else if("PROVISIONAL_FIELD".equals(row.get(11))&&"UNITS".equals(row.get(2))&&"omni_boost".equals(row.get(7))){
                knownBoost++;if("3".equals(row.get(8)))boost3++;
            }
        }
        if(units!=snapshot.details)return "";
        return "Units "+units+" · Sphere records "+spheres+"\nItem records "+items+" · Squads "+squads+
            "\nOmni +3: "+boost3+" ("+knownBoost+"/"+units+" boosts known)";
    }
}
