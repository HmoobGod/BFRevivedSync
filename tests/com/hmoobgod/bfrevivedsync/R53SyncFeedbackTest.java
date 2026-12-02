package com.hmoobgod.bfrevivedsync;
import java.util.*;
public final class R53SyncFeedbackTest {
    private static int checks;
    private static void check(boolean ok){checks++;if(!ok)throw new AssertionError("check "+checks);}
    private static Map<String,String> map(String... pairs){Map<String,String> m=new LinkedHashMap<>();for(int i=0;i<pairs.length;i+=2)m.put(pairs[i],pairs[i+1]);return m;}
    public static void main(String[] args){
        R53SyncFeedback f=R53SyncFeedback.captured(map("UNITS","NOT_CAPTURED","A","WRITTEN","B","ALREADY_PRESENT"));
        check(f.success);check(f.status.contains("1 new drafts"));check(f.status.contains("1 already present"));check(f.status.contains("Units not scanned"));
        check(R53SyncFeedback.captured(map("UNITS","NOT_CAPTURED","A","ALREADY_PRESENT")).success);
        check(R53SyncFeedback.captured(map("UNITS","WRITTEN")).success);
        check(R53SyncFeedback.captured(map("UNITS","ALREADY_PRESENT")).success);
        f=R53SyncFeedback.captured(map("UNITS","NOT_CAPTURED","A","WRITTEN","B","FAILED"));check(!f.success);check(f.status.contains("1 unconfirmed outcomes"));
        check(!R53SyncFeedback.captured(map("UNITS","FAILED","A","WRITTEN")).success);
        check(!R53SyncFeedback.captured(map("UNITS","NOT_CAPTURED","A","CONFLICT")).success);
        check(!R53SyncFeedback.captured(map("UNITS","NOT_CAPTURED","A","UNKNOWN")).success);
        check(!R53SyncFeedback.captured(map("UNITS","NOT_CAPTURED","A",null)).success);
        check(!R53SyncFeedback.captured(map("UNITS","NOT_CAPTURED")).success);
        check(!R53SyncFeedback.captured(map("A","WRITTEN")).success);
        check(!R53SyncFeedback.captured(map()).success);
        System.out.println(checks+"/"+checks+" R53 sync feedback assertions PASS");
    }
}
