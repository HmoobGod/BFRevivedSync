package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;
import static com.hmoobgod.bfrevivedsync.AiCompactBundle.*;
import static com.hmoobgod.bfrevivedsync.AiSegmentedBundle.*;
import static com.hmoobgod.bfrevivedsync.AiCompactDetails.Rows;

/** Deterministic immutable v5 planning. Reuse requires exact equality, not
 * only a matching digest. No deletion, overwrite or production entry point. */
final class AiSegmentedPlanner {
    private static Rows memory(List<List<String>> data){return (start,n,sink)->{for(int i=start;i<start+n;i++)sink.row(data.get(i));};}
    static AiCompactPublication.Plan plan(AiPackedBundle.Proof prior,Observation base,Backend b,Map<String,List<List<String>>> target,String generation,long revision)throws IOException{
        require(prior!=null&&prior.foreground==b.foregroundSchema()&&base!=null&&base.same(b.inspect())&&base.pointer.equals(prior.observed.pointer)&&base.grids.equals(prior.observed.grids)&&base.revision>=prior.observed.revision,"segmented prior observation changed");
        require(generation!=null&&generation.matches("[A-Za-z0-9_-]{1,64}")&&!generation.equals(prior.generation)&&revision>prior.revision&&revision<=base.revision,"segmented planning context");
        require(target!=null&&target.keySet().equals(new HashSet<>(NAMES)),"segmented target coverage");
        String owner="stage:"+generation;for(Grid g:base.grids.values())require(!owner.equals(g.owner),"segmented generation already allocated");
        Map<String,List<Map<?,?>>> candidates=new TreeMap<>();if(prior.segments!=null)candidates.putAll(prior.segments);else{
            for(Map.Entry<String,Map<?,?>> e:prior.tables.entrySet())if(!AiPackedBundle.DETAIL.equals(e.getKey())){Map<Object,Object> ref=new HashMap<>(e.getValue());ref.remove("name");candidates.put(e.getKey(),Collections.singletonList(ref));}
            if(prior.physical!=null)candidates.put(PACKED,Collections.singletonList(prior.physical));
        }
        AiPackedDetails.Packed packed=AiPackedDetails.pack(target.get(AiPackedBundle.DETAIL));Map<String,List<Map<?,?>>> refs=new TreeMap<>();Map<Grid,Rows> staged=new LinkedHashMap<>();Set<Integer> used=new HashSet<>();Map<Grid,List<List<String>>> retained=new LinkedHashMap<>();Set<Grid> packedRetained=new HashSet<>();int id=Collections.max(base.grids.keySet());long added=0;
        for(String name:PHYSICAL){List<Map<?,?>> out=new ArrayList<>();refs.put(name,out);List<List<String>> data=PACKED.equals(name)?packed.rows:target.get(name);
            for(List<List<String>> part:split(data)){int n=part.size(),w=part.get(0).size();String sha=AiStagePlan.tableDigest(part);Map<?,?> selected=null;
                for(Map<?,?> old:candidates.getOrDefault(name,Collections.emptyList())){int sid=integer(old.get("sheetId"));if(used.contains(sid)||integer(old.get("rows"))!=n||integer(old.get("cols"))!=w||!sha.equals(old.get("sha256")))continue;
                    Grid g=base.grids.get(sid);require(g!=null&&g.rows==n&&g.cols==w&&g.owner.equals(old.get("owner")),"segment reuse identity");
                    // A digest is only a provisional allocation choice. Delay
                    // literal equality reads until the entire capacity fits.
                    retained.put(g,part);if(PACKED.equals(name))packedRetained.add(g);selected=old;break;
                }
                if(selected==null){require(id<Integer.MAX_VALUE,"segment id exhausted");Grid g=new Grid(++id,n,w,owner);added=AiWorkbookCapacity.addGrid(added,n,w);AiWorkbookCapacity.require(base.cells,added);staged.put(g,memory(part));selected=entry(g,sha);}
                require(used.add(integer(selected.get("sheetId")))&&used.size()<=MAX_SEGMENTS,"segment alias or cap");out.add(selected);
            }
        }
        // No remote retained-row reads on a capacity refusal. All retained
        // segments still require exact literal equality before a plan exists.
        for(Map.Entry<Grid,List<List<String>>> e:retained.entrySet()){
            Grid g=e.getKey();List<List<String>> part=e.getValue();Rows reader=b.rows(g.id);int[] seen={0};boolean[] equal={true};
            // Preserve the existing packed/direct page bounds.
            for(int start=0;start<g.rows;){int len=Math.min(g.rows-start,Math.min(packedRetained.contains(g)?64:AiStagePlan.MAX_ROWS,AiStagePlan.MAX_CELLS/g.cols)),end=start+len;
                reader.read(start,len,row->{require(seen[0]<end&&row!=null&&row.size()==g.cols,"reuse range shape");equal[0]&=row.equals(part.get(seen[0]++));});require(seen[0]==end,"reuse range count");start=end;}
            require(equal[0],"retained segment differs from verified candidate");
        }
        Map<String,String> meta=new HashMap<>();for(List<String> row:target.get("Metadata"))require(row.size()==2&&meta.put(row.get(0),row.get(1))==null,"segmented metadata");
        List<Object> tables=new ArrayList<>();for(String name:new TreeSet<>(NAMES)){List<List<String>> r=target.get(name);tables.add(obj("name",name,"rows",r.size(),"cols",r.get(0).size(),"sha256",AiPackedBundle.DETAIL.equals(name)?packed.logicalSha:AiStagePlan.tableDigest(r)));}
        require(validHash(meta.get("membership_sha256"))&&validHash(meta.get("roster_sha256"))&&base.same(b.inspect()),"segmented source metadata or observation moved");
        Map<String,Object> candidate=obj("schema",prior.foreground?AiSegmentedBundle.LIVE_VERSION:AiSegmentedBundle.VERSION,"generation",generation,"proof_scope",prior.foreground?"FOREGROUND_CONFIRMED_LEDGER":"OFFLINE_SYNTHETIC_ONLY","source_revision",revision,"source_sha256",base.source,"membership_sha256",meta.get("membership_sha256"),"roster_sha256",meta.get("roster_sha256"),"tables",tables,"segments",refs);
        return new AiCompactPublication.Plan(prior,base,candidate,staged);
    }
}
