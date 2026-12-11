package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;

/** Pure Java codec parity; Android's actual parser is separately instrumented. */
public final class AiPackedDetailsTest {
    static void check(boolean ok)throws IOException{require(ok,"R149 packed assertion");}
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
        System.out.println("R149 packed Java/Python canonical parity, round trip and corrupt part rejection PASS (host decoder fixture; Android parser pending)");
    }
}
