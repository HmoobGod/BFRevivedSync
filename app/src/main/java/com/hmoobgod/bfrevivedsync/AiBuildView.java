package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;

/** Wide convenience views derived only from validated AiTables output. */
final class AiBuildView {
    private static final String OBS=AiTables.OBS, UNKNOWN=AiTables.UNKNOWN;
    private static final String[] KEYS=AiTables.UNIT_FIELDS;
    static Map<String,List<List<String>>> build(R80BulkIndex index,List<List<String>> roster,AiTables.Proof proof)throws IOException{
        return build(index,roster,proof,false);
    }
    static Map<String,List<List<String>>> build(R80BulkIndex index,List<List<String>> roster,AiTables.Proof proof,boolean includeHistory)throws IOException{
        Map<String,List<List<String>>> base=AiTables.build(index,roster,proof,includeHistory);
        Map<String,List<List<String>>> out=new LinkedHashMap<>(base);
        Map<String,Map<String,List<String>>> slots=new HashMap<>(),catalog=new TreeMap<>();
        Map<String,List<String>> roles=new HashMap<>();
        Map<String,Integer> assignments=new TreeMap<>();
        int uncertain=0;
        for(List<String> r:base.get("Equipment").subList(1,base.get("Equipment").size())){
            put(slots,r.get(0),r.get(1),r);
            if(OBS.equals(r.get(4))&&!r.get(2).isEmpty())assignments.merge(r.get(2),1,Integer::sum);
            else if(!"LAST_RECORDED_EMPTY".equals(r.get(4)))uncertain++;
        }
        List<List<String>> squadRows=base.get("Squads");
        for(List<String> r:squadRows.subList(1,squadRows.size())){
            if(!"IN_MANIFEST".equals(r.get(5))||!OBS.equals(r.get(6)))continue;
            String role=OBS.equals(r.get(9))?("true".equals(r.get(8))?"LEADER_LAST_RECORDED":"NONLEADER_LAST_RECORDED"):UNKNOWN;
            roles.computeIfAbsent(r.get(3),k->new ArrayList<>()).add(r.get(0)+"-"+r.get(1)+":"+r.get(2)+":"+role);
        }
        for(List<String> r:base.get("Sphere catalog").subList(1,base.get("Sphere catalog").size()))put(catalog,r.get(0),r.get(1),r);
        List<String> header=new ArrayList<>(Arrays.asList("copy_id","membership","manifest_at"));
        Collections.addAll(header,KEYS);
        Collections.addAll(header,"known_field_count","unknown_or_invalid_fields","squad_positions_last_recorded","squad_coverage","equipment_coverage");
        for(int i=1;i<=8;i++)for(String suffix:Arrays.asList("sphere_id","sphere_name","state","recorded_at"))header.add("slot_"+i+"_"+suffix);
        List<List<String>> wide=new ArrayList<>();wide.add(Collections.unmodifiableList(header));
        List<List<String>> units=base.get("Current roster"),details=base.get("Unit details");
        // AiTables emits detail groups in roster order, current copies first.
        // Keep only one current copy join at a time; historical rows remain
        // untouched in the literal output and never enter the temporary index.
        int detailPos=1;
        for(List<String> u:units.subList(1,units.size())){
            String id=u.get(0);Map<String,List<String>> f=new HashMap<>(),e=slots.getOrDefault(id,Collections.emptyMap());
            while(detailPos<details.size()&&id.equals(details.get(detailPos).get(0))){
                List<String> detail=details.get(detailPos++);
                if(f.put(detail.get(1),detail)!=null)throw new IOException("duplicate AI join key");
            }
            if(!f.keySet().containsAll(Arrays.asList(KEYS)))throw new IOException("AI detail group order or coverage");
            List<String> r=new ArrayList<>(Arrays.asList(id,u.get(8),u.get(9))),unknown=new ArrayList<>();int known=0;
            for(String key:KEYS){List<String> v=f.get(key);if(v!=null&&OBS.equals(v.get(3))){r.add(v.get(2));known++;}else{r.add("");unknown.add(key+":"+(v==null?UNKNOWN:v.get(3)));}}
            Collections.addAll(r,Integer.toString(known),String.join(",",unknown),String.join(";",roles.getOrDefault(id,Collections.emptyList())),"NOT_COMPLETE","LAST_RECORDED_NOT_CURRENT_PROOF");
            for(int i=1;i<=8;i++){
                List<String> v=e.get(Integer.toString(i));
                if(v==null)Collections.addAll(r,"","",UNKNOWN,"");else Collections.addAll(r,v.get(2),v.get(3),v.get(4),v.get(5));
            }
            wide.add(Collections.unmodifiableList(r));
        }
        List<List<String>> supply=AiTables.table("sphere_id","name_last_recorded","owned_last_recorded","owned_at","owned_state","stock_last_recorded","stock_at","stock_state","worn_last_recorded","worn_at","worn_state","assigned_slots_last_recorded_current_copies","unresolved_slot_or_copy_rows","available_now","availability_state");
        Set<String> ids=new TreeSet<>(catalog.keySet());ids.addAll(assignments.keySet());
        for(String id:ids){Map<String,List<String>> f=catalog.getOrDefault(id,Collections.emptyMap());List<String> r=new ArrayList<>(Arrays.asList(id,value(f,"name")));
            for(String k:Arrays.asList("owned","stock","worn")){List<String> v=f.get(k);Collections.addAll(r,value(f,k),v==null?"":v.get(4),v==null?UNKNOWN:v.get(3));}
            Collections.addAll(r,Integer.toString(assignments.getOrDefault(id,0)),Integer.toString(uncertain),"",UNKNOWN);
            supply.add(Collections.unmodifiableList(r));
        }
        List<List<String>> meta=new ArrayList<>(base.get("Metadata"));
        AiTables.row(meta,"build_schema","bf-ai-wide-v2");AiTables.row(meta,"unit_details_provenance","Join copy_id and field to Unit details for value, state, recorded_at, source.");
        AiTables.row(meta,"sphere_availability","UNKNOWN; assignments and catalog fields are last recorded independently, not a free-stock calculation.");
        AiTables.row(meta,"squad_coverage","NOT_COMPLETE; listed positions are last recorded, not proof of active squad or empty positions.");
        AiTables.row(meta,"unit_build_slot_coverage","Eight possible positions, UNKNOWN is not an empty or unlocked slot. Equipment retains name and assignment provenance.");
        out.put("Metadata",Collections.unmodifiableList(meta));out.put("Unit builds",Collections.unmodifiableList(wide));out.put("Sphere availability",Collections.unmodifiableList(supply));
        return Collections.unmodifiableMap(out);
    }
    private static void put(Map<String,Map<String,List<String>>> m,String id,String key,List<String> row)throws IOException{
        if(m.computeIfAbsent(id,k->new HashMap<>()).put(key,row)!=null)throw new IOException("duplicate AI join key");
    }
    private static String value(Map<String,List<String>> f,String key){List<String> v=f.get(key);return v!=null&&OBS.equals(v.get(3))?v.get(2):"";}
}
