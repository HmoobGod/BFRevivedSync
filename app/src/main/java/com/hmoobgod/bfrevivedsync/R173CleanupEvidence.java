package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;

/** Read-only evidence, never an admission ticket for deletion or publication. */
final class R173CleanupEvidence {
    static final String SCHEMA="bf-cleanup-evidence-v1";
    static final int MAX_METADATA=4*1024*1024;
    static final Set<String> FLAGS=Collections.unmodifiableSet(new TreeSet<>(Arrays.asList(
        "foreground_enabled","background_enabled","background_unfinished","append_receipt",
        "projection_receipt","legacy_intent","legacy_source","legacy_journal_pending",
        "segmented_state","stage_temp","atomic_file_unsettled")));
    static final class Grid {
        final int id,rows,cols; final String owner;
        Grid(int id,int rows,int cols,String owner){this.id=id;this.rows=rows;this.cols=cols;this.owner=owner;}
        List<Object> fields(){return Arrays.asList(id,rows,cols,owner);}
    }
    static final class Observation {
        final long revision; final int pointerId; final String pointer,metadata;
        final List<Grid> grids;final Set<Integer> active;
        Observation(long revision,int pointerId,String pointer,String metadata,List<Grid> grids,Set<Integer> active){
            this.revision=revision;this.pointerId=pointerId;this.pointer=pointer;this.metadata=metadata;
            this.grids=new ArrayList<>(grids);this.active=new TreeSet<>(active);
        }
        List<List<Object>> layout()throws IOException{List<List<Object>> rows=new ArrayList<>();for(Grid g:grids){require(g!=null&&g.owner!=null,"cleanup grid identity");rows.add(g.fields());}rows.sort(Comparator.comparingInt(r->(Integer)r.get(0)));return rows;}
    }
    static byte[] report(String tracker,String packageName,int version,Observation a,Observation b,Map<String,Boolean> first,Map<String,Boolean> last)throws IOException{
        require(TrackerTarget.isId(tracker)&&packageName!=null&&!packageName.isEmpty()&&version>0&&a.revision>0&&a.revision==b.revision&&a.pointerId==b.pointerId&&a.pointer!=null&&!a.pointer.isEmpty()&&a.pointer.equals(b.pointer)&&a.metadata!=null&&!a.metadata.isEmpty()&&a.metadata.getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=MAX_METADATA&&a.metadata.equals(b.metadata)&&a.layout().equals(b.layout())&&a.active.equals(b.active),"cleanup evidence observation moved");
        require(first.keySet().equals(FLAGS)&&first.equals(last)&&!first.containsValue(null),"cleanup local state unavailable or moved");
        require(a.active.size()==8&&!a.active.contains(a.pointerId),"cleanup active coverage");
        Set<Integer> seen=new HashSet<>();List<Integer> candidates=new ArrayList<>();long used=0,reclaim=0;boolean pointerFound=false;
        for(Grid g:a.grids){require(g!=null&&g.id>=0&&g.rows>0&&g.cols>0&&seen.add(g.id)&&g.owner!=null,"cleanup grid identity");
            require(g.owner.equals("manual")||g.owner.equals("pointer")||g.owner.matches("stage:[A-Za-z0-9_-]{1,64}"),"cleanup grid role");
            used=AiWorkbookCapacity.addGrid(used,g.rows,g.cols);
            if(g.owner.equals("pointer")){require(!pointerFound&&g.id==a.pointerId&&g.rows==1&&g.cols==1,"cleanup pointer ownership");pointerFound=true;}
            if(a.active.contains(g.id))require(g.owner.startsWith("stage:"),"cleanup active ownership");
            else if(g.owner.startsWith("stage:")){candidates.add(g.id);reclaim=AiWorkbookCapacity.addGrid(reclaim,g.rows,g.cols);}
        }
        require(pointerFound&&seen.containsAll(a.active),"cleanup active identity");AiWorkbookCapacity.require(used,0);Collections.sort(candidates);
        Map<String,Object> out=new TreeMap<>();out.put("schema",SCHEMA);out.put("tracker",tracker);out.put("package_name",packageName);out.put("version_code",version);out.put("observed_revision",a.revision);out.put("pointer_id",a.pointerId);out.put("pointer",a.pointer);out.put("pointer_sha256",digest(a.pointer.getBytes(java.nio.charset.StandardCharsets.UTF_8)));out.put("grids",a.layout());out.put("active_ids",new ArrayList<>(a.active));out.put("candidate_ids",candidates);out.put("allocated_cells",used);out.put("candidate_cells",reclaim);out.put("local_flags",new TreeMap<>(first));out.put("native_metadata_json",a.metadata);out.put("native_ownership_verified",true);out.put("pending_state_verified","com.hmoobgod.bfrevivedsync".equals(packageName)&&!first.containsValue(true));
        for(String key:Arrays.asList("native_dependencies_verified","archive_content_equality_verified","delete_authorized","write_authorized"))out.put(key,false);
        return encode(out);
    }
}
