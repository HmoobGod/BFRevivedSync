package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;
public final class R87RosterCacheTest {
    static int n;
    static void check(boolean ok){if(!ok)throw new AssertionError("cache check "+n);n++;}
    interface Work{void run()throws IOException;}
    static void reject(Work w)throws IOException{try{w.run();throw new AssertionError("accepted corrupt cache");}catch(IOException e){n++;}}
    public static void main(String[] args)throws Exception{
        String target="approved-tracker-123";
        ProvisionalUnitSnapshot capture=R86MembershipTest.snapshot(100,1,4083);
        R87RosterCache cache=R87RosterCache.from(target,capture);
        byte[] bytes=cache.encode();
        R87RosterCache restored=R87RosterCache.decode(bytes);
        check(restored.rows().equals(R86Roster.rows(capture)));
        check(restored.rows().size()==4083);
        check(restored.approved(target,cache.marker()));
        check(!restored.approved("different-tracker-123",cache.marker()));
        check(!restored.approved(target,""));
        check(!restored.approved(target,cache.marker().replace(":100:",":99:")));
        check(bytes.length<R87RosterCache.LIMIT);
        byte[] broken=bytes.clone();broken[40]^=1;reject(()->R87RosterCache.decode(broken));
        reject(()->R87RosterCache.decode(Arrays.copyOf(bytes,bytes.length-1)));
        reject(()->R87RosterCache.decode(null));
        check(restored.hash.equals(R86Membership.from(capture).hash));
        System.out.println(n+" R87 verified roster cache assertions passed");
    }
}
