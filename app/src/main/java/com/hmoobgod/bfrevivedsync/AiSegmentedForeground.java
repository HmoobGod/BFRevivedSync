package com.hmoobgod.bfrevivedsync;

import android.content.Context;
import java.io.File;
import java.io.IOException;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;

/** Disposable native lifecycle adapter. The caller owns the same storage lock
 * as legacy foreground publication. No real workbook can opt in to this writer. */
final class AiSegmentedForeground {
    private final Context context;
    private final GoogleSheetsTransport transport;
    private final String tracker,scope;
    private final ProvisionalCheckpointFile intent,source,index;
    private final AiStageFileJournal journal;
    private final File planFile;
    AiSegmentedForeground(Context context,GoogleSheetsTransport transport,String tracker,String scope)throws IOException{
        require(TrackerBinding.PRIVATE_ACCEPTANCE&&transport.segmentedLifecycleFixture()&&transport.targets(tracker)&&TrackerBinding.APPROVED.equals(tracker)&&R74BulkDelta.validScope(scope),"segmented lifecycle fixture binding");
        this.context=context.getApplicationContext();this.transport=transport;this.tracker=tracker;this.scope=scope;
        intent=ProvisionalCheckpointFile.segmentedIntent(context);source=ProvisionalCheckpointFile.segmentedSource(context);index=ProvisionalCheckpointFile.bulkIndex(context);
        planFile=new File(context.getNoBackupFilesDir(),"ai-segmented-plan-v1.bin");journal=new AiStageFileJournal(new File(context.getNoBackupFilesDir(),"ai-segmented-journal-v1.json"));
        transport.indexCheckpoint(index);
        // Also reconnect after a fresh process/resume. No new remote operation.
        transport.segmentedChangeStores(store(ProvisionalCheckpointFile.changeJournal(context)),store(ProvisionalCheckpointFile.changeReceipt(context)));

    }
    private static R191ChangeJournal.Store store(ProvisionalCheckpointFile file){
        return new R191ChangeJournal.Store(){
            public byte[] read()throws IOException{return file.read();}
            public void write(byte[] bytes)throws IOException{file.write(bytes);}
        };
    }
    static String pendingScope(Context context,String tracker)throws IOException{
        byte[] bytes=ProvisionalCheckpointFile.segmentedIntent(context).read();if(bytes==null)return null;
        AiSegmentedIntent i=AiSegmentedIntent.decode(bytes);require(TrackerBinding.PRIVATE_ACCEPTANCE&&tracker.equals(i.tracker)&&TrackerBinding.APPROVED.equals(tracker),"segmented pending tracker differs");return i.scope;
    }
    static void clearPrivateState(Context context)throws IOException{
        require(TrackerBinding.PRIVATE_ACCEPTANCE,"segmented fixture cleanup only");
        ProvisionalCheckpointFile.segmentedIntent(context).delete();ProvisionalCheckpointFile.segmentedSource(context).delete();
        new AiStageFileJournal(new File(context.getNoBackupFilesDir(),"ai-segmented-journal-v1.json")).clear();
        File f=new File(context.getNoBackupFilesDir(),"ai-segmented-plan-v1.bin");require(!f.exists()||f.delete(),"segmented plan cleanup");
    }
    private void cleanRetired()throws IOException{
        // No remote mutation is possible before the intent is installed.
        // On successful completion we clear the intent only after final proof
        // and a complete journal. A leftover pending journal is never discarded.
        require(intent.read()==null,"segmented intent still pending");
        AiStagedPublisher.Progress progress=journal.load();
        if(progress!=null){
            AiCompactPublication.Plan plan=AiCompactRecovery.load(planFile,progress,true);
            require(!progress.pending&&progress.next==plan.total(),"segmented orphan journal unresolved");
            journal.clear();
        }
        require(!planFile.exists()||planFile.delete(),"segmented retired plan cleanup");source.delete();
    }
    private void saveReceipt(String pointer,long revision,String retained)throws IOException{
        ProvisionalCheckpointFile receipt=ProvisionalCheckpointFile.aiStageReceipt(context);
        if(!retained.isEmpty())receipt.write(digest(encode(java.util.Arrays.asList(tracker,scope,revision,pointer,retained))).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        else receipt.delete();
    }
    boolean resume()throws IOException{
        byte[] saved=intent.read();if(saved==null)return false;
        AiSegmentedIntent binding=AiSegmentedIntent.decode(saved);byte[] checkpoint=source.read();binding.bind(tracker,scope,checkpoint);
        AiStagedPublisher.Progress progress=journal.load();if(progress==null)progress=binding.initial();
        AiCompactPublication.Plan plan=AiCompactRecovery.load(planFile,progress,true);binding.bindPlan(plan);
        // The write session retains a verified source index. End its lifetime
        // before decoding the receipt-refresh index at production scale.
        try(AiStageSheetsBackend.CompactWriteSession session=transport.compactForegroundFixture(planFile.getParentFile(),plan.pointerChunk.sheet,checkpoint,scope,plan.candidate)){
            AiCompactPublication.publishObserved(plan,session,journal);
        }
        AiStagedPublisher.Progress done=journal.load();require(done!=null&&!done.pending&&done.next==plan.total()&&plan.fingerprint.equals(done.plan),"segmented completion not verified");
        R80BulkIndex.LocalCheckpoint verified=new R80BulkIndex.LocalCheckpoint(checkpoint,tracker,scope);
        transport.bindSegmentedChanges(verified.index,plan.pointer,plan.candidate,done.revision);
        String retained=transport.retainSegmentedAfterAi(verified,done.revision);
        // No success cache if the optional index refresh failed. The
        // remote publication is already exact; the next run re-proves it.
        saveReceipt(plan.pointer,done.revision,retained);
        intent.delete();journal.clear();
        require(!planFile.exists()||planFile.delete(),"segmented completed plan cleanup");source.delete();return true;
    }
    String publishLatest()throws IOException{
        String unchanged=prepareLatest();
        if(unchanged!=null)return unchanged;
        // Drop the preview plan and checkpoint stack frame before resume
        // loads its durable copy. No proof or remote operation is skipped.
        require(resume(),"segmented intent disappeared");return "All eight AI tables verified.";
    }
    private String prepareLatest()throws IOException{
        require(intent.read()==null,"segmented pending publication must reconcile first");cleanRetired();
        byte[] checkpoint=index.read();require(checkpoint!=null,"verified segmented checkpoint unavailable");
        GoogleSheetsTransport.SegmentedReceipt unchanged=transport.verifySegmentedUnchanged(planFile.getParentFile(),checkpoint,scope);
        if(unchanged!=null){saveReceipt(unchanged.pointer,unchanged.revision,unchanged.checkpoint);return "AI tables unchanged and verified.";}
        AiCompactPublication.Plan plan=transport.previewSegmented(planFile.getParentFile(),checkpoint,scope);
        // previewSegmented already decoded the source checkpoint, verified
        // its projection and bound the candidate revision to that exact source.
        // Avoid decoding the entire index once more just to obtain its version.
        long sourceRevision=AiCompactBundle.num(plan.candidate.get("source_revision"));
        AiSegmentedIntent binding=new AiSegmentedIntent(tracker,scope,digest(checkpoint),plan.fingerprint,sourceRevision,plan.base.revision);
        binding.bindPlan(plan);
        // Persist exact source and immutable plan before installing intent.
        // The shared observed publisher fsyncs its journal before any POST.
        source.write(checkpoint);AiCompactRecovery.save(planFile,plan);intent.write(binding.encode());
        return null;
    }
}
