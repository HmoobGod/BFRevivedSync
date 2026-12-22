package com.hmoobgod.bfrevivedsync;

import java.util.*;
import java.io.*;
import org.json.*;

/** Local derived view. Never rewrites captures, receipts or tracker cells. */
final class AccountGuide {
    static final String SPECIAL="99000010", NAME="iJoppe 30 Pro Max";
    static final String EFFECT="ATK and max HP +100% • DEF and REC +50% • Spark damage +80% • ATK cap 130,000 • BB/SBB/UBB cost −10%";
    static final String SOURCE="https://bfcompanion.app/data/items.json";

    static JSONObject collect(List<List<String>> rows)throws Exception{
        JSONObject data=new JSONObject();
        for(String c:new String[]{"UNITS","SPHERES","ITEMS","SQUADS","ACCOUNT"})data.put(c,new JSONObject());
        JSONObject f=null;
        for(List<String> r:rows){
            if("PROVISIONAL_RECORD".equals(r.get(11))){
                f=null;JSONObject group=data.optJSONObject(r.get(2));
                if(group==null)continue;
                String id=r.get(5).substring(5);
                HybridSheet.check(!group.has(id));
                f=new JSONObject();group.put(id,f);
            }else if(f!=null&&"PROVISIONAL_FIELD".equals(r.get(11))){
                String key=r.get(7);
                if(("ACCOUNT".equals(r.get(2))&&R73BulkData.validField("ACCOUNT",key,r.get(8)))||key.startsWith("slot_")||KEEP.contains(key))f.put(key,r.get(8));
            }
        }
        data.put("fullRoster",true);
        JSONObject squads=data.getJSONObject("SQUADS"),units=data.getJSONObject("UNITS");
        for(String id:keys(squads)){
            JSONObject squad=squads.getJSONObject(id);
            for(String field:keys(squad))if(field.endsWith("_copy_id")){
                String copy=squad.getString(field);
                HybridSheet.check(units.has(copy));
            }
        }
        boolean complete=true;
        for(String id:keys(units)){
            JSONObject u=units.getJSONObject(id);
            String slots=u.optString("sphere_by_slot","");
            if(slots.isEmpty())complete=false;

        }
        data.put("complete",complete);
        return data;
    }
    static final Set<String> KEEP=new HashSet<>(Arrays.asList("name","type","level","sp_spent","sp_available",
        "unit_id","sp_max","sp_selected_count","sp_skill_ids","elgif_id","dbb_unlocked","dual_bb","dbb_partner_copy_id",
        "sphere_by_slot","owned","stock","worn","kind","deck_type","number","cost","cap"));

    static List<String> keys(JSONObject obj){
        List<String> ids=new ArrayList<>();Iterator<String> it=obj.keys();while(it.hasNext())ids.add(it.next());
        Collections.sort(ids);return ids;
    }
    static String safe(String s,int max){
        if(s==null||s.length()>max||s.trim().isEmpty())return "";
        for(int i=0;i<s.length();i++)if(Character.isISOControl(s.charAt(i))&&s.charAt(i)!='\n')return "";
        return s.trim();
    }
    static String description(JSONObject item,String id,String observed){
        if(item==null||!id.equals(item.optString("id",""))||safe(item.optString("type",""),100).isEmpty())return "";
        String name=safe(item.optString("name",""),256);
        if(name.isEmpty()||!observed.isEmpty()&&!observed.equalsIgnoreCase(name))return "";
        return safe(item.optString("desc",""),2000);
    }
    static String name(String id,JSONObject item,JSONObject ref){
        String n=item.optString("name","").trim();
        if(!n.isEmpty())return n;
        if(SPECIAL.equals(id))return NAME;
        if(!description(ref,id,"").isEmpty())return ref.optString("name","");
        return "Unknown #"+id;
    }
    static String label(JSONObject u){
        return u.optString("name","Unknown unit")+" • "+u.optString("type","?")+" • Lv "+u.optString("level","?");
    }
    static final class Card {
        final String title,body;
        final boolean available;
        Card(String t,String b,boolean a){title=t;body=b;available=a;}
        public String toString(){return title;}
    }
    final List<Card> decks=new ArrayList<>(),gear=new ArrayList<>(),roster=new ArrayList<>(),account=new ArrayList<>();
    static String unitName(JSONObject u,JSONObject refs){
        String observed=u.optString("name","").trim();
        if(!observed.isEmpty())return observed;
        String id=u.optString("unit_id","");
        JSONArray ref=refs.optJSONArray(id);
        String fallback=ref==null?"":safe(ref.optString(0,""),256);
        if(id.equals("990006"))fallback="Revived Hero Joppe";
        return fallback.isEmpty()?"Unknown #"+id:fallback+" (catalog)";
    }
    static String details(JSONObject u,JSONObject elgifs){
        String id=u.optString("elgif_id","");
        JSONObject e=elgifs.optJSONObject(id);
        String n=e==null||!id.equals(e.optString("id",""))?"":safe(e.optString("name",""),256);
        return "Unit ID "+u.optString("unit_id","?")+"\nSP spent "+u.optString("sp_spent","?")+
            " • available "+u.optString("sp_available","?")+" • max "+u.optString("sp_max","?")+
            "\nSelected count "+u.optString("sp_selected_count","?")+"\nSkill IDs "+
            u.optString("sp_skill_ids","0".equals(u.optString("sp_selected_count"))?"none":"unknown")+
            "\nElgif "+(id.isEmpty()?"unknown":(n.isEmpty()?"":n+" (catalog) ")+"#"+id)+
            "\nDual BB flag "+u.optString("dual_bb","unknown")+
            "\nDBB unlock "+u.optString("dbb_unlocked","unknown")+
            "\nBonded copy "+u.optString("dbb_partner_copy_id","unknown");
    }
    AccountGuide(JSONObject data,JSONObject catalog)throws Exception{
        this(data,catalog,new JSONObject(),new JSONObject());
    }
    AccountGuide(JSONObject data,JSONObject catalog,JSONObject refs,JSONObject elgifs)throws Exception{
        JSONObject units=data.getJSONObject("UNITS"),spheres=data.getJSONObject("SPHERES"),
            items=data.getJSONObject("ITEMS"),squads=data.getJSONObject("SQUADS");
        Map<String,List<String>> worn=new HashMap<>();
        // This object is the in-memory guide copy only. Never enrich the capture itself.
        for(String copy:keys(units)){
            JSONObject u=units.getJSONObject(copy);
            if(u.optString("name","").isEmpty())u.put("name",unitName(u,refs));
        }
        for(String copy:keys(units)){
            JSONObject u=units.getJSONObject(copy);
            for(String id:u.optString("sphere_by_slot","").split(","))if(id.matches("[0-9]+"))
                worn.computeIfAbsent(id,k->new ArrayList<>()).add(label(u)+" • copy "+copy);
        }
        Set<String> ids=new TreeSet<>(keys(spheres));ids.addAll(worn.keySet());
        if(items.has(SPECIAL))ids.add(SPECIAL);
        Map<String,String> names=new HashMap<>(),effects=new HashMap<>();
        for(String id:ids){
            JSONObject item=spheres.optJSONObject(id);
            if(item==null)item=items.optJSONObject(id);
            if(item==null)item=new JSONObject();
            JSONObject ref=catalog.optJSONObject(id);
            String title=name(id,item,ref),effect=description(ref,id,title);
            if(SPECIAL.equals(id)&&NAME.equals(title))effect=EFFECT;
            names.put(id,title);
            if(!effect.isEmpty())effects.put(id,effect);
            List<String> users=worn.getOrDefault(id,Collections.emptyList());
            int stock=item.optInt("stock",-1),owned=item.optInt("owned",-1);
            boolean ok=data.getBoolean("complete")&&stock>=0&&owned>=0&&users.size()==item.optInt("worn",-1)
                &&owned==(long)stock+users.size()&&(spheres.has(id)||SPECIAL.equals(id)&&NAME.equals(title));
            String count=ok?stock+" free":"availability unknown";
            gear.add(new Card(title+"  ·  "+count,"ID "+id+"   •   Owned "+(owned<0?"?":owned)+"   •   "+count+
                "\n\n"+(effect.isEmpty()?"Effects unavailable":"BF Companion\n"+effect)+
                "\n\nEquipped by\n"+(users.isEmpty()?"No wearers observed":join(users)),ok&&stock>0));
        }
        Collections.sort(gear,(a,b)->a.title.compareToIgnoreCase(b.title));
        if(data.optBoolean("fullRoster",false)){
            JSONObject accounts=data.optJSONObject("ACCOUNT");
            JSONObject stats=accounts==null?null:accounts.optJSONObject("current");
            if(stats!=null){
                StringBuilder values=new StringBuilder();
                for(String k:keys(stats))values.append(k.replace('_',' ')).append("   ").append(stats.getString(k)).append("\n");
                account.add(new Card("Account • "+stats.length()+" fields",values.toString(),false));
            }
            if(stats!=null){
                StringBuilder fields=new StringBuilder();
                for(String key:new String[]{"raid_rank","raid_class","hunter_rank","deck_cost_cap","active_squad","arena_orbs_now","arena_orbs_max"})
                    fields.append(key.replace('_',' ')).append("   ").append(stats.optString(key,"unknown")).append("\n");
                account.add(new Card("Raid and progression",fields.toString(),false));
            }
            StringBuilder coverage=new StringBuilder("Copies with explicit data out of "+units.length()+"\n");
            for(String field:new String[]{"sp_spent","sp_selected_count","sp_skill_ids","elgif_id","dbb_unlocked","dbb_partner_copy_id"}){
                int count=0;
                for(Iterator<String> it=units.keys();it.hasNext();)if(units.getJSONObject(it.next()).has(field))count++;
                coverage.append("\n").append(field.replace('_',' ')).append("   ").append(count);
            }
            account.add(new Card("Unit field coverage",coverage+"\n\nMissing values remain unknown. Counts include explicit zero and false.",false));
            String evidence=data.optString("sourceCoverage","");
            if(!evidence.isEmpty()&&evidence.length()<=8192)
                account.add(new Card("Source field counts",evidence,false));
            else account.add(new Card("Previous capture • Run Sync All","This saved guide predates source counts. Run Sync All and wait for verified publication or verified unchanged status.",false));
            for(String copy:keys(units)){
                JSONObject u=units.getJSONObject(copy);
                StringBuilder body=new StringBuilder("Copy "+copy+"\n"+details(u,elgifs));
                for(String g:u.optString("sphere_by_slot","").split(","))
                    body.append("\n• ").append(g.isEmpty()?"Unknown slot":g.equals("empty")?"Empty slot":names.getOrDefault(g,"Unknown #"+g));
                roster.add(new Card(label(u)+"  ·  #"+copy,body.toString(),false));
            }
            Collections.sort(roster,(a,b)->a.title.compareToIgnoreCase(b.title));
        }
        List<String> squadIds=keys(squads);
        Collections.sort(squadIds,(a,b)->Integer.compare(order(squads.optJSONObject(a)),order(squads.optJSONObject(b))));
        for(String id:squadIds){
            JSONObject s=squads.getJSONObject(id);
            StringBuilder body=new StringBuilder();
            int members=0;
            for(int slot=1;slot<=10;slot++){
                String prefix="slot_"+slot+"_",copy=s.optString(prefix+"copy_id","");
                if(copy.isEmpty())continue;
                JSONObject u=units.getJSONObject(copy);members++;
                body.append(slot).append(". ").append(label(u));
                if("true".equals(s.optString(prefix+"leader")))body.append("  ★ Leader");
                body.append("\nCopy ").append(copy).append(" • SP spent ").append(u.optString("sp_spent","?"))
                    .append(" • available ").append(u.optString("sp_available","?"));
                for(String g:u.optString("sphere_by_slot","").split(",")){
                    body.append("\n  • ").append(g.isEmpty()?"Unknown slot":g.equals("empty")?"Empty slot":names.getOrDefault(g,"Unknown #"+g));
                    if(effects.containsKey(g))body.append("\n     ").append(effects.get(g));
                }
                body.append("\n\n");
            }
            String title=s.optString("kind","Squad")+" "+s.optString("number","?")+"  ·  Deck "+s.optString("deck_type","?")+"  ·  "+members+" units";
            decks.add(new Card(title,"Cost "+s.optString("cost","?")+" / "+s.optString("cap","?")+"\n\n"+
                (members==0?"No members observed":body.toString())+"\nSphere effects from BF Companion when available.",false));
        }
    }
    static int order(JSONObject s){return s.optInt("deck_type",0)*100+s.optInt("number",0);}
    static String join(List<String> users){StringBuilder b=new StringBuilder();for(String s:users)b.append(s).append('\n');return b.toString();}
}
