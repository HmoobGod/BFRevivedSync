package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.*;
import java.nio.charset.StandardCharsets;

/** Deterministic bounded RAW-append parts, at whole-record boundaries.
 * A part is a provisional snapshot, not a verified identity or inventory total.
 * Never changes the representation of a snapshot that fits the existing budget. */
final class ProvisionalUnitChunks {
    static final long LIMIT=1_800_000;
    // Conservative upper bound for Android JSON encoding (including escaping,
    // brackets, commas, UTF-8, and a bounded request envelope).
    static long rowBytes(List<String> row){
        long n=4;
        for(String cell:row){
            n+=3;
            for(int i=0;i<cell.length();i++){
                char c=cell.charAt(i);
                n+=c<32||c>126||"<>&='".indexOf(c)>=0?6:c=='"'||c=='\\'||c=='/'?2:1;
            }
        }
        return n;
    }
    static long bytes(List<List<String>> rows){long n=128;for(List<String> row:rows)n+=rowBytes(row);return n;}
    private static List<String> withId(List<String> row,String id){List<String> result=new ArrayList<>(row);result.set(0,id);return Collections.unmodifiableList(result);}
    private static List<List<String>> part(ProvisionalUnitSnapshot snapshot,List<List<String>> records,int number){
        String key="bf-unit-part-v1:"+snapshot.id()+":"+number;
        StringBuilder id=new StringBuilder("provisional-");for(byte b:EvidenceStore.hash(key.getBytes(StandardCharsets.UTF_8)))id.append(String.format(Locale.ROOT,"%02x",b&255));
        List<List<String>> out=new ArrayList<>();out.add(withId(snapshot.rows().get(0),id.toString()));for(List<String> row:records)out.add(withId(row,id.toString()));return Collections.unmodifiableList(out);
    }
    static List<List<List<String>>> partition(ProvisionalUnitSnapshot snapshot)throws IOException{
        return partition(snapshot,LIMIT,Integer.MAX_VALUE);
    }
    static List<List<List<String>>> partition(ProvisionalUnitSnapshot snapshot,long limit,int maxRows)throws IOException{
        Objects.requireNonNull(snapshot);List<List<String>> rows=snapshot.rows();
        if(bytes(rows)<=limit&&rows.size()<=maxRows)return Collections.singletonList(rows);
        List<List<List<String>>> result=new ArrayList<>();List<List<String>> staged=new ArrayList<>();long base=128+rowBytes(rows.get(0)),size=base;
        int pos=1;
        while(pos<rows.size()){
            int end=pos+1;List<String> start=rows.get(pos);
            if(!"PROVISIONAL_RECORD".equals(start.get(11)))throw new IOException("unit record start");
            String rec=start.get(5);long length=rowBytes(start);
            while(end<rows.size()&&!"PROVISIONAL_RECORD".equals(rows.get(end).get(11))){List<String> row=rows.get(end++);if(!rec.equals(row.get(5)))throw new IOException("unit record boundary");length+=rowBytes(row);}
            if(base+length>limit||end-pos+1>maxRows)throw new IOException("unit record exceeds append budget");
            if(size+length>limit||staged.size()+end-pos+1>maxRows){result.add(part(snapshot,staged,result.size()+1));staged.clear();size=base;}
            staged.addAll(rows.subList(pos,end));size+=length;pos=end;
        }
        if(!staged.isEmpty())result.add(part(snapshot,staged,result.size()+1));
        return Collections.unmodifiableList(result);
    }
}
