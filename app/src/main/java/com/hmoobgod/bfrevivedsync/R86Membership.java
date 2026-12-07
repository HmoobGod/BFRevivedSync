package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Complete current membership, separate from provisional historical fields.
 * One bounded atomic append, only after the captured-field audit succeeds.
 * A complete marker is valid only with exact preceding chunks and digest. */
final class R86Membership {
    static final String SOURCE="MY_SUMMONER_MEMBERSHIP_V1", COVERAGE="COMPLETE_MEMBERSHIP";
    static final int PAGE=100, MAX=5000;
    final String scope,hash,id;
    final long at;
    final SortedSet<String> copies;
    R86Membership(String scope,long at,Collection<String> values)throws IOException{
        if(scope==null||!R74BulkDelta.validScope(scope)||at<=0||values.isEmpty()||values.size()>MAX)throw new IOException("Invalid membership manifest");
        TreeSet<String> set=new TreeSet<>();
        for(String value:values)if(value==null||!value.matches("[1-9][0-9]{0,31}")||!set.add(value))throw new IOException("Invalid membership manifest");
        this.scope=scope;this.at=at;copies=Collections.unmodifiableSortedSet(set);
        hash=sha("bf-membership-v1\n"+scope+"\n"+String.join(",",copies));
        id="membership-"+sha(scope+"\n"+at+"\n"+hash);
    }
    private static String sha(String value){
        StringBuilder out=new StringBuilder();
        for(byte b:EvidenceStore.hash(value.getBytes(StandardCharsets.UTF_8)))out.append(String.format(Locale.ROOT,"%02x",b&255));
        return out.toString();
    }
    static R86Membership from(ProvisionalUnitSnapshot snapshot)throws IOException{
        if(!R74BulkDelta.eligible(snapshot))throw new IOException("Invalid membership manifest");
        List<String> header=snapshot.rows().get(0);
        if(!"PROVISIONAL_SNAPSHOT".equals(header.get(11))||!"bulk_count_evidence".equals(header.get(7))||
            !Integer.toString(snapshot.details).equals(header.get(8)))throw new IOException("Invalid membership manifest");
        List<String> values=new ArrayList<>();
        for(List<String> row:snapshot.rows()){
            if("UNITS".equals(row.get(2))&&"PROVISIONAL_FIELD".equals(row.get(11))&&"unit_id".equals(row.get(7))){
                if(!header.subList(0,2).equals(row.subList(0,2))||!row.get(5).matches("bulk-[1-9][0-9]{0,31}"))throw new IOException("Invalid membership manifest");
                values.add(row.get(5).substring(5));
            }
        }
        if(values.size()!=snapshot.details)throw new IOException("Invalid membership manifest");
        return new R86Membership(header.get(1),Long.parseLong(header.get(3)),values);
    }
    private List<String> row(String record,String field,String value,String status){
        String time=Long.toString(at);
        return Arrays.asList(id,scope,"MEMBERSHIP",time,COVERAGE,record,time,field,value,time,SOURCE,status);
    }
    List<List<String>> rows()throws IOException{
        List<List<String>> rows=new ArrayList<>();
        String marker=copies.size()+":"+hash;
        rows.add(row("manifest","count_sha256",marker,"MEMBERSHIP_BEGIN"));
        List<String> ids=new ArrayList<>(copies);
        for(int i=0;i<ids.size();i+=PAGE)
            rows.add(row("part-"+(i/PAGE+1),"owned_copy_ids",String.join(",",ids.subList(i,Math.min(ids.size(),i+PAGE))),"MEMBERSHIP_PART"));
        rows.add(row("manifest","count_sha256",marker,"MEMBERSHIP_COMPLETE"));
        if(rows.size()>R79BulkUpload.MAX_ROWS||ProvisionalUnitChunks.bytes(rows)>R79BulkUpload.MAX_BYTES)throw new IOException("Invalid membership manifest");
        return rows;
    }
    /** Streaming reader retains only the latest complete verified manifest.
     * Interrupted prefixes are ignored; a corrupt completion fails closed. */
    static final class Reader {
        private final String scope;
        private final List<List<String>> pending=new ArrayList<>();
        R86Membership latest;
        boolean cacheable(){return pending.isEmpty();}
        Reader(String scope){this.scope=scope;}
        void observe(List<String> row)throws IOException{
            if(!scope.equals(row.get(1))||!SOURCE.equals(row.get(10))){
                pending.clear();return;
            }
            String status=row.get(11);
            if("MEMBERSHIP_BEGIN".equals(status)){pending.clear();pending.add(row);return;}
            if("MEMBERSHIP_PART".equals(status)){
                if(!pending.isEmpty()){
                    if(pending.size()>MAX/PAGE)throw new IOException("Invalid membership manifest");
                    pending.add(row);
                }return;
            }
            if(!"MEMBERSHIP_COMPLETE".equals(status)||pending.isEmpty())throw new IOException("Invalid membership manifest");
            pending.add(row);
            List<String> ids=new ArrayList<>();
            for(int i=1;i<pending.size()-1;i++)ids.addAll(Arrays.asList(pending.get(i).get(8).split(",",-1)));
            long time;
            try{time=Long.parseLong(row.get(3));}catch(NumberFormatException e){throw new IOException("Invalid membership manifest");}
            R86Membership candidate=new R86Membership(scope,time,ids);
            if(!candidate.rows().equals(pending))throw new IOException("Invalid membership manifest");
            if(latest!=null&&(candidate.at<latest.at||candidate.at==latest.at&&!candidate.hash.equals(latest.hash)))throw new IOException("Conflicting membership history");
            latest=candidate;pending.clear();
        }
        boolean changed(R86Membership next)throws IOException{
            if(latest!=null&&(next.at<latest.at||next.at==latest.at&&!next.hash.equals(latest.hash)))throw new IOException("Conflicting membership history");
            return latest==null||!latest.hash.equals(next.hash);
        }
        String summary(R86Membership next){
            if(latest==null)return "Membership: initial complete snapshot, "+next.copies.size()+" owned copies.";
            int added=0,absent=0;
            for(String id:next.copies)if(!latest.copies.contains(id))added++;
            for(String id:latest.copies)if(!next.copies.contains(id))absent++;
            return "Membership: "+next.copies.size()+" owned copies; "+added+" added to set, "+absent+" absent from new complete set. History retained.";
        }
    }
}
