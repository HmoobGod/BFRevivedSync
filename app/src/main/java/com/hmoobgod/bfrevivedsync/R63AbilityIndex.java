package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.*;
import java.util.regex.*;

/** Pinned private reference only: candidate template, never a player's selected upgrades. */
final class R63AbilityIndex {
    static final String DETAILS_SHA="6e7484ef8c94070f0fd1c48219cae3e1fff71836ee7e0c3f980b5385fbafa048";
    static final int DETAILS_SIZE=3723076;
    static final int UNIT_COUNT=3394;
    private static final Pattern LABEL=Pattern.compile("^(.+), (Omni|[1-7]★) (fire|water|earth|thunder|light|dark), level (?:max|[0-9]+)(?:,.*)?$");
    private final CompanionReference reference;
    private final Map<String,String> abilities=new HashMap<>();
    R63AbilityIndex(CompanionReference reference){this.reference=Objects.requireNonNull(reference);}
    void add(String id,String text)throws IOException{
        if(reference.unitNameForId(id)==null||text==null||text.length()>5000||abilities.size()>=UNIT_COUNT||abilities.putIfAbsent(id,text)!=null)throw new IOException("ability reference shape");
    }
    int size(){return abilities.size();}
    String candidate(String label){
        if(label==null||label.length()>1024)return null;Matcher m=LABEL.matcher(label);if(!m.matches())return null;
        String id=reference.unitIdForTemplate(m.group(1),"Omni".equals(m.group(2))?"8":m.group(2).substring(0,1),m.group(3));
        return abilities.containsKey(id)?id:null;
    }
    String review(List<R50DomUnitSweep.Copy> copies){
        int matched=0;Set<String> unique=new LinkedHashSet<>();
        for(R50DomUnitSweep.Copy c:copies){String id=candidate(c.label);if(id!=null){matched++;unique.add(id);}}
        return "\n\nPrivate BF Companion "+CompanionReference.VERSION+" ability reference: "+matched+"/"+copies.size()+" copies have exact name/rarity/element candidates ("+unique.size()+" distinct templates). Not verified owned upgrades. Open Saved categories > Unit ability reference to search.";
    }
    String lookup(String name){
        if(name==null||name.trim().isEmpty()||name.length()>256)return "Enter a unit name.";
        String q=name.trim().toLowerCase(Locale.ROOT);List<String> ids=new ArrayList<>();
        for(String id:abilities.keySet())if(reference.unitNameForId(id).toLowerCase(Locale.ROOT).contains(q))ids.add(id);
        ids.sort(Comparator.comparing((String id)->reference.unitNameForId(id)).thenComparing(id->id));
        if(ids.isEmpty())return "No matching reference unit.";
        StringBuilder out=new StringBuilder("Private BF Companion "+CompanionReference.VERSION+" snapshot. Reference abilities only; not actual SP, BB levels, typing or equipment.\n");
        for(int i=0;i<Math.min(8,ids.size());i++){String id=ids.get(i);out.append("\n").append(reference.unitNameForId(id)).append(" (#").append(id).append(")\n").append(abilities.get(id)).append("\n");}
        if(ids.size()>8)out.append("\nMore matches omitted; enter a more specific name.");return out.toString();
    }
}
