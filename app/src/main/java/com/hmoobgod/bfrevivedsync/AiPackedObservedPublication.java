package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.require;
import static com.hmoobgod.bfrevivedsync.AiCompactBundle.Observation;
import static com.hmoobgod.bfrevivedsync.AiCompactPublication.*;

/** Private packed-only adaptation of the established foreground batch protocol.
 * Inactive data batches are not publication: exact source and complete candidate
 * proofs gate allocation, recovery and both sides of the pointer commit. Between
 * those boundaries every batch checks the old pointer, layout and exact cells.
 * A coalesced version alone never confirms a write. */
final class AiPackedObservedPublication {
    static List<AiStagePlan.Chunk> batch(Plan p,int first,int exact)throws IOException{
        require(first>0&&first<p.total()-1&&exact>=0&&exact<=AiStagePlan.BATCH_CHUNKS,"packed batch start");
        List<AiStagePlan.Chunk> chunks=new ArrayList<>();int cells=0,bytes=0;
        for(int i=first;i<p.total()-1&&chunks.size()<(exact==0?AiStagePlan.BATCH_CHUNKS:exact);i++){
            AiStagePlan.Chunk c=p.chunk(i);int n=c.rows.size()*c.width(),length=c.rawBytes().length;
            if(cells+n>AiStagePlan.BATCH_CELLS||bytes+length>AiStagePlan.BATCH_RAW_BYTES)break;
            chunks.add(c);cells+=n;bytes+=length;
        }
        require(!chunks.isEmpty()&&(exact==0||chunks.size()==exact),"packed batch bound");
        AiStagePlan.rawBatch(chunks);return chunks;
    }
    private static void matchAll(Backend b,List<AiStagePlan.Chunk> chunks,boolean blank)throws IOException{
        b.compareBatch(chunks,blank);
    }
    private static int resolve(Backend b,List<AiStagePlan.Chunk> chunks)throws IOException{
        boolean committed=true,untouched=true;
        // One exact observation per pending range, not two independent reads.
        // A mixed response cannot be classified as an atomic batch outcome.
        for(AiStagePlan.Chunk c:chunks){
            int[] n={0};boolean[] equal={true},blank={true};
            b.rows(c.sheet).read(c.start,c.rows.size(),row->{
                require(n[0]<c.rows.size()&&row!=null&&row.size()==c.width(),"pending packed shape");
                for(Object cell:row)require(AiStageJson.literal(cell),"pending packed literal");
                equal[0]&=row.equals(c.rows.get(n[0]++));
                for(String cell:row)blank[0]&=cell.isEmpty();
            });
            require(n[0]==c.rows.size(),"pending packed row count");committed&=equal[0];untouched&=blank[0];
        }
        if(committed)return chunks.size();if(untouched)return 0;
        throw new IOException("Pending AI batch differs from both complete outcomes");
    }
    // Group the confirmed prefix and blank tail separately, retaining exact
    // range comparison. The pending range was already classified in this same
    // stable observation and need not be read again.
    static void packedPrefix(Plan p,Backend b,int next,int skipStart,int skipCount)throws IOException{
        require(next>=1&&next<=p.total()-1&&skipCount>=0&&(skipCount==0||(skipStart>=1&&skipStart+skipCount<=p.total()-1)),"packed prefix cursor");
        int i=1;
        while(i<p.total()-1){
            if(skipCount>0&&i>=skipStart&&i<skipStart+skipCount){i=skipStart+skipCount;continue;}
            boolean blank=i>=next;int end=blank?p.total()-1:next;
            if(skipCount>0&&i<skipStart)end=Math.min(end,skipStart);
            List<AiStagePlan.Chunk> group=new ArrayList<>();int cells=0;
            while(i<end&&group.size()<2){
                AiStagePlan.Chunk c=p.chunk(i);int n=c.rows.size()*c.width();
                if(!group.isEmpty()&&cells+n>AiStagePlan.BATCH_CELLS)break;
                group.add(c);cells+=n;i++;
            }
            require(!group.isEmpty(),"packed prefix coverage");matchAll(b,group,blank);
        }
    }
    static void publish(Plan p,Backend b,AiStagedPublisher.Journal journal)throws IOException{
        requireDomain(p,b);
        require(AiSegmentedBundle.isPacked(p.candidate.get("schema"))&&b.packedBatchSupported(),"packed batch backend");
        AiStagedPublisher.Progress j=journal.load();
        boolean fresh=j==null;Observation initial=null;
        if(fresh){initial=observe(p,b,p.base.revision,a->{layout(p,a,false,false);});j=new AiStagedPublisher.Progress(p.fingerprint,0,initial.revision,false);journal.save(j);}
        validateObservedCursor(p,j);final AiStagedPublisher.Progress saved=j;final int[] recovered={j.next};
        Observation resumed=fresh?initial:observe(p,b,j.revision,o->{
            recovered[0]=saved.next;
            if(saved.next==p.total()){layout(p,o,true,true);candidate(p,b,o,false);return;}
            if(saved.next==0){
                if(saved.pending&&hasAllocation(p,o)){layout(p,o,true,false);packedPrefix(p,b,1,0,0);candidate(p,b,o,true);recovered[0]=1;}
                else layout(p,o,false,false);
                return;
            }
            boolean pointer=saved.next==p.total()-1,published=pointer&&saved.pending&&p.pointer.equals(o.pointer);
            layout(p,o,true,published);
            if(published){candidate(p,b,o,false);recovered[0]=p.total();return;}
            if(saved.pending&&!pointer)recovered[0]+=resolve(b,batch(p,saved.next,saved.pendingCount));
            packedPrefix(p,b,recovered[0],saved.next,saved.pending&&!pointer?saved.pendingCount:0);candidate(p,b,o,pointer?false:true);
        });
        int next=recovered[0];long revision=resumed.revision;boolean retry=saved.pending&&next==saved.next;
        if(!retry)journal.save(new AiStagedPublisher.Progress(p.fingerprint,next,revision,false));
        // This stable observation already proved the complete published bundle.
        if(next==p.total())return;
        while(next<p.total()){
            final int i=next;final long minimum=revision;final boolean repairing=retry;
            final boolean alloc=i==0,pointer=i==p.total()-1;
            final List<AiStagePlan.Chunk> chunks=alloc?Collections.emptyList():pointer?Collections.singletonList(p.pointerChunk):batch(p,i,repairing?saved.pendingCount:0);
            final int count=alloc?1:chunks.size();
            Observation before=observe(p,b,minimum,alloc||pointer||repairing,o->{
                layout(p,o,!alloc,false);
                if(alloc)candidate(p,b,o,true);
                else if(pointer)candidate(p,b,o,false);
                else {if(repairing){packedPrefix(p,b,i,0,0);candidate(p,b,o,true);}matchAll(b,chunks,true);}
            });
            journal.save(new AiStagedPublisher.Progress(p.fingerprint,i,before.revision,count));fence(before,b.inspect());
            if(alloc)b.allocate(p.additions);else if(pointer)b.write(p.pointerChunk);else b.writeBatch(chunks);
            Observation after=observe(p,b,before.revision,alloc||pointer,o->{
                layout(p,o,true,pointer);
                if(alloc)packedPrefix(p,b,1,0,0);else if(pointer)candidate(p,b,o,false);else matchAll(b,chunks,false);
            });
            next+=count;revision=after.revision;retry=false;journal.save(new AiStagedPublisher.Progress(p.fingerprint,next,revision,false));
        }
        // Pointer post-write stable proof is the final remote proof.
    }
}
