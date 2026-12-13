package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.util.*;

/** Offline delta proof over a saved, independently verified ledger prefix.
 * Caller supplies an independently verified final ledger index from the same
 * tracker/account. This checks exact suffix parity, not network/game freshness.
 * Never use a local digest alone to authorize remote cache reuse. */
final class R190ChangeIndex {
    private static final int MAX_SUFFIX=100000, MAX_EVENTS=50000;
    private static final List<String> UNKNOWN=Arrays.asList("","","UNVERIFIED");
    private R190ChangeIndex(){}

    static String write(byte[] prefix, String tracker, String scope, Iterable<List<String>> suffix,
            R80BulkIndex verifiedEnd, OutputStream out)throws IOException {
        R80BulkIndex cursor=R80BulkIndex.decodeLocalCheckpoint(prefix,tracker,scope);
        if(verifiedEnd==null||!scope.equals(verifiedEnd.scope)||verifiedEnd.writes()!=0||
            verifiedEnd.version()<cursor.version()||!cursor.completeMembershipAvailable()||
            !verifiedEnd.completeMembershipAvailable())throw new IOException("delta source proof");
        int first=cursor.lastRow(), end=verifiedEnd.lastRow();long startRevision=cursor.version();
        String startHash=cursor.historyDigestHex();
        if(end<first||end-first>MAX_SUFFIX||(end>first&&verifiedEnd.version()==startRevision))
            throw new IOException("delta range or revision");
        Capture changes=new Capture(cursor);
        for(List<String> row:suffix){
            if(cursor.lastRow()>=end||row==null||row.size()!=12||row.contains(null))throw new IOException("delta suffix shape");
            changes.observe(cursor,row);
        }
        if(!cursor.sameHistory(verifiedEnd)||!cursor.completeMembershipAvailable()||
            !changes.membership.hash.equals(verifiedEnd.changeMembership().hash))throw new IOException("delta suffix proof mismatch");
        return changes.write(verifiedEnd,out);
    }

    /** Same recorder for offline suffix replay and already-confirmed live appends.
     * No additional field map, full ledger scan, or network access. */
    static final class Capture {
        final int first;
        private final R80BulkIndex cursorIndex;
        private int seen;
        final long startRevision;
        final String startHash,scope;
        final R86Membership initial;
        R86Membership membership;
        final List<List<String>> events=AiTables.table("ledger_row","category","entity_id","field","old_value",
            "new_value","old_state","new_state","old_recorded_at","new_recorded_at","status","observation_id","recommendation_status");
        private int audited=-1,changedFields;
        private long chars;
        private boolean refused;
        Capture(R80BulkIndex index)throws IOException {
            cursorIndex=index;seen=first=index.lastRow();startRevision=index.version();startHash=index.historyDigestHex();scope=index.scope;
            initial=membership=index.changeMembership();
            if(initial==null||startRevision<=0||index.writes()!=0)throw new IOException("delta baseline unavailable");
        }
        void audited(int count){audited=count;}
        int unchangedFields(){return audited<0?-1:audited-changedFields;}
        int eventCount(){return events.size()-1;}
        boolean auditedCapture(){return audited>=0&&changedFields<=audited;}
        void observe(R80BulkIndex cursor,List<String> row)throws IOException {
            if(cursor!=cursorIndex||cursor.lastRow()!=seen)throw new IOException("delta recorder cursor");
            if(refused){cursor.observe(row);seen=cursor.lastRow();return;}
            boolean field=scope.equals(row.get(1))&&R73BulkData.SOURCE.equals(row.get(10))&&
                ProvisionalUnitSnapshot.COVERAGE.equals(row.get(4))&&"PROVISIONAL_FIELD".equals(row.get(11));
            String key=field?row.get(2)+":"+row.get(5)+":"+row.get(7):"";
            List<String> before=field?cursor.changeField(key):null;
            cursor.observe(row);seen=cursor.lastRow();
            if(field){
                changedFields++;
                List<String> after=cursor.changeField(key);
                if(after!=null&&!sameState(before,after)){
                    List<String> old=before==null?UNKNOWN:before;
                    String status="UNVERIFIED".equals(after.get(2))?"UNVERIFIED":before==null?"NEW":"CHANGED";
                    add(cursor.lastRow(),row.get(2),row.get(5),row.get(7),old,after,status,row.get(0));
                }
            }
            if(scope.equals(row.get(1))&&R86Membership.SOURCE.equals(row.get(10))&&"MEMBERSHIP_COMPLETE".equals(row.get(11))){
                R86Membership next=cursor.changeMembership();
                if(next==null){refused=true;return;}
                for(String id:next.copies)if(!membership.copies.contains(id))
                    add(cursor.lastRow(),"UNITS","bulk-"+id,"membership",member(false,membership.at),member(true,next.at),"NEW",row.get(0));
                for(String id:membership.copies)if(!next.copies.contains(id))
                    add(cursor.lastRow(),"UNITS","bulk-"+id,"membership",member(true,membership.at),member(false,next.at),"ABSENT",row.get(0));
                membership=next;
            }
        }
        private void add(int n,String category,String id,String field,List<String> old,List<String> next,String status,String observation){
            if(refused)return;
            List<String> row=Arrays.asList(Integer.toString(n),category,id,field,old.get(0),next.get(0),old.get(2),next.get(2),old.get(1),next.get(1),status,observation,"");
            for(String cell:row)chars+=cell.length();
            // Bound the optional report independently of the authoritative index.
            if(events.size()>MAX_EVENTS||chars>R191ChangeJournal.REPORT_LIMIT){refused=true;events.subList(1,events.size()).clear();return;}
            events.add(row);
        }
        void validate(R80BulkIndex end)throws IOException {
            if(refused||end==null||!scope.equals(end.scope)||end.writes()!=0||end.version()<startRevision||
                end.lastRow()<first||end.lastRow()-first>MAX_SUFFIX||!end.completeMembershipAvailable()||
                !membership.hash.equals(end.changeMembership().hash)||seen!=end.lastRow()||!cursorIndex.sameHistory(end)||
                (audited>=0&&!auditedCapture()))throw new IOException("delta report unavailable");
        }
        String write(R80BulkIndex end,OutputStream out)throws IOException {
            validate(end);
            int overlap=0;for(String id:membership.copies)if(initial.copies.contains(id))overlap++;
            List<List<String>> meta=AiTables.table("key","value");
            AiTables.row(meta,"schema","bf-ledger-delta-v2");
            AiTables.row(meta,"proof","EXACT_LEDGER_SUFFIX_MATCH_NOT_GAME_FRESHNESS");
            AiTables.row(meta,"from_revision",Long.toString(startRevision));
            AiTables.row(meta,"to_revision",Long.toString(end.version()));
            AiTables.row(meta,"from_row",Integer.toString(first));
            AiTables.row(meta,"to_row",Integer.toString(end.lastRow()));
            AiTables.row(meta,"from_history_sha256",startHash);
            AiTables.row(meta,"to_history_sha256",end.historyDigestHex());
            AiTables.row(meta,"current_membership_sha256",membership.hash);
            AiTables.row(meta,"current_membership_at",Long.toString(membership.at));
            AiTables.row(meta,"membership_endpoint_overlap",Integer.toString(overlap));
            AiTables.row(meta,"captured_unchanged_field_count",audited<0?"UNVERIFIED":Integer.toString(unchangedFields()));
            AiTables.row(meta,"event_count",Integer.toString(eventCount()));
            Map<String,List<List<String>>> tables=new TreeMap<>();tables.put("Change events",events);tables.put("Change metadata",meta);
            return AiExport.write(tables,out,R191ChangeJournal.REPORT_LIMIT);
        }
    }
    private static boolean sameState(List<String> a,List<String> b){
        return a!=null&&a.get(0).equals(b.get(0))&&a.get(2).equals(b.get(2));
    }
    private static List<String> member(boolean present,long at){return Arrays.asList(present?"PRESENT":"ABSENT",Long.toString(at),"COMPLETE_MEMBERSHIP");}
}
