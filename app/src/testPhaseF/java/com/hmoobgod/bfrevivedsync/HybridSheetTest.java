package com.hmoobgod.bfrevivedsync;
import org.junit.Test;
import java.util.*;
import org.json.*;
import static org.junit.Assert.*;
public class HybridSheetTest {
    @Test public void copyEvidence()throws Exception{
        Map<String,String> f=new TreeMap<>();
        f.put("level","150");f.put("sp_spent","100");
        f.put("sphere_by_slot","819270,empty");f.put("sp_skill_ids","7,8");
        List<String> row=HybridSheet.project("UNITS","bulk-4",f);
        assertEquals("100",row.get(8));
        assertEquals("{\"sp_skill_ids\":\"7,8\",\"sphere_by_slot\":\"819270,empty\"}",row.get(12));
        f.clear();f.put("level","150");
        assertEquals("",HybridSheet.project("UNITS","bulk-4",f).get(12));
    }
    @Test public void guardAndDelta()throws Exception{
        assertTrue(HybridSheet.ENABLED);assertFalse(HybridSheet.accepts("wrong"));
        assertEquals(13,HybridSheet.HEADER.length);
        Map<String,List<String>> map=new TreeMap<>();
        map.put("UNITS:bulk-1",HybridSheet.project("UNITS","bulk-1",Collections.singletonMap("name","=literal")));
        List<List<String>> a=HybridSheet.target(Collections.emptyList(),map,"abc",1);
        JSONArray init=HybridSheet.plan(Collections.emptyList(),a,100);
        assertTrue(init.getJSONObject(0).has("addSheet"));
        assertTrue(init.toString().contains("=literal"));
        assertFalse(init.toString().contains("formulaValue"));
        assertEquals(0,HybridSheet.plan(a,a,100).length());
        map.put("UNITS:bulk-2",HybridSheet.project("UNITS","bulk-2",Collections.emptyMap()));
        List<List<String>> b=HybridSheet.target(a,map,"def",2);
        assertEquals(3,HybridSheet.plan(a,b,100).length());
        assertEquals(a.get(2),b.get(2));
        try{HybridSheet.plan(a,b,10000000);fail();}catch(java.io.IOException ok){}
        try{HybridSheet.target(b,new TreeMap<>(),"ghi",3);fail();}catch(java.io.IOException ok){}
        try{new HybridSheet("wrong","unused");fail();}catch(java.io.IOException ok){}
    }
    @Test public void unchangedBootstrapAndDrift()throws Exception{
        SyncReceipt a=new SyncReceipt(),b=new SyncReceipt();
        a.at=1;b.at=2;a.scope=b.scope="same";a.sha="old";b.sha="new";
        a.hashes.put("ACCOUNT:bulk-1","a");b.hashes.putAll(a.hashes);
        assertTrue(HybridSheet.sameData(a,b));
        b.scope="other";assertFalse(HybridSheet.sameData(a,b));b.scope=a.scope;
        b.at=0;assertFalse(HybridSheet.sameData(a,b));b.at=2;
        b.coverage.put("extra","x");assertFalse(HybridSheet.sameData(a,b));b.coverage.clear();
        b.hashes.clear();assertFalse(HybridSheet.sameData(a,b));
        assertFalse(HybridSheet.sameData(null,b));
        assertFalse(HybridSheet.accepts(null));
        assertTrue(HybridSheet.error(new HybridSheet.SheetError(403)).contains("403"));
    }
    static void record(List<List<String>> rows,String cat,String id,String... fields){
        for(int i=-2;i<fields.length;i+=2){
            List<String> r=new ArrayList<>(Collections.nCopies(12,""));
            r.set(2,cat);r.set(5,"bulk-"+id);r.set(11,i<0?"PROVISIONAL_RECORD":"PROVISIONAL_FIELD");
            if(i>=0){r.set(7,fields[i]);r.set(8,fields[i+1]);}rows.add(r);
        }
    }
    @Test public void guide()throws Exception{
        List<List<String>> rows=new ArrayList<>();
        record(rows,"UNITS","1","name","Twin","type","Lord","sphere_by_slot","empty");
        record(rows,"UNITS","2","name","Twin","type","Guardian","sphere_by_slot","7,99000010","sp_spent","120");
        record(rows,"ITEMS","99000010","owned","1","stock","0","worn","1");
        record(rows,"SPHERES","7","name","Reef","owned","2","stock","1","worn","1");
        record(rows,"SQUADS","1-3","deck_type","1","number","3","slot_1_copy_id","2","slot_1_leader","true");
        JSONObject data=AccountGuide.collect(rows);
        JSONObject entry=new JSONObject().put("name","Reef").put("id","7").put("type","Special").put("desc","test boost");
        JSONObject ref=new JSONObject().put("7",entry);
        AccountGuide g=new AccountGuide(data,ref);
        String text=g.decks.get(0).body;
        assertTrue(text.contains("Guardian")&&!text.contains("Lord")&&text.contains("Leader")&&text.contains("120"));
        assertTrue(text.contains(AccountGuide.NAME)&&text.contains("130,000")&&text.contains("test boost"));
        assertEquals(2,g.gear.size());
        assertEquals(1,g.gear.stream().filter(card->card.available).count());
        assertEquals("",AccountGuide.description(entry,"8","Reef"));
        assertEquals("",AccountGuide.description(entry,"7","other"));
        data.getJSONObject("SPHERES").getJSONObject("7").put("worn","0");
        assertFalse(new AccountGuide(data,ref).gear.stream().anyMatch(card->card.available));
        data.getJSONObject("ITEMS").getJSONObject("99000010").put("name","different");
        assertFalse(new AccountGuide(data,ref).decks.get(0).body.contains(AccountGuide.EFFECT));
        record(rows,"SQUADS","2-1","slot_1_copy_id","5");
        try{AccountGuide.collect(rows);fail();}catch(java.io.IOException expected){}
    }
    @Test public void rosterEvidenceAndChanges()throws Exception{
        JSONObject u=new JSONObject().put("unit_id","990006").put("dual_bb","true").put("elgif_id","7");
        assertEquals("Revived Hero Joppe (catalog)",AccountGuide.unitName(u,new JSONObject()));
        assertEquals("Observed",AccountGuide.unitName(u.put("name","Observed"),new JSONObject()));
        String body=AccountGuide.details(u,new JSONObject().put("7",new JSONObject().put("id","7").put("name","Example")));
        assertTrue(body.contains("DBB unlock unknown")&&body.contains("Example (catalog) #7"));
        SyncReceipt a=new SyncReceipt(),b=new SyncReceipt();
        a.scope=b.scope="scope";b.at=2;
        a.hashes.put("1","a");b.hashes.put("1","b");b.hashes.put("2","c");
        assertEquals("1 new, 1 updated",b.breakdown(a,b.changes(a)));
        a.coverage.put("1",",sp_skill_ids,");b.coverage.put("1",",unit_id,");
        try{b.changes(a);fail();}catch(java.io.IOException expected){assertEquals("missing field",expected.getMessage());}
    }
    @Test public void accountCoverage()throws Exception{
        List<List<String>> rows=new ArrayList<>();
        record(rows,"ACCOUNT","current","gems","0","secret","999");
        record(rows,"UNITS","1","dbb_unlocked","false","sp_selected_count","0");
        AccountGuide g=new AccountGuide(AccountGuide.collect(rows),new JSONObject());
        assertEquals(4,g.account.size());
        assertTrue(g.account.get(1).body.contains("raid rank   unknown"));
        assertTrue(g.account.get(3).title.contains("Run Sync All"));
        AccountGuide fresh=new AccountGuide(AccountGuide.collect(rows).put("sourceCoverage","SP 0"),new JSONObject());
        assertEquals("SP 0",fresh.account.get(3).body);
        assertTrue(g.account.get(0).body.contains("gems   0"));
        assertFalse(g.account.get(0).body.contains("secret"));
        assertTrue(g.account.get(2).body.contains("dbb unlocked   1"));
        assertTrue(g.account.get(2).body.contains("elgif id   0"));
    }
    @Test public void itemReturnsInPlace()throws Exception{
        Map<String,List<String>> data=new TreeMap<>();
        List<String> item=HybridSheet.project("ITEMS","bulk-1",Collections.singletonMap("stock","3"));
        data.put("ITEMS:bulk-1",item);
        List<List<String>> old=HybridSheet.target(Collections.emptyList(),data,"a",1);
        data.clear();
        try{HybridSheet.target(old,data,"b",2);fail();}catch(java.io.IOException expected){}
        List<List<String>> archived=HybridSheet.target(old,data,"b",2,true);
        assertEquals("ITEMS_HISTORY",archived.get(2).get(0));
        assertEquals(item.subList(1,item.size()),archived.get(2).subList(1,item.size()));
        data.put("ITEMS:bulk-1",item);
        assertEquals(item,HybridSheet.target(archived,data,"c",3,true).get(2));
    }
    @Test public void historicalRowsKeepPositionAndValues()throws Exception{
        Map<String,List<String>> data=new TreeMap<>();
        List<String> a=HybridSheet.project("UNITS","bulk-1",Collections.singletonMap("name","First"));
        List<String> b=HybridSheet.project("UNITS","bulk-2",Collections.singletonMap("name","Other"));
        data.put("UNITS:bulk-1",a);data.put("UNITS:bulk-2",b);
        List<List<String>> old=HybridSheet.target(Collections.emptyList(),data,"a",1);
        data.clear();data.put("UNITS:bulk-2",b);
        List<List<String>> archived=HybridSheet.target(old,data,"b",2,true);
        assertEquals("UNITS_HISTORY",archived.get(2).get(0));
        assertEquals("UNITS",old.get(2).get(0));
        assertEquals(a.subList(1,13),archived.get(2).subList(1,13));
        assertEquals(b,archived.get(3));
        data.put("UNITS:bulk-2",b);
        assertEquals(0,HybridSheet.plan(archived,HybridSheet.target(archived,data,"b",2,true),100).length());
        data.put("UNITS:bulk-1",a);data.put("UNITS:bulk-2",b);
        assertEquals(a,HybridSheet.target(archived,data,"c",3,true).get(2));
        archived.add(a);
        try{HybridSheet.target(archived,data,"c",3,true);fail();}catch(java.io.IOException expected){}
    }
}
