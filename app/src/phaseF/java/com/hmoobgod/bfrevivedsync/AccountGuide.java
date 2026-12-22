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
        for(String c:new String[]{"UNITS","SPHERES","ITEMS","SQUADS"})data.put(c,new JSONObject());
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
                if(key.startsWith("slot_")||KEEP.contains(key))f.put(key,r.get(8));
            }
        }
        // Persist squad members and wearers only. Count empty slots before pruning.
        Set<String> keep=new HashSet<>();
        JSONObject squads=data.getJSONObject("SQUADS"),units=data.getJSONObject("UNITS");
        for(String id:keys(squads)){
            JSONObject squad=squads.getJSONObject(id);
            for(String field:keys(squad))if(field.endsWith("_copy_id")){
                String copy=squad.getString(field);
                HybridSheet.check(units.has(copy));keep.add(copy);
            }
        }
        boolean complete=true;
        for(String id:keys(units)){
            JSONObject u=units.getJSONObject(id);
            String slots=u.optString("sphere_by_slot","");
            if(slots.isEmpty())complete=false;
            if(!keep.contains(id)&&!HAS_ID.matcher(slots).find())units.remove(id);
        }
        data.put("complete",complete);
        return data;
    }
    static final Set<String> KEEP=new HashSet<>(Arrays.asList("name","type","level","sp_spent","sp_available",
        "sphere_by_slot","owned","stock","worn","kind","deck_type","number","cost","cap"));
    static final java.util.regex.Pattern HAS_ID=java.util.regex.Pattern.compile("[0-9]");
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
    final List<Card> decks=new ArrayList<>(),gear=new ArrayList<>();
    AccountGuide(JSONObject data,JSONObject catalog)throws Exception{
        JSONObject units=data.getJSONObject("UNITS"),spheres=data.getJSONObject("SPHERES"),
            items=data.getJSONObject("ITEMS"),squads=data.getJSONObject("SQUADS");
        Map<String,List<String>> worn=new HashMap<>();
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
