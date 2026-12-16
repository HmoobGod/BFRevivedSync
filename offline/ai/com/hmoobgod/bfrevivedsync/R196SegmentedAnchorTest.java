package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiCompactBundle.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;
import static com.hmoobgod.bfrevivedsync.AiCompactBundleTest.*;

/** Exact source selection, genuine Java segmented planning and logical proof.
 * Fictional ledger and simulator only, not Android/native acceptance. */
public final class R196SegmentedAnchorTest {
    static Map<String,Object> descriptor(int n){
        return AiSegmentedBundle.obj("schema",AiSegmentedBundle.LIVE_VERSION,"tables",Collections.singletonList(AiSegmentedBundle.obj("name","Metadata","rows",n,"cols",2)));
    }
    static Map<String,Object> observation(AiPackedBatchTest.Remote r,List<List<String>> metadata,long version)throws IOException{
        List<Object> grids=new ArrayList<>();for(Grid g:r.inspect().grids.values())grids.add(Arrays.asList(g.id,g.rows,g.cols,g.owner));
        return AiSegmentedBundle.obj("pointer",r.pointer,"metadata",metadata,"grids",grids,"revision",version);
    }
    public static void main(String[] args)throws Exception{
        List<List<String>> base=R190ChangeIndexTest.capture(100,"150",2),suffix=R190ChangeIndexTest.capture(101,"151",3),all=new ArrayList<>(base);all.addAll(suffix);
        R80BulkIndex prior=R190ChangeIndexTest.index(base,10),current=R190ChangeIndexTest.index(all,11);
        for(R80BulkIndex i:Arrays.asList(prior,current))i.projectionProof(R88Projection.digest(i.projection()));
        Map<String,List<List<String>>> old=AiInventorySnapshot.foregroundTables(prior),target=AiInventorySnapshot.foregroundTables(current),legacy=AiInventorySnapshot.verifiedTables(current);
        int n=legacy.get("Metadata").size();
        check(AiInventorySnapshot.compactSourceTables(current,descriptor(n)).equals(legacy));
        check(AiInventorySnapshot.compactSourceTables(current,descriptor(n+3)).equals(target));
        refuse(()->AiInventorySnapshot.compactSourceTables(current,descriptor(n+1)));
        Map<String,Object> bad=descriptor(n);bad.put("tables",Arrays.asList(AiSegmentedBundle.obj("name","Metadata","rows",n,"cols",2),AiSegmentedBundle.obj("name","Metadata","rows",n+3,"cols",2)));
        refuse(()->AiInventorySnapshot.compactSourceTables(current,bad));
        for(String name:NAMES)if(!"Metadata".equals(name))check(legacy.get(name).equals(target.get(name)));
        check(target.get("Metadata").contains(Arrays.asList("ledger_history_sha256",current.historyDigestHex())));
        AiPackedBatchTest.Remote r=new AiPackedBatchTest.Remote(old);r.revision=10;r.old.put("source_revision",10);r.old.put("proof_scope","FOREGROUND_CONFIRMED_LEDGER");r.foregroundSchema=true;for(List<String> row:old.get("Metadata"))if(Arrays.asList("membership_sha256","roster_sha256").contains(row.get(0)))r.old.put(row.get(0),row.get(1));r.pointer=text(r.old);
        // Remote grid 1 is fictional filler: use an independently identified
        // ledger-shaped grid for the cross-language anchor-only fixture.
        r.grids.put(1,new Grid(1,200000,12,"manual"));
        AiPackedBundle.Proof proof=AiPackedBundle.verify(r.old,r);
        Map<String,Object> before=observation(r,old.get("Metadata"),10);
        r.source=hex('e');r.revision=11;r.decoder=AiPackedPublicationTest.decoder(target.get("Unit details"));
        AiCompactPublication.Plan p=AiSegmentedPlanner.plan(proof,r.inspect(),r,target,"r196-anchor",11);
        check(r.writes==0&&r.alloc==0);
        AiSegmentedPublicationTest.materialize(p,r);check(AiPackedBundle.verify(p.candidate,r).foreground);
        check(AiInventorySnapshot.compactSourceTables(current,p.candidate).equals(target));
        // R224 negative-only prefilter: real current projection digest is the
        // same value committed by the logical metadata and pointer.
        String roster=R88Projection.digest(current.projection()),member=current.projection().get(0).get(4);
        check(AiSegmentedBundle.mayMatchRoster(p.candidate,member,roster));
        check(!AiSegmentedBundle.mayMatchRoster(p.candidate,prior.projection().get(0).get(4),R88Projection.digest(prior.projection())));
        check(!AiSegmentedBundle.mayMatchRoster(p.candidate,member,hex('0')));
        check(!AiSegmentedBundle.mayMatchRoster(p.candidate,hex('0'),roster));
        refuse(()->AiSegmentedBundle.mayMatchRoster(Collections.emptyMap(),member,roster));
        refuse(()->AiSegmentedBundle.mayMatchRoster(p.candidate,"invalid",roster));
        // R198: this descriptor comparison may only reject the unchanged path.
        check(AiSegmentedBundle.mayMatchMetadata(p.candidate,target.get("Metadata")));
        check(!AiSegmentedBundle.mayMatchMetadata(p.candidate,legacy.get("Metadata")));
        check(!AiSegmentedBundle.mayMatchMetadata(p.candidate,old.get("Metadata")));
        List<List<String>> changedMeta=new ArrayList<>(target.get("Metadata"));
        for(int j=0;j<changedMeta.size();j++)if("ledger_history_sha256".equals(changedMeta.get(j).get(0)))changedMeta.set(j,Arrays.asList("ledger_history_sha256",hex('f')));
        check(!AiSegmentedBundle.mayMatchMetadata(p.candidate,changedMeta));
        refuse(()->AiSegmentedBundle.mayMatchMetadata(AiSegmentedBundle.obj("tables",Collections.emptyList()),target.get("Metadata")));
        Map<?,?> mr=null;for(Object value:list(p.candidate.get("tables")))if("Metadata".equals(map(value).get("name")))mr=map(value);
        Map<String,Object> duplicate=AiSegmentedBundle.obj("tables",Arrays.asList(mr,mr));
        refuse(()->AiSegmentedBundle.mayMatchMetadata(duplicate,target.get("Metadata")));
        // R199: build a genuine cumulative report from the same exact prefix
        // and suffix, then bind the independently verified segmented pointer.
        String tracker=R190ChangeIndexTest.T,scope=current.scope;
        R80BulkIndex cursor=R190ChangeIndexTest.index(base,10);
        R190ChangeIndex.Capture changes=new R190ChangeIndex.Capture(cursor);
        for(List<String> row:suffix)changes.observe(cursor,row);
        changes.audited(suffix.size());
        R191ChangeJournalTest.Store store=new R191ChangeJournalTest.Store();
        R191ChangeJournal.save(store,tracker,changes,current);
        byte[] saved=store.read();int writes=store.writes,remoteWrites=r.writes;
        byte[] receipt=R192ChangeReceipt.bindSegmented(saved,tracker,scope,current,p.pointer,p.candidate,r.revision);
        byte[] exported=R192ChangeReceiptTest.export(receipt,saved,tracker,scope);
        String json=new String(exported,java.nio.charset.StandardCharsets.UTF_8);
        check(json.contains("HISTORICAL_VERIFIED_PUBLICATION_NOT_CURRENT_FRESHNESS")&&json.contains("NOT_ACKNOWLEDGED"));
        check(json.contains(current.historyDigestHex())&&json.contains(digest(p.pointer.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
        check(json.contains("\"150\",\"151\"")&&json.contains("\"membership\",\"ABSENT\",\"PRESENT\""));
        check(Arrays.equals(exported,R192ChangeReceiptTest.export(receipt,saved,tracker,scope)));
        check(store.writes==writes&&r.writes==remoteWrites);
        // Later verified revisions may rebind an unchanged ledger endpoint.
        check(R192ChangeReceipt.bindSegmented(saved,tracker,scope,current,p.pointer,p.candidate,r.revision+1).length==receipt.length);
        refuse(()->R192ChangeReceipt.bindSegmented(saved,tracker,scope,current,p.pointer+" ",p.candidate,r.revision));
        refuse(()->R192ChangeReceipt.bindSegmented(saved,tracker,scope,current,p.pointer,p.candidate,10));
        refuse(()->R192ChangeReceipt.bindSegmented(saved,tracker,scope,prior,p.pointer,p.candidate,r.revision));
        refuse(()->R192ChangeReceipt.bindSegmented(saved,tracker+"x",scope,current,p.pointer,p.candidate,r.revision));
        for(String key:Arrays.asList("schema","proof_scope","membership_sha256","roster_sha256","source_sha256","source_revision")){
            Map<String,Object> changed=new TreeMap<>();for(Map.Entry<?,?> e:p.candidate.entrySet())changed.put((String)e.getKey(),e.getValue());
            changed.put(key,key.equals("source_revision")?99:"invalid");
            refuse(()->R192ChangeReceipt.bindSegmented(saved,tracker,scope,current,text(changed),changed,r.revision));
        }
        byte[] corrupt=saved.clone();corrupt[9]^=1;
        refuse(()->R192ChangeReceipt.bindSegmented(corrupt,tracker,scope,current,p.pointer,p.candidate,r.revision));
        System.out.println("R199 segmented receipt: "+receipt.length+" bytes; export "+exported.length+" bytes; zero additional simulated remote writes; exact historical binding PASS");
        Map<String,Object> end=observation(r,target.get("Metadata"),11);
        if(args.length>0){
            // R204: the reader must independently reconstruct previous fields and
            // membership, then match the established Java change-event semantics.
            ByteArrayOutputStream delta=new ByteArrayOutputStream();
            R190ChangeIndex.write(prior.encodeCheckpoint(tracker),tracker,scope,suffix,current,delta);
            try(OutputStream out=new FileOutputStream(args[0])){out.write(encode(AiSegmentedBundle.obj(
                "tracker",R193LedgerAnchorTest.TRACKER,"prior",before,"end",end,"prefix",base,"suffix",suffix,
                "java_delta",new String(delta.toByteArray(),java.nio.charset.StandardCharsets.UTF_8))));}
        }
        System.out.println("R196 Java segmented ledger anchor: "+assertions+" assertions PASS; exact legacy and anchored source selection, migration and logical proof.");
    }
}
