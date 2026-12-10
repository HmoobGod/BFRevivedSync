package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;

/** Offline-only projection. No network, writes, or claims of fresh field coverage. */
final class AiTables {
    static final String OBS="LAST_RECORDED", UNKNOWN="UNKNOWN";
    static final String[] UNIT_FIELDS=("unit_id name rarity element level type omni_boost max_level cost bb_level sbb_level exp sphere_slots locked maxed imp_hp imp_atk imp_def imp_rec sp_spent sp_available sp_max sp_selected_count sp_skill_ids elgif_id evolution_id sphere_by_slot spheres").split(" ");
    static final class Field {
        final String value,state,time;
        Field(String value,String state,String time){this.value=value;this.state=state;this.time=time;}
    }
    static final Field MISSING=new Field("",UNKNOWN,"");
    static Field get(Map<String,Field> fields,String key){return fields.getOrDefault(key,MISSING);}
    static void row(List<List<String>> table,String... cells){table.add(Collections.unmodifiableList(Arrays.asList(cells)));}
    private static void appendUnitDetails(List<List<String>> details, String id, Map<String,Field> fields, String prefix) {
        for (String key : UNIT_FIELDS) {
            Field field = get(fields, key);
            row(details, id, key, field.value, prefix + field.state, field.time,
                UNKNOWN.equals(field.state) ? "" : R73BulkData.SOURCE);
        }
        // Include the raw per-copy flag only when it has a ledger observation.
        Field dualBb = fields.get("dual_bb");
        if (dualBb != null) {
            row(details, id, "dual_bb", dualBb.value, prefix + dualBb.state, dualBb.time, R73BulkData.SOURCE);
        }
    }
    static List<List<String>> table(String... header){List<List<String>> out=new ArrayList<>();row(out,header);return out;}
    /** Exact offline comparison, not a network or Sheets write receipt. */
    static final class Stage {
        final long revision;final String digest;
        private Stage(long revision,String digest){this.revision=revision;this.digest=digest;}
        static Stage compare(R80BulkIndex index,List<List<String>> literal,long before,long after)throws IOException{
            if(before<=0||before!=after||before!=index.version()||index.writes()!=0||!index.completeMembershipAvailable())
                throw new IOException("stage revision unconfirmed");
            List<List<String>> expected=index.projection();
            if(!R88Projection.validate(literal,index.scope).equals(expected))throw new IOException("stage roster mismatch");
            return new Stage(before,R88Projection.digest(expected));
        }
    }
    static final class Proof {
        final Stage preAppend,finalStage;
        Proof(Stage preAppend,Stage finalStage){this.preAppend=preAppend;this.finalStage=finalStage;}
        String status(R80BulkIndex index,String digest){
            if(finalStage!=null&&index.writes()==0&&finalStage.revision==index.version()&&finalStage.digest.equals(digest))return "OFFLINE_FINAL_COMPARISON_MATCH";
            if(preAppend!=null)return preAppend.digest.equals(digest)?"PRE_APPEND_ONLY":"PRE_APPEND_DIFFERENT_ROSTER";
            return "UNVERIFIED";
        }
    }
    static Map<String,List<List<String>>> build(R80BulkIndex index,List<List<String>> roster,Proof proof)throws IOException{
        return build(index,roster,proof,false);
    }
    static Map<String,List<List<String>>> build(R80BulkIndex index,List<List<String>> roster,Proof proof,boolean includeHistory)throws IOException{
        if(!index.completeMembershipAvailable())throw new IOException("complete membership unavailable");
        List<List<String>> expected=index.projection();
        if(!R88Projection.validate(roster,index.scope).equals(expected))throw new IOException("roster differs from ledger");
        Map<String,Map<String,Field>> records=new TreeMap<>();
        index.visitLatestFields((key,at,value,invalid,conflict)->{
            String[] p=key.split(":",3);if(p.length!=3||!p[1].startsWith("bulk-"))return;
            String category=p[0],id=p[1].substring(5);
            if(!Arrays.asList("UNITS","SQUADS","SPHERES").contains(category))return;
            if("SQUADS".equals(category)?!id.matches("(?:0|[1-9][0-9]{0,15})-(?:0|[1-9][0-9]{0,15})"):!R90Fast.id(id))return;
            String state=invalid||at<=0||!R73BulkData.validField(category,p[2],value)?"INVALID":conflict?"CONFLICT":OBS;
            records.computeIfAbsent(category+":"+id,k->new TreeMap<>()).put(p[2],new Field(OBS.equals(state)?value:"",state,at>0?Long.toString(at):""));
        });
        Map<String,List<List<String>>> tables=new LinkedHashMap<>();
        List<List<String>> meta=table("key","value"),units=table("copy_id","unit_id","name","rarity","element","level","type","omni_boost","membership","manifest_at"),details=table("copy_id","field","value","state","recorded_at","source"),equipment=table("copy_id","slot","sphere_id","sphere_name_last_recorded","state","assignment_recorded_at","name_recorded_at","name_state"),squads=table("deck_type","number","position","copy_id","unit_name_last_recorded","membership_link","slot_state","slot_recorded_at","leader","leader_state","leader_recorded_at"),sphereCatalog=table("sphere_id","field","value","state","recorded_at");
        tables.put("Metadata",meta);tables.put("Current roster",units);tables.put("Unit details",details);tables.put("Equipment",equipment);tables.put("Squads",squads);tables.put("Sphere catalog",sphereCatalog);
        List<String> m=expected.get(0);int current=Integer.parseInt(m.get(3));
        row(meta,"schema","bf-ai-offline-v1");row(meta,"account_scope",index.scope);row(meta,"membership_count",m.get(3));row(meta,"membership_at",m.get(2));row(meta,"membership_sha256",m.get(4));row(meta,"roster_sha256",R88Projection.digest(expected));
        row(meta,"ledger_revision",index.version()>0?Long.toString(index.version()):"");row(meta,"pre_append_revision",proof.preAppend!=null?Long.toString(proof.preAppend.revision):"");row(meta,"final_revision",proof.finalStage!=null?Long.toString(proof.finalStage.revision):"");row(meta,"comparison_status",proof.status(index,R88Projection.digest(expected)));
        row(meta,"verification_scope","Offline roster comparison only; not a live readback or details verification.");
        row(meta,"freshness","Membership from latest complete manifest. Fields are last recorded changes, not fresh capture or deletion evidence. Squad and sphere lists are not complete membership.");
        Set<String> owned=new HashSet<>();
        for(int i=2;i<current+2;i++)owned.add(expected.get(i).get(0));
        for(int i=2;i<current+2;i++){
            List<String> r=expected.get(i);String id=r.get(0);Map<String,Field> f=records.getOrDefault("UNITS:"+id,Collections.emptyMap());
            List<String> u=new ArrayList<>(r);u.add(m.get(2));units.add(Collections.unmodifiableList(u));
            appendUnitDetails(details,id,f,"");
            Field slots=get(f,"sphere_by_slot"),count=get(f,"sphere_slots");String[] a=OBS.equals(slots.state)?slots.value.split(",",-1):new String[0];
            int n=a.length;if(OBS.equals(count.state)&&count.value.matches("[0-8]"))n=Math.max(n,Integer.parseInt(count.value));
            if(n==0)row(equipment,id,"","","",slots.state,slots.time,"",UNKNOWN);
            for(int j=0;j<n;j++){
                String v=j<a.length?a[j]:"",state=j<a.length?("empty".equals(v)?"LAST_RECORDED_EMPTY":OBS):OBS.equals(slots.state)?UNKNOWN:slots.state;
                String sphere=OBS.equals(state)?v:"";Field name=get(records.getOrDefault("SPHERES:"+sphere,Collections.emptyMap()),"name");
                row(equipment,id,Integer.toString(j+1),sphere,name.value,state,j<a.length||!OBS.equals(slots.state)?slots.time:"",name.time,name.state);
            }
        }
        if(includeHistory){
            row(meta,"historical_copy_count",Integer.toString(expected.size()-current-2));
            row(meta,"historical_fields","Historical copies appear in Unit details with HISTORICAL_ states.");
            for(int i=current+2;i<expected.size();i++){
                String id=expected.get(i).get(0);
                Map<String,Field> fields=records.getOrDefault("UNITS:"+id,Collections.emptyMap());
                appendUnitDetails(details,id,fields,"HISTORICAL_");
            }
        }
        for(Map.Entry<String,Map<String,Field>> e:records.entrySet()){
            String key=e.getKey();Map<String,Field> f=e.getValue();
            if(key.startsWith("SPHERES:")){for(Map.Entry<String,Field> v:f.entrySet())row(sphereCatalog,key.substring(8),v.getKey(),v.getValue().value,v.getValue().state,v.getValue().time);continue;}
            if(!key.startsWith("SQUADS:"))continue;
            String[] id=key.substring(7).split("-");
            for(int pos=1;pos<=10;pos++){
                Field copy=get(f,"slot_"+pos+"_copy_id"),leader=get(f,"slot_"+pos+"_leader");
                String link=OBS.equals(copy.state)?owned.contains(copy.value)?"IN_MANIFEST":"NOT_IN_MANIFEST":UNKNOWN;
                Field name=get(records.getOrDefault("UNITS:"+copy.value,Collections.emptyMap()),"name");
                boolean linked=OBS.equals(copy.state)&&OBS.equals(leader.state)&&copy.time.equals(leader.time);
                row(squads,id[0],id[1],Integer.toString(pos),copy.value,name.value,link,copy.state,copy.time,linked?leader.value:"",linked?OBS:OBS.equals(leader.state)?"UNLINKED_LAST_RECORDED":leader.state,leader.time);
            }
        }
        for(Map.Entry<String,List<List<String>>> e:tables.entrySet())e.setValue(Collections.unmodifiableList(e.getValue()));
        return Collections.unmodifiableMap(tables);
    }
}
