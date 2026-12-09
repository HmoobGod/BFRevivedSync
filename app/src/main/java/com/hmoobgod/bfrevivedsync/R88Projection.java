package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.util.*;

/** Machine-owned, literal, disposable view. Ledger remains authoritative. */
final class R88Projection {
    static final int ID=2088, WIDTH=9, MAX_ROWS=10002, PAGE=1000, MAX_BYTES=2000000;
    static final String TAB="BF Sync Current and History v1", MAGIC="BF_SYNC_MATERIALIZED_V1";
    static final String CURRENT="Current at complete capture", HISTORICAL="Historical - not in complete capture";
    static final List<String> HEADER=Arrays.asList("Copy ID","Unit ID","Name","Rarity","Element","Level","Type","Omni boost","Membership");
    static final List<String> KEYS=Arrays.asList("unit_id","name","rarity","element","level","type","omni_boost");
    static final String LABEL="Latest observed fields; membership from complete manifest";
    static final String APPROVED="12sx7-_t9T0k2UdcNzR6ofUT4jUaHvh_mhGjFenxFoEo";
    static List<String> blank(){return Collections.nCopies(WIDTH,"");}
    static String digest(List<List<String>> data)throws IOException{
        ByteArrayOutputStream buf=new ByteArrayOutputStream();DataOutputStream out=new DataOutputStream(buf);
        out.writeInt(data.size());
        for(List<String> row:data){if(row.size()!=WIDTH)throw new IOException("projection shape");for(String cell:row)out.writeUTF(cell);}
        out.flush();return R90Fast.hex(EvidenceStore.hash(buf.toByteArray()));
    }
    static List<List<String>> make(R86Membership member,Map<String,Map<String,String>> units)throws IOException{
        if(member==null||units.size()+2>MAX_ROWS||!units.keySet().containsAll(member.copies))throw new IOException("projection membership");
        List<List<String>> data=new ArrayList<>();TreeSet<String> ids=new TreeSet<>(units.keySet());
        for(boolean current:new boolean[]{true,false})for(String id:ids){
            if(member.copies.contains(id)!=current)continue;
            if(!R90Fast.id(id))throw new IOException("projection copy");
            List<String> row=new ArrayList<>();row.add(id);
            Map<String,String> fields=units.get(id);
            for(String key:KEYS){
                String v=fields.get(key);
                row.add(v!=null&&R73BulkData.validField("UNITS",key,v)?v:"");
            }
            if(row.get(1).isEmpty())throw new IOException("projection unit identity");
            row.add(current?CURRENT:HISTORICAL);data.add(row);
        }
        List<List<String>> rows=new ArrayList<>();
        rows.add(Arrays.asList(MAGIC,member.scope,Long.toString(member.at),Integer.toString(member.copies.size()),member.hash,digest(data),Integer.toString(data.size()),LABEL,""));
        rows.add(HEADER);rows.addAll(data);validate(rows,member.scope);return rows;
    }
    /** Exact previous table including trailing blank cells; reject user edits,
     * wrong scope, malformed metadata, duplicate ids, invalid membership or fields. */
    static List<List<String>> validate(List<List<String>> rows,String scope)throws IOException{
        if(rows==null||rows.size()<3||rows.size()>MAX_ROWS||!HEADER.equals(rows.get(1)))throw new IOException("projection ownership");
        for(List<String> row:rows)if(row==null||row.size()!=WIDTH||row.contains(null))throw new IOException("projection shape");
        List<String> m=rows.get(0);int current,total;long at;
        try{current=Integer.parseInt(m.get(3));total=Integer.parseInt(m.get(6));at=Long.parseLong(m.get(2));}catch(NumberFormatException e){throw new IOException("projection metadata");}
        if(!MAGIC.equals(m.get(0))||!scope.equals(m.get(1))||!LABEL.equals(m.get(7))||!m.get(8).isEmpty()||current<1||total<current||total>rows.size()-2)throw new IOException("projection ownership");
        List<List<String>> data=rows.subList(2,total+2);
        if(!digest(data).equals(m.get(5)))throw new IOException("projection edited");
        Set<String> all=new HashSet<>();List<String> owned=new ArrayList<>();
        for(int i=0;i<data.size();i++){
            List<String> row=data.get(i);String id=row.get(0);
            if(!R90Fast.id(id)||!all.add(id)||!R73BulkData.validField("UNITS","unit_id",row.get(1)))throw new IOException("projection copy");
            for(int j=1;j<=KEYS.size();j++)if(!row.get(j).isEmpty()&&!R73BulkData.validField("UNITS",KEYS.get(j-1),row.get(j)))throw new IOException("projection field");
            if(i<current){if(!CURRENT.equals(row.get(8)))throw new IOException("projection membership");owned.add(id);}
            else if(!HISTORICAL.equals(row.get(8)))throw new IOException("projection membership");
        }
        R86Membership manifest=new R86Membership(scope,at,owned);
        if(!manifest.hash.equals(m.get(4)))throw new IOException("projection membership");
        for(int i=total+2;i<rows.size();i++)if(!blank().equals(rows.get(i)))throw new IOException("projection edited");
        return rows.subList(0,total+2);
    }
    interface IO {
        /** -1 = absent, positive = exact owned tab row capacity. */
        int capacity()throws IOException;
        long revision()throws IOException;
        List<List<String>> read(int first,int last)throws IOException;
        default List<List<List<String>>> readPages(List<R89ReadBatch.Range> ranges)throws IOException{
            List<List<List<String>>> pages=new ArrayList<>();
            for(R89ReadBatch.Range r:ranges)pages.add(read(r.first,r.last));
            return pages;
        }
        default void verifyLedger(long revision)throws IOException{throw new IOException("projection source proof unavailable");}
        default void verifiedUnchanged(long revision){}
        default void verifiedWrite(long revision,boolean cleanAcknowledgement){}
        void replace(int capacity,List<List<String>> rows)throws IOException;
        default void replaceDelta(int capacity,List<List<String>> prior,List<List<String>> rows)throws IOException{replace(capacity,rows);}
    }
    static String publish(String scope,List<List<String>> rows,IO io)throws IOException{
        return publish(scope,rows,io,-1);
    }
    static String publish(String scope,List<List<String>> rows,IO io,long expectedRevision)throws IOException{
        return publish(scope,rows,io,expectedRevision,false);
    }
    private static final class Base {
        final long revision; final int capacity; final List<List<String>> prior;
        Base(long revision,int capacity,List<List<String>> prior){this.revision=revision;this.capacity=capacity;this.prior=prior;}
    }
    private static Base readBase(String scope,List<List<String>> rows,IO io,long revision)throws IOException{
        int capacity=io.capacity();
        if(capacity!=-1&&(capacity<3||capacity>MAX_ROWS))throw new IOException("projection capacity");
        List<List<String>> prior=null;
        if(capacity>0){
            prior=validate(readAll(io,capacity),scope);
            long oldAt=Long.parseLong(prior.get(0).get(2)),newAt=Long.parseLong(rows.get(0).get(2));
            if(oldAt>newAt||oldAt==newAt&&!prior.get(0).get(4).equals(rows.get(0).get(4)))throw new IOException("projection newer or conflicting membership");
        }
        return new Base(revision,capacity,prior);
    }
    static String publish(String scope,List<List<String>> rows,IO io,long expectedRevision,boolean observed)throws IOException{
        validate(rows,scope);
        final Base base;
        if(observed){
            base=R112StableRead.prove(expectedRevision,io::revision,at->{
                if(at!=expectedRevision)io.verifyLedger(at);
                return readBase(scope,rows,io,at);
            });
        }else{
            long before=io.revision();if(before<=0)throw new IOException("projection revision unavailable");
            if(expectedRevision>0&&before!=expectedRevision)throw new IOException("projection concurrent edit");
            base=readBase(scope,rows,io,before);
            if(io.revision()!=before)throw new IOException("projection concurrent edit");
        }
        int capacity=base.capacity;
        List<List<String>> prior=base.prior;
        if(prior!=null&&prior.equals(rows)){
            io.verifiedUnchanged(base.revision);
            return "Spreadsheet roster: unchanged; exact readback verified.";
        }
        // One atomic Sheets batchUpdate. Never blindly repeat a failed write.
        IOException uncertain=null;
        try{io.replaceDelta(capacity,prior,rows);}catch(SheetsRateLimit limited){throw limited;}catch(IOException e){uncertain=e;}
        final long verifiedRevision;
        try{
            verifiedRevision=R93ProjectionReadback.verify(io,scope,rows,Math.max(capacity,rows.size()));
        }catch(SheetsRateLimit limited){throw limited;}
        catch(IOException verify){if(uncertain!=null)throw uncertain;throw verify;}
        io.verifiedWrite(verifiedRevision,uncertain==null);
        return "Spreadsheet roster: verified; "+rows.get(0).get(3)+" current, "+(Integer.parseInt(rows.get(0).get(6))-Integer.parseInt(rows.get(0).get(3)))+" historical.";
    }
    static List<List<String>> readAll(IO io,int n)throws IOException{
        if(n<3||n>MAX_ROWS)throw new IOException("projection capacity");
        List<List<String>> rows=new ArrayList<>();
        for(int first=1;first<=n;first+=PAGE*R89ReadBatch.PROJECTION_GROUP){
            List<R89ReadBatch.Range> ranges=R89ReadBatch.ranges(first,n,PAGE,R89ReadBatch.PROJECTION_GROUP);
            List<List<List<String>>> pages=io.readPages(ranges);
            R89ReadBatch.checkShape(ranges,pages,true);
            for(List<List<String>> part:pages)rows.addAll(part);
        }return rows;
    }
}
