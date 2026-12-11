package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;
import static com.hmoobgod.bfrevivedsync.AiCompactBundle.*;
import static com.hmoobgod.bfrevivedsync.AiCompactDetails.Rows;

/** Allocation plan for the existing private observed-revision writer. All
 * retained grids stay intact. Target logical rows come from a verified source
 * checkpoint; the fixture publisher independently checks every digest. */
final class AiPackedPlanner {
    private static Map<String,Object> obj(Object... kv){Map<String,Object> m=new TreeMap<>();for(int i=0;i<kv.length;i+=2)m.put((String)kv[i],kv[i+1]);return m;}
    private static Rows memory(List<List<String>> data){return (start,n,sink)->{for(int i=start;i<start+n;i++)sink.row(data.get(i));};}
    private static boolean same(Map<?,?> old,int n,int w,String sha){return old!=null&&((Number)old.get("rows")).intValue()==n&&((Number)old.get("cols")).intValue()==w&&sha.equals(old.get("sha256"));}
    static AiCompactPublication.Plan plan(AiPackedBundle.Proof prior,Observation base,Map<String,List<List<String>>> target,String generation,long revision)throws IOException{
        require(prior!=null&&prior.segments==null&&base!=null&&base.pointer.equals(prior.observed.pointer)&&base.grids.equals(prior.observed.grids)&&base.revision>=prior.observed.revision,"packed prior observation changed");
        require(generation!=null&&generation.matches("[A-Za-z0-9_-]{1,64}")&&!generation.equals(prior.generation)&&revision>prior.revision&&revision<=base.revision,"packed planning context");
        require(target!=null&&target.keySet().equals(new HashSet<>(NAMES)),"packed target coverage");
        String owner="stage:"+generation;for(Grid g:base.grids.values())require(!owner.equals(g.owner),"packed generation already allocated");
        Map<Grid,Rows> staged=new LinkedHashMap<>();int[] id={Collections.max(base.grids.keySet())};
        class Allocation {
            long cells=0;
            Map<String,Object> add(List<List<String>> data,int width,String sha)throws IOException{
                require(id[0]<Integer.MAX_VALUE,"packed grid id exhausted");Grid grid=new Grid(++id[0],data.size(),width,owner);
                cells=AiWorkbookCapacity.addGrid(cells,grid.rows,grid.cols);AiWorkbookCapacity.require(base.cells,cells);
                staged.put(grid,memory(data));return obj("sheetId",grid.id,"rows",grid.rows,"cols",grid.cols,"owner",grid.owner,"sha256",sha);
            }
        }
        Allocation alloc=new Allocation();Map<String,String> metadata=new HashMap<>();List<Object> refs=new ArrayList<>();
        for(String name:new TreeSet<>(target.keySet())){
            if(AiPackedBundle.DETAIL.equals(name))continue;List<List<String>> rows=target.get(name);require(rows!=null&&!rows.isEmpty()&&rows.get(0)!=null,"packed direct table");int width=rows.get(0).size();
            require(width>0&&width<=128&&(long)rows.size()*width<=AiCompactDetails.MAX_CELLS,"packed direct shape");
            List<List<String>> copy=new ArrayList<>(rows.size());for(List<String> r:rows){require(r!=null&&r.size()==width,"packed direct row");for(Object cell:r)require(literal(cell),"packed direct literal");copy.add(Collections.unmodifiableList(new ArrayList<>(r)));}
            if("Metadata".equals(name)){require(width==2&&copy.get(0).equals(Arrays.asList("key","value")),"metadata header");for(List<String> r:copy.subList(1,copy.size()))require(metadata.put(r.get(0),r.get(1))==null,"metadata duplicate");}
            String sha=AiStagePlan.tableDigest(copy);Map<?,?> previous=prior.tables.get(name);if(same(previous,copy.size(),width,sha))refs.add(previous);else {Map<String,Object> ref=alloc.add(copy,width,sha);ref.put("name",name);refs.add(ref);}
        }
        AiPackedDetails.Packed packed=AiPackedDetails.pack(target.get(AiPackedBundle.DETAIL));Map<?,?> physical=same(prior.physical,packed.rows.size(),3,packed.physicalSha)?prior.physical:alloc.add(packed.rows,3,packed.physicalSha);
        refs.add(obj("name",AiPackedBundle.DETAIL,"rows",packed.logicalRows,"cols",6,"sha256",packed.logicalSha,"storage","packed"));
        require(validHash(metadata.get("membership_sha256"))&&validHash(metadata.get("roster_sha256")),"metadata source proof");
        Map<String,Object> candidate=obj("schema",AiPackedBundle.VERSION,"generation",generation,"proof_scope","OFFLINE_SYNTHETIC_ONLY","source_revision",revision,"source_sha256",base.source,"membership_sha256",metadata.get("membership_sha256"),"roster_sha256",metadata.get("roster_sha256"),"tables",refs,"packed_details",physical);
        return new AiCompactPublication.Plan(prior,base,candidate,staged);
    }
}
