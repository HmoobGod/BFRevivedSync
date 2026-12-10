package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;
import static com.hmoobgod.bfrevivedsync.AiCompactDetails.*;

/** Bounded private patch emission from the exact planned target ranges.
 * Never sends a POST. A changed target or incomplete patch is refused before return. */
final class AiCompactPatch {
    static AiCompactSpool emit(File privateDir, Planned plan, Rows target,
            Map<String,Rows> previous, String alias) throws IOException {
        require(plan!=null && target!=null && previous!=null && alias!=null,"patch inputs");
        Map<String,Rows> sources=new HashMap<>(previous);
        require(!sources.containsKey(alias),"patch alias already present");
        if(plan.patchRows==0){
            require(plan.patchGroups.isEmpty() && !plan.state.sources.containsKey(alias),"empty patch shape");
            verify(plan.state,sources,plan.state.receipt(),plan.state.pointer,plan.state.source,plan.state.revision,null);
            return null;
        }
        Source expected=plan.state.sources.get(alias);
        require(expected!=null && expected.rows==plan.patchRows,"patch source shape");
        List<Group> groups=plan.patchGroups;
        int[] offsets=new int[groups.size()+1];
        int priorEnd=0;
        for(int i=0;i<groups.size();i++){
            Group g=groups.get(i);
            require(g.source.equals("target") && g.count>0 && g.count<=MAX_GROUP_ROWS && g.start>=priorEnd
                    && (long)g.start+g.count<=plan.state.rows && validHash(g.sha),"patch range shape");
            priorEnd=g.start+g.count;
            offsets[i+1]=offsets[i]+g.count;
        }
        require(offsets[groups.size()]==plan.patchRows,"patch range coverage");
        AiCompactSpool spool=AiCompactSpool.captureRows(privateDir,expected,(start,count,sink)->{
            int at=start,end=start+count;
            while(at<end){
                int i=Arrays.binarySearch(offsets,at);
                if(i<0)i=-i-2;
                Group g=groups.get(i);
                int n=Math.min(end-at,offsets[i+1]-at);int[] read={0};
                target.read(g.start+at-offsets[i],n,row->{
                    require(read[0]++<n,"patch page overflow");
                    sink.row(row);
                });
                require(read[0]==n,"patch page incomplete");
                at+=n;
            }
        });
        boolean success=false;
        try{
            sources.put(alias,spool);
            verify(plan.state,sources,plan.state.receipt(),plan.state.pointer,plan.state.source,plan.state.revision,null);
            success=true;return spool;
        }finally{if(!success)spool.close();}
    }
}
