package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.*;

/** Pure-Java outcome classification; Android tests exercise the real publisher. */
final class R108PendingRecoveryTest {
    private static int checks;
    static List<List<String>> row(String... cells) { return Collections.singletonList(Arrays.asList(cells)); }
    static void check(boolean ok,String label) { if(!ok) throw new AssertionError(label); checks++; }
    static void reject(AiPendingRecovery proof) throws IOException {
        try { proof.state(); throw new AssertionError("expected refusal"); }
        catch(IOException expected) { check(expected.getMessage().equals("Pending AI batch differs from both complete outcomes"),"specific safe refusal"); }
    }
    public static void main(String[] args) throws Exception {
        List<List<String>> blank=row("",""), first=row("1","150"), second=row("2","149");
        for(boolean committed:new boolean[]{false,true}) {
            AiPendingRecovery p=new AiPendingRecovery();
            p.observe(committed?first:blank,blank,first);
            p.observe(committed?second:blank,blank,second);
            check(p.state()==(committed?AiPendingRecovery.State.COMMITTED:AiPendingRecovery.State.UNTOUCHED),"uniform batch outcome");
        }
        for(boolean reversed:new boolean[]{false,true}) {
            AiPendingRecovery mixed=new AiPendingRecovery();
            mixed.observe(reversed?first:blank,blank,first);
            mixed.observe(reversed?blank:second,blank,second);
            reject(mixed);
        }
        AiPendingRecovery partial=new AiPendingRecovery(); partial.observe(row("1",""),blank,first); reject(partial);
        AiPendingRecovery wrong=new AiPendingRecovery(); wrong.observe(row("1","151"),blank,first); reject(wrong);
        AiPendingRecovery missing=new AiPendingRecovery(); missing.observe(Collections.emptyList(),blank,first); reject(missing);
        AiPendingRecovery extra=new AiPendingRecovery(); extra.observe(row("1","150","extra"),blank,first); reject(extra);
        AiPendingRecovery numeric=new AiPendingRecovery(); numeric.observe(Collections.singletonList(Arrays.asList(1,150)),blank,first); reject(numeric);
        reject(new AiPendingRecovery());
        for(String value:new String[]{"old pointer","new pointer","foreign pointer"}) {
            AiPendingRecovery pointer=new AiPendingRecovery(); pointer.observe(row(value),row("old pointer"),row("new pointer"));
            if(value.equals("foreign pointer")) reject(pointer);
            else check(pointer.state()==(value.equals("old pointer")?AiPendingRecovery.State.UNTOUCHED:AiPendingRecovery.State.COMMITTED),"pointer exact outcome");
        }
        AiPendingRecovery neutral=new AiPendingRecovery(); neutral.observe(blank,blank,blank);
        check(neutral.state()==AiPendingRecovery.State.COMMITTED,"identical outcomes require no write");
        System.out.println(checks+" R108 pending outcome assertions passed");
    }
}
