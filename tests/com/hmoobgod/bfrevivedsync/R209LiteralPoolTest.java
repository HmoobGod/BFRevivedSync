package com.hmoobgod.bfrevivedsync;
import java.util.*;

/** Count retained object identities, not bytes allocated by Android's parser.
 * The source fixture is fictional. New char arrays simulate decoded literals. */
public final class R209LiteralPoolTest {
    static int checks;
    static void check(boolean ok,String reason){if(!ok)throw new AssertionError(reason);checks++;}
    static String copy(String s){return new String(s.toCharArray());}
    static int count(List<List<String>> rows){Set<String> refs=Collections.newSetFromMap(new IdentityHashMap<String,Boolean>());for(List<String> row:rows)refs.addAll(row);return refs.size();}
    static List<List<String>> decode(List<List<String>> rows,R209LiteralPool pool){
        List<List<String>> out=new ArrayList<>(rows.size());
        for(List<String> row:rows){List<String> next=new ArrayList<>(12);for(String s:row){String v=copy(s);next.add(pool==null?v:pool.share(v));}out.add(next);}return out;
    }
    public static void main(String[] args)throws Exception{
        R209LiteralPool pool=new R209LiteralPool();String a=copy("Aa"),b=copy("BB");
        check(a.hashCode()==b.hashCode()&&!a.equals(b),"collision fixture");
        check(pool.share(a)==a&&pool.share(copy(a))==a,"equal value shares exact identity");
        check(pool.share(b)==b,"collision cannot substitute");
        String again=copy(a);check(pool.share(again)==again,"evicted value correctly restored");
        String composed=copy("\u00e9"),decomposed=copy("e\u0301");
        check(pool.share(composed).equals(composed)&&pool.share(decomposed).equals(decomposed),"unicode not normalized");
        check(pool.share(copy(composed)).equals(composed),"unicode replay");
        check(pool.share(copy(" 001 ")).equals(" 001 "),"leading zero and whitespace");
        check(pool.share(copy("=literal")).equals("=literal"),"literal formula-like text");
        check(pool.share(copy(""))=="","empty sharing");
        char[] chars=new char[129];Arrays.fill(chars,'x');String longA=new String(chars),longB=new String(chars);
        check(pool.share(longA)==longA&&pool.share(longB)==longB,"oversize bypass");
        String separate=copy("Aa");check(new R209LiteralPool().share(separate)==separate,"no global pool");
        for(int i=0;i<20000;i++){String value=copy("id-"+i);if(!pool.share(value).equals(value))throw new AssertionError("collision substitution");}
        check(pool.share(copy("Aa")).equals("Aa"),"bounded churn preserves values");
        List<List<String>> tail=R151PackedLedgerFixture.tail(),rows=R151PackedLedgerFixture.prior(tail.size());rows.addAll(tail);
        R80BulkIndex.HistoryProof old=new R80BulkIndex.HistoryProof(),next=new R80BulkIndex.HistoryProof();
        long before=0,after=0;int pages=0;
        // Three-page response windows; do not keep more than one response alive.
        for(int at=0;at<rows.size();at+=15000){List<List<String>> input=rows.subList(at,Math.min(rows.size(),at+15000));
            List<List<String>> plain=decode(input,null),shared=decode(input,new R209LiteralPool());
            if(!plain.equals(shared)||!input.equals(shared))throw new AssertionError("literal response differs");
            before+=count(plain);after+=count(shared);pages++;
            for(int i=at==0?1:0;i<input.size();i++){old.observe(plain.get(i));next.observe(shared.get(i));}
        }
        check(old.rows()==rows.size()&&old.digestHex().equals(next.digestHex()),"complete ordered digest preserved");
        check(after<before/2,"retained reference identities substantially reduced");
        System.out.println("R209 literal pool: "+checks+" assertions PASS; rows="+rows.size()+" windows="+pages+" distinct_string_identities="+before+"->"+after+" history="+next.digestHex());
    }
}
