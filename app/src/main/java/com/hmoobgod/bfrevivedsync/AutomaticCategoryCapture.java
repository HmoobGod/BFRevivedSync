package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.*;

/** The automatic path may use only the already-established explicit selection grammar.
 * No click, navigation, quantity inference, account or completeness claim. */
final class AutomaticCategoryCapture {
    static String selectedCategory(List<String> categories,List<String> tabs,int hint,int selectedCount){
        if(categories==null||tabs==null||categories.isEmpty()||categories.size()>3||tabs.size()<2||tabs.size()>32||selectedCount!=1||hint<0||hint>=tabs.size()||new HashSet<>(categories).size()!=categories.size()||new HashSet<>(tabs).size()!=tabs.size())return null;
        if(!Arrays.asList("ITEMS","SPHERES","SQUADS").containsAll(categories))return null;
        String label=tabs.get(hint);
        if(label==null)return null;
        String category=label.matches("Spheres [0-9]{1,6}")?"SPHERES":label.matches("(Usable|Materials|Evolution) [0-9]{1,6}")?"ITEMS":null;
        return category!=null&&categories.contains(category)?category:null;
    }
    /** Current live capture route: explicit account observations have a temporal sequence.
     * A -> B -> A is a new observation, not a duplicate of the old A. Only suppress identical
     * latest evidence. Other views keep global content dedup because overlapping windows cannot
     * establish an ordered inventory state or stable copy membership. */
    static Map<String,ProvisionalCategorySnapshot> stageCurrent(ProvisionalCategorySnapshot candidate,Map<String,ProvisionalCategorySnapshot> prior)throws IOException{
        Objects.requireNonNull(candidate);Objects.requireNonNull(prior);
        if(candidate.openedEvidence()){
            ProvisionalCategorySnapshot latest=null;boolean tie=false;
            for(ProvisionalCategorySnapshot old:prior.values())if(old.openedEvidence()&&candidate.category.equals(old.category)&&Objects.equals(candidate.tab,old.tab)){
                if(latest==null||old.observedAt()>latest.observedAt()){latest=old;tie=false;}
                else if(old.observedAt()==latest.observedAt()&&!old.sameEvidence(latest))tie=true;
            }
            if(latest==null)return stage(candidate,prior);
            if(!tie&&candidate.sameEvidence(latest))return Collections.unmodifiableMap(new LinkedHashMap<>(prior));
            if(candidate.observedAt()<=latest.observedAt())throw new IOException("opened observation clock did not advance");
            if(prior.values().stream().noneMatch(candidate::sameEvidence))return stage(candidate,prior);
            ProvisionalCategorySnapshot repeat=candidate.retainOpenedRecurrence();
            Map<String,ProvisionalCategorySnapshot> staged=new LinkedHashMap<>(prior);
            if(staged.putIfAbsent(repeat.draftKey(),repeat)!=null)throw new IOException("opened recurrence conflict");
            CategoryDraftArchive.encode(staged.values());return Collections.unmodifiableMap(staged);
        }
        if(!"ACCOUNT".equals(candidate.category)||candidate.tab!=null){
            Map<String,ProvisionalCategorySnapshot> staged=stage(candidate,prior);
            if(!staged.equals(prior)||!PublicItemCatalog.item(candidate.category)||!QuantityEvidence.recurrence(candidate,prior.values()))return staged;
            ProvisionalCategorySnapshot repeat=(candidate.canPreserveView()?candidate.asObservedView():candidate).retainQuantityRecurrence();
            Map<String,ProvisionalCategorySnapshot> changed=new LinkedHashMap<>(prior);
            if(changed.putIfAbsent(repeat.draftKey(),repeat)!=null)throw new IOException("quantity recurrence conflict");
            CategoryDraftArchive.encode(changed.values());return Collections.unmodifiableMap(changed);
        }
        ProvisionalCategorySnapshot latest=null;boolean tie=false;
        for(ProvisionalCategorySnapshot s:prior.values())if("ACCOUNT".equals(s.category)&&s.tab==null){
            if(latest==null||s.observedAt()>latest.observedAt()){latest=s;tie=false;}
            else if(s.observedAt()==latest.observedAt()&&!s.sameEvidence(latest))tie=true;
        }
        if(latest==null)return stage(candidate,prior);
        if(!tie&&candidate.sameEvidence(latest))return Collections.unmodifiableMap(new LinkedHashMap<>(prior));
        if(candidate.observedAt()<=latest.observedAt())throw new IOException("account observation clock did not advance");
        if(prior.values().stream().noneMatch(candidate::sameEvidence))return stage(candidate,prior);
        ProvisionalCategorySnapshot recurrence=candidate.retainAccountRecurrence();
        Map<String,ProvisionalCategorySnapshot> staged=new LinkedHashMap<>(prior);
        if(staged.putIfAbsent(recurrence.draftKey(),recurrence)!=null)throw new IOException("account recurrence conflict");
        CategoryDraftArchive.encode(staged.values());return Collections.unmodifiableMap(staged);
    }
    /** Identical rendered observations preserve their previous IDs and timestamps.
     * A changed view remains a separate provisional draft where the existing archive permits it. */
    static Map<String,ProvisionalCategorySnapshot> stage(ProvisionalCategorySnapshot candidate,Map<String,ProvisionalCategorySnapshot> prior)throws IOException{
        Objects.requireNonNull(candidate);Objects.requireNonNull(prior);
        Map<String,ProvisionalCategorySnapshot> staged=new LinkedHashMap<>(prior);
        ProvisionalCategorySnapshot prepared=CategoryDraftArchive.prepareDraft(candidate,staged.values());
        if(prepared!=null&&!prepared.sameObservation(staged.get(prepared.draftKey()))){
            if(staged.values().stream().anyMatch(prepared::sameEvidence))return Collections.unmodifiableMap(staged);
            if(staged.containsKey(prepared.draftKey()))prepared=prepared.retainDistinct();
            if(staged.containsKey(prepared.draftKey()))throw new IOException("retained key conflict");
            staged.put(prepared.draftKey(),prepared);
        }
        // Validate bounds before returning a staged state; original map remains untouched.
        CategoryDraftArchive.encode(staged.values());
        return Collections.unmodifiableMap(staged);
    }
}
