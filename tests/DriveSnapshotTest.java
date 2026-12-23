package com.hmoobgod.bfrevivedsync;
import java.net.*;
import java.io.*;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import java.security.cert.Certificate;

public final class DriveSnapshotTest {
    static String fault;
    static int archiveWrites,latestWrites;
    static byte[] originalPayload;
    static List<String> calls=new ArrayList<>();
    static byte[] payload=new byte[7595876];
    static void require(boolean b){if(!b)throw new AssertionError(fault);}
    static class Fake extends HttpsURLConnection {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        Fake(URL url){super(url);}
        public void connect(){}
        public void disconnect(){}
        public boolean usingProxy(){return false;}
        public String getCipherSuite(){return null;}
        public Certificate[] getLocalCertificates(){return null;}
        public Certificate[] getServerCertificates(){return null;}
        public OutputStream getOutputStream(){return out;}
        public int getResponseCode(){
            require(!getInstanceFollowRedirects()&&"Bearer dummy".equals(getRequestProperty("Authorization")));
            require(url.getHost().equals("www.googleapis.com"));
            calls.add(method);
            if(fault.startsWith("folderHistory")){
                if(method.equals("GET")&&url.getQuery().equals("alt=media"))return 200;
                if(method.equals("PUT")&&!url.getPath().contains("/v2/")){
                    archiveWrites++;
                    require(Arrays.equals(archiveWrites==1?payload:originalPayload,out.toByteArray()));
                    return 200;
                }
                if(method.equals("PUT")){require(archiveWrites==2);latestWrites++;}
            }
            if(method.equals("PUT")&&url.getPath().contains("/v2/")){
                require(url.getQuery().contains("newRevision=true")&&"\"tag\"".equals(getRequestProperty("If-Match")));
                require(Arrays.equals(payload,out.toByteArray()));
                return (fault.equals("stale")||fault.equals("folderHistoryRace"))?412:200;
            }
            if(method.equals("GET")&&url.getQuery().contains("fields=")&&fault.startsWith("lookup"))
                return Integer.parseInt(fault.substring(6));
            if(method.equals("POST")&&fault.equals("parentDenied")&&out.toString().contains("parents"))return 403;

            if(url.getPath().endsWith("/file_1")&&method.equals("POST")){
                require("PATCH".equals(getRequestProperty("X-HTTP-Method-Override")));
                require("\"tag\"".equals(getRequestProperty("If-Match")));
                require(Arrays.equals(payload,out.toByteArray()));
                return fault.equals("stale")?412:200;
            }
            if(method.equals("GET")&&url.getQuery().contains("fields="))return 200;
            if(method.equals("POST"))require(out.toString().contains("\"parents\":[\"F_1\"]")==fault.startsWith("folder"));
            if(method.equals("POST"))return fault.equals("grant")?403:200;
            if(method.equals("PUT")){
                require(Arrays.equals(payload,out.toByteArray()));
                return fault.equals("partial")?308:200;
            }
            require(method.equals("GET")&&url.getFile().equals("/drive/v3/files/file_1?alt=media"));
            return fault.equals("redirect")?302:200;
        }
        public String getHeaderField(String key){
            if(key.equals("ETag")&&fault.startsWith("meta"))return url.getQuery().equals("fields=shared")?(fault.equals("metaChanged")&&calls.size()>2?"\"other\"":"\"meta\""):null;
            return fault.equals("foreign")?"https://example.invalid/upload":"https://www.googleapis.com/upload/drive/v3/files?upload_id=example";
        }
        public InputStream getInputStream(){
            if(fault.startsWith("folderHistory")){
                if(method.equals("PUT"))return new ByteArrayInputStream(("{\"id\":\"archive_"+archiveWrites+"\"}").getBytes());
                if(url.getQuery().equals("alt=media")){
                    boolean backup=url.getPath().endsWith("archive_2");
                    boolean old=url.getPath().endsWith("file_1")&&latestWrites==0;
                    if(backup&&fault.endsWith("Bad"))return new ByteArrayInputStream(new byte[0]);
                    return new ByteArrayInputStream(backup||old?originalPayload:payload);
                }
            }
            if(url.getPath().contains("/v2/")){
                String tag=fault.equals("missing")?"{}":fault.equals("race")&&calls.size()>1?
                    "{\"etag\":\"\\\"new\\\"\"}":"{\n \"etag\": \"\\\"tag\\\"\"\n}";
                return new ByteArrayInputStream(tag.getBytes());
            }
            if(method.equals("PUT"))return new ByteArrayInputStream((fault.equals("id")?"{\"id\":\"../\"}":"{ \"id\": \"file_1\" }\n").getBytes());
            if(url.getQuery().contains("fields=")){
                String reply;
                if(fault.equals("latest")||fault.equals("stale")||fault.equals("weak")){
                    if(url.getQuery().equals("fields=shared"))reply="{\"shared\":false}";
                    else reply="{\"files\":[{\"id\":\"file_1\"}]}";
                }
                else if(url.getQuery().equals("fields=shared"))reply="{\"shared\":"+fault.equals("shared")+"}";
                else if(url.getQuery().equals("fields=parents"))reply=fault.equals("folderWrong")?
                    "{\"parents\":[\"wrong\"]}":"{\"parents\":[\"F_1\"]}";
                else if(fault.equals("missing"))reply="{\"files\":[]}";
                else if(fault.equals("multiple"))reply="{\"files\":[{\"id\":\"F_1\"},{\"id\":\"F_2\"}]}";
                else if(fault.equals("paged"))reply="{\"nextPageToken\":\"more\",\"files\":[{\"id\":\"F_1\"}]}";
                else reply="{\"files\":[{\"id\":\"F_1\"}]}";
                return new ByteArrayInputStream(reply.getBytes());
            }
            byte[] data=payload.clone();
            if(fault.equals("corrupt"))data[0]++;
            return new ByteArrayInputStream(data,0,data.length-(fault.equals("short")?1:0));
        }
    }
    static SyncReceipt sample(long at,String stock,boolean includeName)throws Exception{
        return equipped(at,stock,includeName,null,null,null);
    }
    static SyncReceipt equipped(long at,String stock,boolean includeName,String count,String slots,String spheres)throws Exception{
        List<R73BulkData.Record> rows=new ArrayList<>();
        Map<String,String> unit=new TreeMap<>();
        if(count!=null)unit.put("sphere_slots",count);
        if(slots!=null)unit.put("sphere_by_slot",slots);
        if(spheres!=null)unit.put("spheres",spheres);
        unit.put("unit_id","100");if(includeName)unit.put("name","test");
        rows.add(new R73BulkData.Record("UNITS","1",unit));
        rows.add(new R73BulkData.Record("ACCOUNT","current",Collections.singletonMap("unit_box_used","1")));
        Map<String,String> item=new TreeMap<>();item.put("stock",stock);item.put("type","1");
        rows.add(new R73BulkData.Record("ITEMS","2",item));
        item.put("type","3");rows.add(new R73BulkData.Record("SPHERES","3",item));
        Map<String,String> squad=new TreeMap<>();squad.put("deck_type","1");squad.put("number","1");
        squad.put("slot_1_copy_id","1");rows.add(new R73BulkData.Record("SQUADS","1-1",squad));
        return SyncReceipt.capture(ProvisionalUnitSnapshot.createBulk(at,1,R80BulkIndexTest.scope(),rows));
    }
    static void legacy(File path,SyncReceipt receipt)throws IOException{
        try(DataOutputStream out=new DataOutputStream(new FileOutputStream(path))){
            out.writeUTF(receipt.scope);out.writeLong(receipt.at);out.writeUTF(receipt.id);
            out.writeUTF(receipt.sha);out.writeLong(receipt.bytes);out.writeInt(receipt.hashes.size());
            for(String k:receipt.hashes.keySet()){
                out.writeUTF(k);out.writeUTF(receipt.coverage.get(k));out.writeUTF(receipt.hashes.get(k));
            }
        }
    }
    interface Attempt {void run()throws IOException;}
    static void refused(Attempt task)throws IOException{
        try{task.run();throw new AssertionError("accepted invalid receipt");}catch(IOException expected){}
    }
    static void emptyEquipment(R210VerifiedExport file)throws Exception{
        File path=File.createTempFile("equipment","test");
        File marker=InventoryReview.path(path);
        try{
            SyncReceipt base=equipped(1,"3",true,"2","41,42","41,42");
            base.id="file_1";base.bytes=1;base.sha=AiStageJson.digest(new byte[]{1});
            // Exercise the signed-off v2 receipt format from the previous install.
            legacy(path,base);
            byte[] old=java.nio.file.Files.readAllBytes(path.toPath());
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            DataOutputStream out=new DataOutputStream(bytes);
            out.writeUTF("BF-SYNC-2");out.write(old);
            out.write(AiStageJson.sha256().digest(bytes.toByteArray()));
            java.nio.file.Files.write(path.toPath(),bytes.toByteArray());
            SyncReceipt original=SyncReceipt.read(path);
            SyncReceipt first=equipped(2,"3",true,"2","empty,empty",null);
            first.id="staged";first.sha=AiStageJson.digest(new byte[]{2});first.bytes=1;
            first.save(path);
            SyncReceipt staged=SyncReceipt.read(path);
            require(staged.changes(original)==1);
            require(!staged.coverage.get("UNITS:bulk-1").contains(",spheres,"));
            require(!new InventoryReview(original,staged,null).incomplete());
            for(String slots:new String[]{null,"empty","empty,42","41,42"}){
                SyncReceipt partial=equipped(2,"3",true,"2",slots,null);
                refused(()->partial.changes(original));
                require(new InventoryReview(original,partial,null).lostFields>0);
            }
            SyncReceipt nameless=equipped(2,"3",false,"2","empty,empty",null);
            refused(()->nameless.changes(original));
            try{equipped(2,"3",true,"2","empty,empty","42");throw new AssertionError();}
            catch(IOException expected){require("sphere conflict".equals(expected.getMessage()));}
            for(int n=2;n<=152;n++){
                String k="UNITS:bulk-"+n;
                original.coverage.put(k,",unit_id,");original.hashes.put(k,original.sha);
            }
            InventoryReview review=new InventoryReview(original,staged,null);
            require(review.absent==151&&review.lostFields==0&&!review.ready(original,first.sha));
            review.remember(marker,file);
            SyncReceipt prior=SyncReceipt.read(marker);
            SyncReceipt next=equipped(3,"3",true,"2","empty,empty",null);
            String newSha=AiStageJson.digest(new byte[]{3});
            require(new InventoryReview(original,next,prior).ready(original,newSha));
            prior.unequipped.clear();
            require(!new InventoryReview(original,next,prior).ready(original,newSha));
            System.out.println("PASS empty slots, v2 upgrade, partial data and two-capture removal guard");
        }finally{path.delete();marker.delete();}
    }
    static void integrity(R210VerifiedExport file)throws Exception{
        File path=File.createTempFile("receipt","test");
        try{
            SyncReceipt r=sample(1,"3",true);
            r.id="staged";r.sha=file.sha256;r.bytes=file.bytes;
            legacy(path,r);
            SyncReceipt old=SyncReceipt.read(path);
            require(sample(2,"3",true).changes(old)==0);
            require(sample(2,"4",true).changedCategories(old).equals("items 1, spheres 1"));
            r.checkStaged(1,file);
            refused(()->r.checkStaged(2,file));
            r.id="file_1";
            refused(()->r.checkStaged(1,file));
            r.save(path);
            byte[] original=java.nio.file.Files.readAllBytes(path.toPath());
            for(int pos:new int[]{20,original.length-33,original.length-1}){
                byte[] bad=original.clone();bad[pos]^=1;
                java.nio.file.Files.write(path.toPath(),bad);
                refused(()->SyncReceipt.read(path));
            }
            for(int size:new int[]{0,original.length-32,original.length-1,original.length+1}){
                java.nio.file.Files.write(path.toPath(),Arrays.copyOf(original,size));
                refused(()->SyncReceipt.read(path));
            }
            r.save(path);
            for(String fields:new String[]{",name,",",unit_id,unit_id,",",unit_id,,",",unit_id,name,"}){
                r.coverage.put("UNITS:bulk-1",fields);
                refused(()->r.save(path));
                require(Arrays.equals(original,java.nio.file.Files.readAllBytes(path.toPath())));
                require(sample(2,"3",true).changes(SyncReceipt.read(path))==0);
            }
            legacy(path,r);
            refused(()->SyncReceipt.read(path));
            System.out.println("PASS legacy migration, category counts, staging, checksum, truncation and baseline preservation");
        }finally{path.delete();}
    }

    static SyncReceipt roster(long at,String extra,R210VerifiedExport file)throws Exception{
        SyncReceipt r=sample(at,"3",true);
        String key="UNITS:bulk-"+extra;
        r.coverage.put(key,",unit_id,");r.hashes.put(key,AiStageJson.digest(extra.getBytes("UTF-8")));
        r.id="staged";r.bytes=file.bytes;r.sha=file.sha256;
        return r;
    }
    static void review(R210VerifiedExport file)throws Exception{
        File baseline=File.createTempFile("baseline","test"),marker=InventoryReview.path(baseline);
        DriveSnapshot.metadata.set(new DriveSnapshot.Metadata(){
            public String resolve(String token,String parent){return parent==null?"ROOT":"F_1";}
            public String single(String json){return "file_1";}
            public String note(){return "";}
        });
        try{
            SyncReceipt base=roster(1,"2",file);base.id="file_1";base.save(baseline);
            byte[] original=java.nio.file.Files.readAllBytes(baseline.toPath());
            fault="folder";calls.clear();
            SyncReceipt first=roster(2,"3",file);
            String result=DrivePublication.deliver(baseline,file,"dummy",null,first,2);
            require(result.startsWith("Absent copies 1 (0 repeated)")&&result.contains("1 new")&&
                    Collections.frequency(calls,"PUT")==1&&marker.exists());
            SyncReceipt saved=SyncReceipt.read(marker);
            require(saved.at==2&&first.id.equals("staged"));
            refused(()->new InventoryReview(base,first,SyncReceipt.read(marker)));
            SyncReceipt second=roster(3,"3",file);
            fault="folderWrong";
            try{DrivePublication.deliver(baseline,file,"dummy",null,second,2);throw new AssertionError();}
            catch(IOException expected){require(SyncReceipt.read(marker).at==2);}
            fault="folder";calls.clear();
            result=DrivePublication.deliver(baseline,file,"dummy",null,second,2);
            require(result.startsWith("Absent copies 1 (1 repeated)")&&Collections.frequency(calls,"PUT")==1);
            require(Arrays.equals(original,java.nio.file.Files.readAllBytes(baseline.toPath())));
            saved=SyncReceipt.read(marker);
            SyncReceipt other=roster(4,"3",file);
            other.scope="other";final SyncReceipt previous=saved;
            refused(()->new InventoryReview(base,other,previous));
            other.scope=base.scope;
            other.coverage.remove("ITEMS:bulk-2");other.hashes.remove("ITEMS:bulk-2");
            other.coverage.put("UNITS:bulk-1",",unit_id,");
            InventoryReview gaps=new InventoryReview(base,other,saved);
            require(gaps.absent==1&&gaps.otherMissing==1&&gaps.lostFields==1);
            SyncReceipt restored=roster(4,"2",file);
            InventoryReview back=new InventoryReview(base,restored,saved);
            require(!back.incomplete()&&back.returned==1);
            calls.clear();
            result=DrivePublication.deliver(baseline,file,"dummy",null,restored,2);
            require(result.startsWith("Verified unchanged")&&result.contains("returned IDs 1")&&!calls.contains("PUT"));
            require(new InventoryReview(base,roster(5,"3",file),SyncReceipt.read(marker)).repeated==0);
            saved.id="review_wrong";
            require(new InventoryReview(base,roster(5,"3",file),saved).repeated==0);
            require(Arrays.equals(original,java.nio.file.Files.readAllBytes(baseline.toPath())));
            System.out.println("PASS equal count replacement, failed history, restart, repeated absence, restore, scope, baseline binding");
        }finally{DriveSnapshot.metadata.remove();baseline.delete();marker.delete();}
    }
    static void reconciliationBoundaries(R210VerifiedExport file)throws Exception{
        for(String scenario:new String[]{"valid","missingItem","lostField","wrongScope",
                "wrongBaseline","oldObservation","replayedBaseline","replayedCurrent"}){
            fault=scenario;
            SyncReceipt base=roster(1,"2",file);
            base.sha=AiStageJson.digest(new byte[]{1});
            SyncReceipt earlier=roster(2,"3",file),next=roster(3,"3",file);
            earlier.id="review_"+base.sha;
            earlier.sha=AiStageJson.digest(new byte[]{2});
            switch(scenario){
                case "missingItem":
                    for(SyncReceipt r:Arrays.asList(earlier,next)){
                        r.coverage.remove("ITEMS:bulk-2");
                        r.hashes.remove("ITEMS:bulk-2");
                    }
                    break;
                case "lostField":
                    for(SyncReceipt r:Arrays.asList(earlier,next))
                        r.coverage.put("UNITS:bulk-1",",unit_id,");
                    break;
                case "wrongScope": earlier.scope="bulk-"+AiStageJson.digest(new byte[]{3});break;
                case "wrongBaseline": earlier.id="review_wrong";break;
                case "oldObservation": earlier.at=base.at;break;
                case "replayedBaseline": earlier.sha=base.sha;break;
                case "replayedCurrent": next.sha=base.sha;break;
            }
            require(new InventoryReview(base,next,earlier).ready(base,next.sha)==scenario.equals("valid"));
        }
        System.out.println("PASS eight reconciliation boundaries including identical incomplete observations");
    }
    static void reconcile(R210VerifiedExport file)throws Exception{
        reconciliationBoundaries(file);
        SyncReceipt.Box box=new SyncReceipt.Box();
        Map<String,String> counts=new HashMap<>();
        counts.put("item_box_used","1");counts.put("item_box_capacity","10");
        box.observe("ACCOUNT:bulk-current",counts);
        require(!box.verified());
        counts.put("owned","2");counts.put("stock","2");counts.put("worn","0");
        box.observe("ITEMS:bulk-2",counts);
        counts.put("stock","0");counts.put("worn","2");
        box.observe("SPHERES:bulk-7",counts);
        require(box.verified());
        counts.put("stock","1");box.observe("ITEMS:bulk-8",counts);
        require(!box.verified());
        for(String mode:Arrays.asList("items","mixed","partial","changed","first","sphere")){
            SyncReceipt baseline=roster(1,"2",file),before=roster(2,"items".equals(mode)?"2":"3",file),
                current=roster(3,"items".equals(mode)?"2":"3",file);
            baseline.sha=AiStageJson.digest(new byte[]{31});
            String key=("sphere".equals(mode)?"SPHERES":"ITEMS")+":bulk-87";
            baseline.coverage.put(key,",stock,");baseline.hashes.put(key,baseline.sha);
            before.id="review_"+baseline.sha;before.sha=AiStageJson.digest(new byte[]{32});
            before.boxVerified=!"partial".equals(mode);current.boxVerified=true;
            if("changed".equals(mode))before.hashes.put("ITEMS:bulk-2",baseline.sha);
            File evidence=File.createTempFile("proof","test");
            try{
                before.save(evidence);
                require(new InventoryReview(baseline,current,"first".equals(mode)?null:SyncReceipt.read(evidence))
                    .ready(baseline,current.sha)==("items".equals(mode)||"mixed".equals(mode)));
            }finally{evidence.delete();}
        }
        System.out.println("PASS item count, worn spheres, item-only and mixed review boundaries");
        File baseline=File.createTempFile("published","test"),marker=InventoryReview.path(baseline);
        originalPayload="previous verified JSON fixture".getBytes("UTF-8");
        DriveSnapshot.metadata.set(new DriveSnapshot.Metadata(){
            public String resolve(String token,String parent){return parent==null?"ROOT":"F_1";}
            public String single(String json){return "file_1";}
            public String note(){return "";}
        });
        try{
            SyncReceipt base=roster(1,"2",file);
            base.sha=AiStageJson.digest(originalPayload);base.bytes=originalPayload.length;base.id="file_1";base.save(baseline);
            SyncReceipt earlier=roster(2,"3",file);
            earlier.id="review_"+base.sha;earlier.sha=AiStageJson.digest(new byte[]{7});earlier.save(marker);
            SyncReceipt next=roster(3,"3",file);
            require(new InventoryReview(base,next,earlier).ready(base,file.sha256));
            require(!new InventoryReview(base,next,null).ready(base,file.sha256));
            require(!new InventoryReview(base,next,earlier).ready(base,earlier.sha));
            require(!new InventoryReview(base,roster(3,"4",file),earlier).ready(base,file.sha256));
            next.coverage.put("UNITS:bulk-1",",unit_id,");
            require(!new InventoryReview(base,next,earlier).ready(base,file.sha256));
            for(String mode:new String[]{"folderHistoryBad","folderHistoryRace","folderHistory"}){
                fault=mode;calls.clear();archiveWrites=latestWrites=0;
                String msg=DrivePublication.deliver(baseline,file,"dummy",null,roster(3,"3",file),2);
                boolean bad=mode.endsWith("Bad"),blocked=bad||mode.endsWith("Race");
                require(archiveWrites==2&&latestWrites==(bad?0:1));
                require(msg.startsWith("Verified latest-account.json")!=blocked);
                require(SyncReceipt.read(baseline).sha.equals(blocked?base.sha:file.sha256));
                if(blocked)require(SyncReceipt.read(marker).sha.equals(earlier.sha));
            }
            System.out.println("PASS distinct repeated inventory, changed membership, missing field, prior archive failure and conditional publication");
        }finally{DriveSnapshot.metadata.remove();baseline.delete();marker.delete();}
    }
    static void restart()throws Exception{
        File path=File.createTempFile("receipt","test");
        try{
            SyncReceipt old=sample(1,"3",true);
            old.id="file_1";old.bytes=10;old.sha=AiStageJson.digest(payload);old.save(path);
            SyncReceipt saved=SyncReceipt.read(path);
            require(sample(2,"3",true).changes(saved)==0);
            require(sample(2,"4",true).changes(saved)==2);
            for(String mode:new String[]{"missingField","missingRecord","scope","old"}){
                fault=mode;
                SyncReceipt now=sample(mode.equals("old")?1:2,"3",!mode.equals("missingField"));
                if(mode.equals("missingRecord"))now.coverage.remove("ITEMS:bulk-2");
                if(mode.equals("scope"))now.scope="other";
                try{now.changes(saved);throw new AssertionError(mode);}catch(IOException expected){}
            }
            System.out.println("PASS restart, unchanged, changed, missing fields/records, scope, stale");
        }finally{path.delete();}
    }
    public static void main(String[] args)throws Exception{
        URL.setURLStreamHandlerFactory(proto->proto.equals("https")?new URLStreamHandler(){
            protected URLConnection openConnection(URL u){return new Fake(u);}
        }:null);
        new Random(255).nextBytes(payload);
        R210VerifiedExport file=R210VerifiedExport.stage(new File(System.getProperty("java.io.tmpdir")),false,o->o.write(payload));
        try{
            restart();emptyEquipment(file);integrity(file);review(file);reconcile(file);
            for(String f:new String[]{"latest","race","missing","stale"}){
                fault=f;calls.clear();
                try{
                    String t=DriveSnapshot.stableRevision("dummy","file_1",file.bytes,file.sha256);
                    DriveSnapshot.publishLatest(file,"dummy","F_1","file_1",t,true);
                    require(f.equals("latest"));
                }catch(IOException e){require(!f.equals("latest"));}
                require(Collections.frequency(calls,"PUT")==((f.equals("latest")||f.equals("stale"))?1:0));
            }
            System.out.println("PASS conditional v2 update, missing, race and precondition failure");
            for(String f:new String[]{"meta","metaChanged"}){fault=f;calls.clear();String t=DriveSnapshot.verifyCurrent("dummy","file_1",file.bytes,file.sha256);require(f.equals("meta")?"\"meta\"".equals(t):t==null);}
            require(DriveSnapshot.strong("\"opaque~:v1\"")&&!DriveSnapshot.strong("W/\"weak\"")&&!DriveSnapshot.strong("\"x\ny\""));
            require(DriveSnapshot.retryAllowed(false,0,new SocketTimeoutException()));
            require(DriveSnapshot.retryAllowed(false,3,new UnknownHostException()));
            require(!DriveSnapshot.retryAllowed(true,0,new SocketTimeoutException()));
            require(!DriveSnapshot.retryAllowed(false,4,new SocketTimeoutException()));
            require(!DriveSnapshot.retryAllowed(false,0,new IOException()));
            require(R210VerifiedExport.reopen(file.file,file.bytes,file.sha256).sha256.equals(file.sha256));
            try{R210VerifiedExport.reopen(file.file,file.bytes-1,file.sha256);throw new AssertionError();}
            catch(IOException expected){}
            try{R210VerifiedExport.reopen(file.file,file.bytes,AiStageJson.digest(new byte[1]));throw new AssertionError();}
            catch(IOException expected){}
            fault="cancel";calls.clear();
            DriveSnapshot.progress.set((label,pct,sending)->{if(sending)throw new InterruptedIOException();});
            try{DriveSnapshot.create(file,"dummy");throw new AssertionError();}
            catch(InterruptedIOException expected){require(calls.equals(Collections.singletonList("POST")));}
            finally{DriveSnapshot.clear();}
            fault="ok";calls.clear();
            List<Integer> stages=new ArrayList<>();
            DriveSnapshot.progress.set((label,pct,sending)->stages.add(pct));
            try{DriveSnapshot.create(file,"dummy");require(stages.equals(Arrays.asList(55,65,85)));}
            finally{DriveSnapshot.clear();}
            System.out.println("PASS retry limits, restart, damaged spool, cancellation before PUT and upload stages");
            for(int code:new int[]{400,401,403,404,429,503}){
                calls.clear();fault="lookup"+code;
                boolean fallback=code==400||code==403||code==404;
                try{
                    String status=DrivePublication.sync(null,file,"dummy",null);
                    require(fallback&&status.contains("HTTP "+code));
                    require(calls.equals(Arrays.asList("GET","POST","PUT","GET")));
                }catch(IOException e){
                    require(!fallback&&calls.size()==1&&DriveSnapshot.failure(e).contains("HTTP "+code));
                }
            }
            calls.clear();fault="parentDenied";
            require(DriveSnapshot.create(file,"dummy","F_1").startsWith("My Drive fallback"));
            require(calls.equals(Arrays.asList("POST","POST","PUT","GET")));
            System.out.println("PASS 6 lookup responses and rejected parent fallback");

            for(String mode:new String[]{"latest","weak","stale"}){
                calls.clear();fault=mode;
                try{
                    DriveSnapshot.publishLatest(file,"dummy","F_1","file_1",mode.equals("weak")?"W/weak":"\"tag\"");
                    require(mode.equals("latest"));
                }catch(IOException e){require(!mode.equals("latest"));}
                require(calls.size()==(mode.equals("latest")?5:mode.equals("weak")?1:2));
                System.out.println("PASS "+mode);
            }
            fault="otherFolder";
            require(DriveSnapshot.destination("dummy")==null);
            require(DriveSnapshot.history("dummy","other")==null);
            for(String mode:new String[]{"missing","multiple","shared","paged","folder","folderWrong"}){
                fault=mode;calls.clear();
                String parent=DriveSnapshot.folder("dummy","03 - Account Data",AiStageJson.digest("F_1".getBytes("UTF-8")),"");
                if(mode.startsWith("folder")){
                    require("F_1".equals(parent));
                    try{DriveSnapshot.create(file,"dummy",parent);require(mode.equals("folder"));}
                    catch(IOException e){require(mode.equals("folderWrong"));}
                    require(calls.equals(Arrays.asList("GET","GET","POST","PUT","GET","GET")));
                }else require(parent==null&&!calls.contains("POST"));
                System.out.println("PASS "+mode);
            }
            for(String mode:new String[]{"ok","grant","foreign","partial","id","redirect","corrupt","short"}){
                fault=mode;calls.clear();
                try{DriveSnapshot.create(file,"dummy");require(mode.equals("ok"));}
                catch(IOException e){require(!mode.equals("ok"));}
                int expected=mode.matches("grant|foreign")?1:mode.matches("partial|id")?2:3;
                require(calls.equals(Arrays.asList("POST","PUT","GET").subList(0,expected)));
                System.out.println("PASS "+mode);
            }
        }finally{file.discard();}
    }
}
