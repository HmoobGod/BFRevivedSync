package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class R173CleanupEvidenceTest {
    static final String TRACKER="FixtureTrackerId_1234567890";
    static final String PACKAGE="com.hmoobgod.bfrevivedsync";
    static int n;
    static void yes(boolean v){if(!v)throw new AssertionError("assertion "+n);n++;}
    interface Work{void run()throws IOException;}
    static void reject(Work w)throws Exception{try{w.run();throw new AssertionError("accepted invalid evidence");}catch(IOException expected){n++;}}
    static Map<String,Boolean> flags(){Map<String,Boolean> f=new TreeMap<>();for(String k:R173CleanupEvidence.FLAGS)f.put(k,false);return f;}
    static List<R173CleanupEvidence.Grid> grids(){List<R173CleanupEvidence.Grid> g=new ArrayList<>();g.add(new R173CleanupEvidence.Grid(1,100,12,"manual"));g.add(new R173CleanupEvidence.Grid(2,1,1,"pointer"));g.add(new R173CleanupEvidence.Grid(3,10,10,"stage:old"));for(int i=4;i<12;i++)g.add(new R173CleanupEvidence.Grid(i,10,20,"stage:active"));return g;}
    static Set<Integer> active(){Set<Integer> ids=new TreeSet<>();for(int i=4;i<12;i++)ids.add(i);return ids;}
    static R173CleanupEvidence.Observation obs(long revision,String pointer,String meta,List<R173CleanupEvidence.Grid> g,Set<Integer> active){return new R173CleanupEvidence.Observation(revision,2,pointer,meta,g,active);}
    static String report(String pkg,R173CleanupEvidence.Observation a,R173CleanupEvidence.Observation b,Map<String,Boolean> f,Map<String,Boolean> l)throws IOException{return new String(R173CleanupEvidence.report(TRACKER,pkg,95,a,b,f,l),StandardCharsets.UTF_8);}
    public static void main(String[] args)throws Exception{
        R173CleanupEvidence.Observation a=obs(364,"pointer","{}",grids(),active());Map<String,Boolean> clean=flags();String ok=report(PACKAGE,a,a,clean,clean);
        yes(ok.contains("\"candidate_ids\":[3]"));yes(ok.contains("\"candidate_cells\":100"));yes(ok.contains("\"allocated_cells\":2901"));yes(ok.contains("\"pending_state_verified\":true"));yes(ok.contains("\"native_ownership_verified\":true"));yes(ok.contains("\"delete_authorized\":false"));yes(ok.contains("\"write_authorized\":false"));yes(ok.contains("\"native_dependencies_verified\":false"));yes(ok.contains("\"archive_content_equality_verified\":false"));
        for(String flag:R173CleanupEvidence.FLAGS){Map<String,Boolean> f=flags();f.put(flag,true);yes(report(PACKAGE,a,a,f,f).contains("\"pending_state_verified\":false"));reject(()->report(PACKAGE,a,a,clean,f));}
        yes(report(PACKAGE+".archive",a,a,clean,clean).contains("\"pending_state_verified\":false"));
        reject(()->report(PACKAGE,a,obs(365,"pointer","{}",grids(),active()),clean,clean));
        reject(()->report(PACKAGE,a,obs(364,"different","{}",grids(),active()),clean,clean));
        reject(()->report(PACKAGE,a,obs(364,"pointer","{\"changed\":true}",grids(),active()),clean,clean));
        List<R173CleanupEvidence.Grid> changed=grids();changed.set(2,new R173CleanupEvidence.Grid(3,11,10,"stage:old"));reject(()->report(PACKAGE,a,obs(364,"pointer","{}",changed,active()),clean,clean));
        Set<Integer> wrong=active();wrong.remove(4);wrong.add(1);R173CleanupEvidence.Observation b=obs(364,"pointer","{}",grids(),wrong);reject(()->report(PACKAGE,b,b,clean,clean));
        List<R173CleanupEvidence.Grid> duplicate=grids();duplicate.add(duplicate.get(0));R173CleanupEvidence.Observation d=obs(364,"pointer","{}",duplicate,active());reject(()->report(PACKAGE,d,d,clean,clean));
        R173CleanupEvidence.Observation invalid=obs(-1,"pointer","{}",grids(),active());reject(()->report(PACKAGE,invalid,invalid,clean,clean));
        Map<String,Boolean> incomplete=flags();incomplete.remove("legacy_intent");reject(()->report(PACKAGE,a,a,incomplete,incomplete));
        System.out.println("R173 cleanup evidence: "+n+" assertions PASS");
    }
}
