package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.util.*;
import com.hmoobgod.bfrevivedsync.SnapshotMerge.*;
public final class SyncCoordinatorTest {
    static int n;
    static final String ACCOUNT="synthetic-account";
    static class Memory implements EvidenceStore.Backend {
        byte[] bytes; boolean fail;
        public byte[] read(){return bytes==null?null:bytes.clone();}
        public void replace(byte[] value)throws IOException{if(fail)throw new IOException("disk failed");bytes=value.clone();}
    }
    static class Repo implements SyncCoordinator.Stores {
        Map<String,Memory> m=new HashMap<>();
        Memory backend(String a,Category c){return m.computeIfAbsent(a+":"+c,k->new Memory());}
        public HistoryBackend open(String a,Category c){return new HistoryBackend(backend(a,c));}
    }
    static class Remote implements SheetsWriter.Transport {
        List<List<String>> rows=new ArrayList<>(); int reads,writes; boolean fail,after;
        Remote(){rows.add(SheetsSnapshot.HEADER);}
        public List<List<String>> readOwnedTab(){reads++;return new ArrayList<>(rows);}
        public void appendRaw(List<List<String>> values)throws IOException {writes++;if(fail)throw new IOException("network");rows.addAll(values);if(after)throw new IOException("lost response");}
    }
    static SnapshotMerge.Record row(String id,String k,String v){return new SnapshotMerge.Record(id,Collections.singletonMap(k,v));}
    static SyncCoordinator.Observation obs(String account,Category c,long t,boolean authoritative,SnapshotMerge.Record... rows){
        PageBatch p=new PageBatch(account,c,"epoch-"+t,t,1,rows.length,authoritative);p.add(account,c,"epoch-"+t,1,Arrays.asList(rows));return new SyncCoordinator.Observation(p,"synthetic-display");
    }
    static SyncCoordinator.Observation missing()throws IOException{throw new IOException("unavailable");}
    static void check(boolean value,String name){if(!value)throw new AssertionError(name);n++;System.out.println("PASS "+name);}
    static SyncCoordinator.CategoryResult unit(SyncCoordinator.Report r){return r.categories.get(Category.UNITS);}
    public static void main(String[] args)throws Exception{
        Repo repo=new Repo();Remote net=new Remote();SyncCoordinator sync=new SyncCoordinator(repo,new SheetsWriter(net));
        SyncCoordinator.Report r=sync.uploadSaved(ACCOUNT);
        check(r.categories.size()==5&&r.failures()==0,"all categories accounted for");
        check(unit(r).local==SyncCoordinator.Local.NO_SAVED_DATA&&net.reads==0&&net.writes==0,"empty store no network");
        r=sync.syncAll(ACCOUNT,c->c==Category.UNITS?obs(ACCOUNT,c,1,true,row("1","level","10"),row("2","level","20")):missing());
        check(unit(r).local==SyncCoordinator.Local.SAVED&&unit(r).remote==SyncCoordinator.Remote.CONFIRMED,"capture persist and publish");
        check(r.failures()==4&&net.writes==1,"missing categories independent");
        check(repo.open(ACCOUNT,Category.UNITS).history().size()==1,"history committed");
        check(r.confirmedSnapshots()==1,"confirmed count");
        r=sync.syncAll(ACCOUNT,c->c==Category.UNITS?obs(ACCOUNT,c,2,false,row("1","type","anima")):missing());
        check(unit(r).records==2,"partial does not remove unseen copies");
        check(repo.open(ACCOUNT,Category.UNITS).history().get(1).evidence.get("1").get("level").at==1,"field provenance preserved");
        check(unit(r).alreadyPresent==1&&unit(r).uploaded==1,"historical idempotent publish");
        int before=net.writes;
        r=sync.syncAll(ACCOUNT,c->c==Category.UNITS?obs("wrong",c,3,true,row("1","level","3")):missing());
        check(unit(r).local==SyncCoordinator.Local.CAPTURE_FAILED&&net.writes==before,"wrong account no write");
        r=sync.syncAll(ACCOUNT,c->c==Category.UNITS?obs(ACCOUNT,Category.ITEMS,3,true,row("1","level","3")):missing());
        check(unit(r).local==SyncCoordinator.Local.CAPTURE_FAILED&&net.writes==before,"wrong category no write");
        r=sync.syncAll(ACCOUNT,c->c==Category.UNITS?obs(ACCOUNT,c,3,false):missing());
        check(unit(r).local==SyncCoordinator.Local.CAPTURE_FAILED&&repo.open(ACCOUNT,Category.UNITS).history().size()==2,"empty partial does not create fresh snapshot");
        repo.backend(ACCOUNT,Category.UNITS).fail=true;
        r=sync.syncAll(ACCOUNT,c->c==Category.UNITS?obs(ACCOUNT,c,3,true,row("1","level","11")):missing());
        check(unit(r).local==SyncCoordinator.Local.STORAGE_FAILED&&net.writes==before,"failed local save never publishes");
        repo.backend(ACCOUNT,Category.UNITS).fail=false;net.fail=true;
        r=sync.syncAll(ACCOUNT,c->c==Category.UNITS?obs(ACCOUNT,c,3,true,row("1","level","11")):missing());
        check(unit(r).local==SyncCoordinator.Local.SAVED&&unit(r).remote==SyncCoordinator.Remote.FAILED,"network failure leaves saved state");
        check(repo.open(ACCOUNT,Category.UNITS).history().size()==3&&repo.open(ACCOUNT,Category.UNITS).history().get(1).snapshot.records.containsKey("2"),"removed copies stay historical");
        net.fail=false;net.after=true;
        r=new SyncCoordinator(repo,new SheetsWriter(net)).uploadSaved(ACCOUNT);
        check(unit(r).uploaded==1&&unit(r).alreadyPresent==2&&r.failures()==0,"restart retry and ambiguous append confirmed");
        before=net.writes;net.after=false;
        r=sync.uploadSaved(ACCOUNT);check(unit(r).alreadyPresent==3&&net.writes==before,"repeat upload idempotent");
        r=sync.uploadSaved("different");check(r.confirmedSnapshots()==0&&net.writes==before,"another account not uploaded");
        byte[] correct=repo.backend(ACCOUNT,Category.UNITS).bytes.clone();
        repo.backend("different",Category.UNITS).bytes=correct.clone();
        r=sync.uploadSaved("different");check(unit(r).local==SyncCoordinator.Local.STORAGE_FAILED&&net.writes==before,"foreign journal rejected");
        repo.backend(ACCOUNT,Category.UNITS).bytes[10]^=1;
        r=sync.uploadSaved(ACCOUNT);check(unit(r).local==SyncCoordinator.Local.STORAGE_FAILED&&net.writes==before,"corrupt journal no write");
        repo.backend(ACCOUNT,Category.UNITS).bytes=correct;
        SyncCoordinator local=new SyncCoordinator(repo,null);
        r=local.syncAll(ACCOUNT,c->c==Category.ITEMS?obs(ACCOUNT,c,4,true):missing());
        check(r.categories.get(Category.ITEMS).local==SyncCoordinator.Local.SAVED&&r.categories.get(Category.ITEMS).remote==SyncCoordinator.Remote.NOT_ATTEMPTED,"verified empty inventory saved locally without authorization");
        SnapshotMerge.Record[] large=new SnapshotMerge.Record[1500];for(int i=0;i<large.length;i++)large[i]=row("copy-"+i,"level","1");
        r=local.syncAll(ACCOUNT,c->c==Category.UNITS?obs(ACCOUNT,c,5,true,large):missing());
        check(unit(r).records==1500,"1500 copies through coordinator");
        r=sync.uploadSaved(ACCOUNT);check(unit(r).uploaded==1&&r.categories.get(Category.ITEMS).uploaded==1,"saved data across categories uploaded");
        check(r.confirmedSnapshots()==5,"all saved snapshots confirmed");
        List<EvidenceStore.State> saved=repo.open(ACCOUNT,Category.UNITS).history();
        Remote batchNet=new Remote();SheetsWriter batchWriter=new SheetsWriter(batchNet);
        SheetsWriter.BatchOutcome batch=batchWriter.publishBatch(saved);
        check(batch.written==4&&batchNet.reads==2&&batchNet.writes==1,"four snapshots use one append and two reads");
        batch=batchWriter.publishBatch(saved);
        check(batch.alreadyPresent==4&&batchNet.reads==3&&batchNet.writes==1,"batch retry only reads once");
        Remote broken=new Remote();broken.rows.add(SheetsSnapshot.rows(saved.get(3)).get(0));
        try{new SheetsWriter(broken).publishBatch(saved);throw new AssertionError("conflict");}catch(IOException e){check(broken.writes==0,"late conflict blocks entire batch");}
        try{batchWriter.publishBatch(Arrays.asList(saved.get(0),saved.get(0)));throw new AssertionError("duplicate");}catch(IOException e){check(batchNet.writes==1,"duplicate input blocked before write");}
        try{batchWriter.publishBatch(Arrays.asList(saved.get(0),repo.open(ACCOUNT,Category.ITEMS).history().get(0)));throw new AssertionError("scope");}catch(IOException e){check(batchNet.writes==1,"mixed categories blocked");}
        System.out.println(n+" coordinator checks PASS");
    }
}
