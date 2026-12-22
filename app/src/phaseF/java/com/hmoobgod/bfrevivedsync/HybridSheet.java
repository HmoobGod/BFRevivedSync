package com.hmoobgod.bfrevivedsync;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.JsonReader;
import java.io.*;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import java.util.*;
import org.json.*;

/** Android counterpart of offline/ai/hybrid_sheet.py. Only after Drive readback. */
final class HybridSheet {
    static final boolean ENABLED=false; // Phase F live acceptance still pending
    static final int SID=260001;
    static final String TITLE="BF JSON Summary v1",TRACKER="9d7068040fb0c4b82acf55b29d42d91871157590bbbb62614aa86164e14aac64";
    static final String[] HEADER={"Category", "Stable ID", "Name or kind", "Level", "Type", "Owned", "Stock", "Equipped", "SP spent", "Unit ID", "Cost", "Squad members", "Account totals"};
    static void check(boolean ok)throws IOException{if(!ok)throw new IOException("summary guard");}
    static String hash(String value)throws IOException{return AiStageJson.digest(value.getBytes("UTF-8"));}
    static String key(List<String> r){return r.get(0)+":"+r.get(1);}
    static List<String> project(String category,String id,Map<String,String> fields){
        List<String> r=new ArrayList<>(Arrays.asList(category,id,fields.getOrDefault("name",fields.getOrDefault("kind",""))));
        for(String k:"level type owned stock worn sp_spent unit_id cost".split(" "))r.add(fields.getOrDefault(k,""));
        StringBuilder squad=new StringBuilder(),account=new StringBuilder();
        for(String k:new TreeSet<>(fields.keySet())){
            if(k.endsWith("_copy_id")){if(squad.length()>0)squad.append(", ");squad.append(fields.get(k));}
            if(category.equals("ACCOUNT")){if(account.length()>0)account.append(" | ");account.append(k).append('=').append(fields.get(k));}
        }
        r.add(squad.toString());r.add(account.toString());return r;
    }
    static void add(Map<String,List<String>> out,SyncReceipt receipt,String cat,String id,Map<String,String> fields)throws IOException{
        String k=cat+":"+id;
        check(AiStageJson.digest(AiStageJson.encode(fields)).equals(receipt.hashes.get(k)));
        check(out.put(k,project(cat,id,fields))==null);
    }
    static Map<String,List<String>> parse(File file,SyncReceipt receipt)throws Exception{
        Map<String,List<String>> out=new TreeMap<>();
        try(JsonReader j=new JsonReader(new InputStreamReader(new FileInputStream(file),"UTF-8"))){
            j.beginObject();
            while(j.hasNext()){
                if(!"Captured observations".equals(j.nextName())){j.skipValue();continue;}
                j.beginArray();j.skipValue();j.skipValue();
                String cat=null,id=null;
                Map<String,String> f=new TreeMap<>();
                while(j.hasNext()){
                    j.beginArray();
                    String[] a=new String[12];
                    for(int i=0;i<12;i++)a[i]=j.nextString();
                    j.endArray();
                    check(receipt.scope.equals(a[1])&&Long.toString(receipt.at).equals(a[3]));
                    if("PROVISIONAL_RECORD".equals(a[11])){
                        if(cat!=null)add(out,receipt,cat,id,f);
                        f.clear();cat=a[2];id=a[5];
                    }else check("PROVISIONAL_FIELD".equals(a[11])&&a[2].equals(cat)&&a[5].equals(id)&&f.put(a[7],a[8])==null);
                }
                if(cat!=null)add(out,receipt,cat,id,f);
                j.endArray();
            }
            j.endObject();
        }
        check(out.keySet().equals(receipt.hashes.keySet()));return out;
    }
    static List<List<String>> target(List<List<String>> old,Map<String,List<String>> data,String sha,long at)throws IOException{
        List<List<String>> rows=new ArrayList<>();
        rows.add(Arrays.asList("Provisional JSON",sha,Long.toString(at)));
        rows.add(Arrays.asList(HEADER));
        for(int i=2;i<old.size();i++){
            List<String> r=data.remove(key(old.get(i)));check(r!=null);rows.add(r);
        }
        rows.addAll(data.values());return rows;
    }
    static JSONArray plan(List<List<String>> old,List<List<String>> rows,long cells)throws Exception{
        int n=rows.size()-old.size();
        check(n>=0&&cells+(long)n*HEADER.length<=10000000);
        JSONArray req=new JSONArray();
        if(old.isEmpty()){
            JSONObject grid=new JSONObject().put("rowCount",n).put("columnCount",HEADER.length).put("frozenRowCount",2);
            JSONObject props=new JSONObject().put("sheetId",SID).put("title",TITLE).put("gridProperties",grid);
            req.put(new JSONObject().put("addSheet",new JSONObject().put("properties",props)));
        }else if(n>0)req.put(new JSONObject().put("appendDimension",new JSONObject().put("sheetId",SID).put("dimension","ROWS").put("length",n)));
        JSONArray run=null;
        for(int i=0;i<rows.size();i++){
            if(i<old.size()&&rows.get(i).equals(old.get(i))){run=null;continue;}
            if(run==null){
                run=new JSONArray();
                JSONObject start=new JSONObject().put("sheetId",SID).put("rowIndex",i).put("columnIndex",0);
                req.put(new JSONObject().put("updateCells",new JSONObject().put("start",start).put("rows",run).put("fields","userEnteredValue")));
            }
            JSONArray values=new JSONArray();
            for(String v:rows.get(i))values.put(v.isEmpty()?new JSONObject():new JSONObject().put("userEnteredValue",new JSONObject().put("stringValue",v)));
            run.put(new JSONObject().put("values",values));
        }
        return req;
    }
    final String base,token;
    HybridSheet(String tracker,String token)throws Exception{
        check(TRACKER.equals(hash(tracker)));
        base="https://sheets.googleapis.com/v4/spreadsheets/"+tracker;this.token=token;
    }
    JSONObject call(String path,JSONArray requests)throws Exception{
        HttpsURLConnection c=(HttpsURLConnection)new URL(base+path).openConnection();
        try{
            c.setInstanceFollowRedirects(false);c.setUseCaches(false);c.setConnectTimeout(20000);c.setReadTimeout(90000);
            c.setRequestProperty("Authorization","Bearer "+token);
            if(requests!=null){
                byte[] bytes=new JSONObject().put("requests",requests).toString().getBytes("UTF-8");
                check(bytes.length<6000000);
                c.setRequestMethod("POST");c.setDoOutput(true);c.setFixedLengthStreamingMode(bytes.length);
                c.setRequestProperty("Content-Type","application/json");
                try(OutputStream out=c.getOutputStream()){out.write(bytes);}
            }
            check(c.getResponseCode()==200);
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buf=new byte[8192];int n;
                while((n=in.read(buf))!=-1){check(out.size()+n<=8000000);out.write(buf,0,n);}
                return new JSONObject(out.toString("UTF-8"));
            }
        }finally{c.disconnect();}
    }
    long cells;
    List<List<String>> read()throws Exception{
        JSONArray sheets=call("?fields=sheets(properties(sheetId,title,gridProperties(rowCount,columnCount)))",null).getJSONArray("sheets");
        cells=0;int count=0;
        for(int i=0;i<sheets.length();i++){
            JSONObject p=sheets.getJSONObject(i).getJSONObject("properties"),g=p.getJSONObject("gridProperties");
            cells+=g.getLong("rowCount")*g.getLong("columnCount");
            boolean id=p.getInt("sheetId")==SID,title=TITLE.equals(p.getString("title"));
            if(id||title){check(id&&title&&g.getInt("columnCount")==HEADER.length);count=g.getInt("rowCount");check(count>=2&&count<=7603);}
        }
        List<List<String>> result=new ArrayList<>();
        if(count==0)return result;
        String range=java.net.URLEncoder.encode("'"+TITLE+"'","UTF-8").replace("+","%20");
        JSONArray rows=call("?ranges="+range+"&fields=sheets(data(rowData(values(userEnteredValue,note))))",null)
            .getJSONArray("sheets").getJSONObject(0).getJSONArray("data").getJSONObject(0).getJSONArray("rowData");
        check(rows.length()==count);
        for(int i=0;i<count;i++){
            JSONArray vs=rows.getJSONObject(i).getJSONArray("values");
            List<String> row=new ArrayList<>();
            for(int j=0;j<vs.length();j++){
                JSONObject v=vs.getJSONObject(j);check(!v.has("note"));
                JSONObject val=v.optJSONObject("userEnteredValue");
                check(val==null||val.length()==1&&val.has("stringValue"));
                row.add(val==null?"":val.getString("stringValue"));
            }
            int width=i==0?3:HEADER.length;
            while(row.size()>width)check(row.remove(row.size()-1).isEmpty());
            while(row.size()<width)row.add("");
            result.add(row);
        }
        return result;
    }
    static String fingerprint(List<List<String>> rows){return AiStageJson.digest(AiStageJson.encode(rows));}
    static void publish(Context c,String token,R210VerifiedExport file,SyncReceipt receipt)throws Exception{
        check(ENABLED&&receipt!=null&&receipt.sha.equals(file.sha256));
        SharedPreferences prefs=c.getSharedPreferences("hybrid-v1",Context.MODE_PRIVATE);
        HybridSheet api=new HybridSheet(prefs.getString("tracker",""),token);
        List<List<String>> old=api.read();
        check(old.isEmpty()?!prefs.contains("hash"):fingerprint(old).equals(prefs.getString("hash",""))&&
            hash(receipt.scope).equals(prefs.getString("scope",""))&&receipt.at>=prefs.getLong("at",0));
        List<List<String>> rows=target(old,parse(file.file,receipt),receipt.sha,receipt.at);
        JSONArray req=plan(old,rows,api.cells);
        if(req.length()==0)return;
        DriveSnapshot.verifyCurrent(token,receipt.id,receipt.bytes,receipt.sha);
        check(old.equals(api.read()));
        DriveSnapshot.step("Updating tracker summary",98,true);
        api.call(":batchUpdate",req);
        check(rows.equals(api.read()));
        check(prefs.edit().putString("hash",fingerprint(rows)).putString("scope",hash(receipt.scope)).putLong("at",receipt.at).commit());
    }
}
