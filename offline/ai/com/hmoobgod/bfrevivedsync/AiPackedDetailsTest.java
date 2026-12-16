package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;

/** Pure Java codec parity; Android's actual parser is separately instrumented. */
public final class AiPackedDetailsTest {
    static void check(boolean ok)throws IOException{require(ok,"R149 packed assertion");}
    // Generate rows lazily at the current account scale. Independently encode
    // each complete group using the original canonical list encoder, and compare
    // every physical part and both digests without retaining a second full table.
    private static List<String> scaleRow(int copy,int field){
        String text=field==0?"quote\"\\\n🦋":"";
        return Arrays.asList(Integer.toString(copy),"field"+field,text,copy<=3561?"LAST_RECORDED":"HISTORICAL_LAST_RECORDED","10","fixture");
    }
    private static void refuse(Iterable<List<String>> rows)throws Exception{
        try{AiPackedDetails.pack(rows);throw new AssertionError("invalid packed input accepted");}catch(IOException expected){}
    }
    private static void currentScale()throws Exception{
        final int copies=9139,fields=28;
        Iterable<List<String>> logical=()->new Iterator<List<String>>(){
            int pos=-1;
            public boolean hasNext(){return pos<copies*fields;}
            public List<String> next(){if(!hasNext())throw new NoSuchElementException();int n=pos++;return n<0?AiCompactDetails.HEADER:scaleRow(n/fields+1,n%fields);}
        };
        AiPackedDetails.Packed packed=AiPackedDetails.pack(logical);
        check(packed.logicalRows==1+copies*fields);
        AiCompactDetails.HashRows hash=new AiCompactDetails.HashRows();int physical=1;
        for(int id=0;id<=copies;id++){
            List<List<String>> group=new ArrayList<>();
            if(id==0)group.add(AiCompactDetails.HEADER);else for(int f=0;f<fields;f++)group.add(scaleRow(id,f));
            for(List<String> row:group)hash.add(encode(row));
            byte[] raw=encode(group);int part=0;
            for(int start=0;start<raw.length;){int end=Math.min(start+AiPackedDetails.PART_BYTES,raw.length);
                while(end<raw.length&&(raw[end]&0xc0)==0x80)end--;
                check(packed.rows.get(physical++).equals(Arrays.asList(id==0?"HEADER":Integer.toString(id),Integer.toString(part++),new String(raw,start,end-start,java.nio.charset.StandardCharsets.UTF_8))));start=end;}
        }
        check(physical==packed.rows.size()&&hash.finish().equals(packed.logicalSha));
        check(AiStagePlan.tableDigest(packed.rows).equals(packed.physicalSha));
        // Row cap, byte cap, duplicate disjoint group and malformed UTF-16.
        List<List<String>> edge=new ArrayList<>();edge.add(AiCompactDetails.HEADER);
        for(int i=0;i<AiCompactDetails.MAX_GROUP_ROWS;i++)edge.add(scaleRow(1,i));
        check(AiPackedDetails.pack(edge).logicalRows==AiCompactDetails.MAX_GROUP_ROWS+1);
        edge.add(scaleRow(1,9999));refuse(edge);
        String large=String.join("",Collections.nCopies(20000,"x"));edge.clear();edge.add(AiCompactDetails.HEADER);
        for(int i=0;i<106;i++)edge.add(Arrays.asList("1","field"+i,large,"UNKNOWN","",""));refuse(edge);
        refuse(Arrays.asList(AiCompactDetails.HEADER,scaleRow(1,0),scaleRow(2,0),scaleRow(1,1)));
        refuse(Arrays.asList(AiCompactDetails.HEADER,Arrays.asList("1","bad",String.valueOf((char)0xd800),"UNKNOWN","","")));
        refuse(Collections.emptyList());
        System.out.println("R225 current-scale logical="+packed.logicalRows+" physical="+packed.rows.size()+" logical_sha="+packed.logicalSha+" physical_sha="+packed.physicalSha+" exact parts and limits PASS");
    }
    public static void main(String[] args)throws Exception{
        String id="9007199254740993";
        List<List<String>> rows=Arrays.asList(AiCompactDetails.HEADER,
            Arrays.asList(id,"level",String.join("",Collections.nCopies(5000,"🦋"))+"\n=1","LAST_RECORDED","10","fixture"),
            Arrays.asList(id,"name","quote\"\\","UNKNOWN","",""),
            Arrays.asList("3","level","149","HISTORICAL_LAST_RECORDED","8","fixture"));
        AiPackedDetails.Packed p=AiPackedDetails.pack(rows);
        check(p.rows.size()==6&&p.logicalRows==4);
        check(p.logicalSha.equals("f552d3fd940b009c9a1f7f7b21717501189c79219c8b90769c7d2df51e039fa9"));
        check(p.physicalSha.equals("4a2985d8d0303f109ddd677131902cf8bb46087ce9c636b66aac477ce3d63d71"));
        Map<String,List<List<String>>> groups=new HashMap<>();for(List<List<String>> part:Arrays.asList(rows.subList(0,1),rows.subList(1,3),rows.subList(3,4)))groups.put(new String(encode(part),java.nio.charset.StandardCharsets.UTF_8),part);
        AiPackedDetails.Decoder lookup=payload->{List<List<String>> group=groups.get(payload);require(group!=null,"fixture group");return group;};
        List<List<String>> actual=new ArrayList<>();AiPackedDetails.verify(p.rows,p.logicalRows,p.logicalSha,p.physicalSha,lookup,actual::add);check(rows.equals(actual));
        List<List<String>> bad=new ArrayList<>(p.rows);bad.set(2,Arrays.asList(id,"99",bad.get(2).get(2)));try{AiPackedDetails.verify(bad,p.logicalRows,p.logicalSha,p.physicalSha,lookup,null);throw new AssertionError("part corruption accepted");}catch(IOException expected){}
        // Same decoded payload and a newly computed physical hash are not
        // enough: noncanonical UTF-8 split points must still be refused.
        List<List<String>> shifted=new ArrayList<>(p.rows);String left=shifted.get(3).get(2),right=shifted.get(4).get(2);int split=left.offsetByCodePoints(left.length(),-1);
        shifted.set(3,Arrays.asList(id,"1",left.substring(0,split)));shifted.set(4,Arrays.asList(id,"2",left.substring(split)+right));
        try{AiPackedDetails.verify(shifted,p.logicalRows,p.logicalSha,digest(encode(shifted)),lookup,null);throw new AssertionError("noncanonical split accepted");}catch(IOException expected){}
        // An otherwise equivalent parsed group with whitespace is noncanonical.
        List<List<String>> spaced=new ArrayList<>(p.rows);String header=spaced.get(1).get(2);spaced.set(1,Arrays.asList("HEADER","0"," "+header));
        try{AiPackedDetails.verify(spaced,p.logicalRows,p.logicalSha,digest(encode(spaced)),json->lookup.group(json.trim()),null);throw new AssertionError("noncanonical JSON accepted");}catch(IOException expected){}
        currentScale();
        System.out.println("R149 packed Java/Python canonical parity, round trip and corrupt part rejection PASS (host decoder fixture; Android parser pending)");
    }
}
