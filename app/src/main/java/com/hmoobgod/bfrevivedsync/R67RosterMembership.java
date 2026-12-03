package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;
import java.util.regex.*;
/** Positive squad membership from exact rendered owned-copy labels, never absence,
 * formation order or server identity. The original durable roster is the source. */
final class R67RosterMembership {
    private static final String PREFIX="Roster copy ";
    private static final String FIELD="roster_membership_label";
    private static final Pattern LABEL=Pattern.compile("^(.+), (?:Omni|[0-7]★) (?:fire|water|earth|thunder|light|dark)?, level (?:max|[0-9]{1,6})(?:, power [0-9]{1,6} tier [A-Z])?(?:, locked)?, in (.+)$");
    private static final Pattern SQUAD=Pattern.compile("(Squad|Raid squad|Summoner squad) ([1-9]|10)");
    static List<Map<String,String>> parse(String id,String label){
        if(id==null||!id.matches("[0-9]{1,32}")||!PublicItemCatalog.label(label))return Collections.emptyList();
        Matcher m=LABEL.matcher(label);if(!m.matches()||!PublicItemCatalog.label(m.group(1)))return Collections.emptyList();
        String[] parts=m.group(2).split(" and ",-1);
        if(parts.length>30)return Collections.emptyList();
        List<Map<String,String>> rows=new ArrayList<>();Set<String> seen=new HashSet<>();
        for(String part:parts){
            Matcher s=SQUAD.matcher(part);if(!s.matches()||!seen.add(part))return Collections.emptyList();
            Map<String,String> row=new TreeMap<>();row.put("name",m.group(1));row.put("member_copy_id",id);
            row.put("squad_kind",s.group(1).equals("Squad")?"normal":s.group(1).equals("Raid squad")?"raid":"summoner");
            row.put("squad_number",s.group(2));row.put(FIELD,label);rows.add(row);
        }
        return rows;
    }
    static void validate(String cat,String tab,List<Map<String,String>> rows)throws IOException{
        boolean reserved=tab!=null&&tab.startsWith(PREFIX);
        boolean marked=rows!=null&&rows.stream().anyMatch(r->r!=null&&r.containsKey(FIELD));
        if(!reserved&&!marked)return;
        if(!"SQUADS".equals(cat)||!reserved||!tab.matches("Roster copy [0-9]{1,32}")||rows==null||rows.isEmpty()||rows.get(0)==null)throw new IOException("roster membership scope");
        String id=tab.substring(PREFIX.length());
        List<Map<String,String>> expected=parse(id,rows.get(0).get(FIELD));
        if(expected.isEmpty()||!expected.equals(rows))throw new IOException("roster membership evidence");
    }
    static final class Batch {
        final List<ProvisionalCategorySnapshot> drafts;
        final int copies,links;final boolean omitted;
        Batch(List<ProvisionalCategorySnapshot> drafts,int copies,int links,boolean omitted){
            this.drafts=Collections.unmodifiableList(new ArrayList<>(drafts));this.copies=copies;this.links=links;this.omitted=omitted;
        }
        String summary(){
            if(omitted)return "\nRoster squad membership extraction unavailable or exceeds batch bounds; existing observations only.\n";
            return "\nRoster-label squad evidence: "+links+" positive associations across "+copies+" copies. Original times retained. Missing associations, slots and roles remain unknown.\n";
        }
    }
    /** Derive on review from the immutable private source. Identical retry creates
     * identical category IDs. No mutation of the original drafts or roster. */
    static Batch prepare(R50DomUnitSweep.Saved saved,List<ProvisionalCategorySnapshot> prior){
        Objects.requireNonNull(prior);
        try{
            if(saved==null||!saved.listComplete||saved.copies.size()!=saved.expected)throw new IOException("incomplete roster");
            List<ProvisionalCategorySnapshot> out=new ArrayList<>(prior);
            Set<String> keys=new HashSet<>();for(ProvisionalCategorySnapshot p:prior)if(p==null||!keys.add(p.draftKey()))throw new IOException("prior draft conflict");
            int copies=0,links=0;long bytes=0;
            for(R50DomUnitSweep.Copy c:saved.copies){
                List<Map<String,String>> rows=parse(c.id,c.label);if(rows.isEmpty())continue;
                ProvisionalCategorySnapshot s=ProvisionalCategorySnapshot.createTab("SQUADS",PREFIX+c.id,false,c.at,rows);
                bytes+=s.payload().length;
                if(out.size()>=CategoryDraftArchive.MAX_DRAFTS||bytes>CategoryDraftArchive.LIMIT||!keys.add(s.draftKey()))throw new IOException("derived draft bound");
                out.add(s);copies++;links+=rows.size();
            }
            return new Batch(out,copies,links,false);
        }catch(IOException|RuntimeException e){return new Batch(prior,0,0,true);}
    }
}
