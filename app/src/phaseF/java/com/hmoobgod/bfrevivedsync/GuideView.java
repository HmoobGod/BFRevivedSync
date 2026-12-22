package com.hmoobgod.bfrevivedsync;

import android.app.*;
import android.content.Context;
import android.text.*;
import android.util.AtomicFile;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.URL;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

final class GuideView {
    private static final String PIN="e7241b98d40fb470e521baf02781afd17ef09221bc91bec66a28c95f5bfc7903";
    private static final int MAX=4194304;
    private static AtomicFile local(Context c,String name){return new AtomicFile(new File(c.getNoBackupFilesDir(),name));}
    private static byte[] read(InputStream source)throws IOException{
        try(InputStream in=source;ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[16384];int n;
            while((n=in.read(buf))!=-1){HybridSheet.check(n>0&&out.size()+n<=MAX);out.write(buf,0,n);}
            return out.toByteArray();
        }
    }
    private static synchronized void save(AtomicFile file,byte[] data)throws IOException{
        HybridSheet.check(data.length<=MAX);
        FileOutputStream out=file.startWrite();
        try{out.write(data);file.finishWrite(out);}
        catch(IOException|RuntimeException e){file.failWrite(out);throw e;}
        HybridSheet.check(Arrays.equals(data,read(file.openRead())));
    }
    static synchronized void promote(Context c,File staged,SyncReceipt receipt,SyncReceipt index)throws Exception{
        HybridSheet.check(HybridSheet.sameData(receipt,index));
        JSONObject data=new JSONObject(new String(read(new FileInputStream(staged)),"UTF-8"));
        HybridSheet.check(index.sha.equals(data.getString("staged")));
        data.put("checkedAt",System.currentTimeMillis());data.remove("staged");data.put("sha",receipt.sha).put("at",receipt.at);
        save(local(c,"guide-v1"),data.toString().getBytes("UTF-8"));
    }
    private static synchronized JSONObject snapshot(Context c)throws Exception{
        SyncReceipt r=SyncReceipt.read(new File(c.getNoBackupFilesDir(),"sync-v1"));
        JSONObject data=new JSONObject(new String(read(local(c,"guide-v1").openRead()),"UTF-8"));
        HybridSheet.check(r!=null&&r.sha.equals(data.getString("sha"))&&r.at==data.getLong("at"));
        return data;
    }
    private static final String UNITS="6ddd7222982695d9c03c8abfedbcb1018ba75d171004c6e32242515d32d79a3f";
    private static final String ELGIFS="9c2800b13a928256132735e5483a4e66b263ae3358329a8280a1ad288d76600b";
    private static JSONObject catalog(Context c,boolean refresh,String key)throws Exception{
        String pin=key.equals("units")?UNITS:key.equals("elgifs")?ELGIFS:PIN;
        AtomicFile cache=local(c,key.equals("items")?"guide-reference-v1":"guide-"+key+"-v1");
        byte[] bytes;
        if(refresh){
            HttpsURLConnection url=(HttpsURLConnection)new URL(AccountGuide.SOURCE.replace("items.json",key+".json")).openConnection();
            try{
                url.setInstanceFollowRedirects(false);url.setUseCaches(false);
                url.setConnectTimeout(10000);url.setReadTimeout(15000);
                url.setRequestProperty("Accept-Encoding","identity");
                HybridSheet.check(url.getResponseCode()==200);
                bytes=read(url.getInputStream());
            }finally{url.disconnect();}
        }else{
            if(!cache.getBaseFile().exists())return new JSONObject();
            bytes=read(cache.openRead());
        }
        HybridSheet.check(pin.equals(AiStageJson.digest(bytes)));
        JSONObject items=new JSONObject();
        String text=new String(bytes,"UTF-8");
        if(key.equals("elgifs")){
            JSONArray entries=new JSONArray(text);
            for(int i=0;i<entries.length();i++){
                JSONObject e=entries.getJSONObject(i);String id=e.getString("id");
                HybridSheet.check(!items.has(id));items.put(id,e);
            }
        }else items=new JSONObject(text);
        if(key.equals("items"))HybridSheet.check(AccountGuide.NAME.equals(items.getJSONObject(AccountGuide.SPECIAL).getString("name")));
        if(refresh)save(cache,bytes);
        return items;
    }
    static void open(DriveSyncActivity a,boolean refresh){
        if(a.busy||a.clearing||a.destroyed||SyncService.state(a).contains("id")){
            Toast.makeText(a,"Open after sync finishes",Toast.LENGTH_SHORT).show();return;
        }
        a.busy=true;
        if(refresh)Toast.makeText(a,"Checking BF Companion catalog…",Toast.LENGTH_SHORT).show();
        a.worker.execute(()->{
            AccountGuide guide=null;String info="Run Sync All once to prepare your guide.";
            try{
                JSONObject data=snapshot(a);
                String[] keys={"items","units","elgifs"};
                JSONObject[] refs=new JSONObject[keys.length];int loaded=0;
                boolean stale=false;
                for(int i=0;i<keys.length;i++){
                    try{refs[i]=catalog(a,refresh,keys[i]);}
                    catch(Exception unavailable){
                        stale=true;
                        try{refs[i]=catalog(a,false,keys[i]);}catch(Exception missing){refs[i]=new JSONObject();}
                    }
                    if(refs[i].length()>0)loaded++;
                }
                String source="BF Companion • "+loaded+"/3 verified catalogs"+(stale?" • refresh incomplete":"");
                guide=new AccountGuide(data,refs[0],refs[1],refs[2]);
                if(guide.roster.isEmpty())source+=" • Sync All for units";
                java.text.DateFormat fmt=java.text.DateFormat.getDateTimeInstance(
                    java.text.DateFormat.SHORT,java.text.DateFormat.SHORT);
                info=source+"\nLast verified JSON check • "+(data.has("checkedAt")?fmt.format(new Date(data.getLong("checkedAt"))):"Run Sync All")+
                     "\nPublished capture • "+fmt.format(new Date(data.getLong("at")));
            }catch(Exception missing){}
            final AccountGuide result=guide;final String message=info;
            a.runOnUiThread(()->{
                a.busy=false;
                if(a.destroyed||a.isFinishing()||!a.foreground)return;
                if(result==null)Toast.makeText(a,message,Toast.LENGTH_LONG).show();
                else display(a,result,message);
            });
        });
    }
    private static void display(DriveSyncActivity a,AccountGuide guide,String message){
        Dialog dialog=new Dialog(a,android.R.style.Theme_Material_Light_NoActionBar);
        LinearLayout box=new LinearLayout(a);box.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(12*a.getResources().getDisplayMetrics().density);
        box.setPadding(pad,pad,pad,pad);
        TextView info=new TextView(a);info.setText(message);box.addView(info);
        LinearLayout tabs=new LinearLayout(a);box.addView(tabs);
        EditText query=new EditText(a);query.setSingleLine();query.setHint("Search unit, sphere, ID or effect");box.addView(query);
        ListView list=new ListView(a);box.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        ArrayAdapter<AccountGuide.Card> adapter=new ArrayAdapter<>(a,android.R.layout.simple_list_item_1);
        list.setAdapter(adapter);
        int[] selected={0};
        Runnable render=()->{
            String q=query.getText().toString().trim().toLowerCase(Locale.ROOT);
            adapter.setNotifyOnChange(false);adapter.clear();
            for(AccountGuide.Card card:selected[0]==0?guide.decks:selected[0]==4?guide.account:selected[0]==3?guide.roster:guide.gear){
                if(selected[0]==2&&!card.available)continue;
                if(q.isEmpty()||(card.title+" "+card.body).toLowerCase(Locale.ROOT).contains(q))adapter.add(card);
            }
            adapter.notifyDataSetChanged();list.setSelection(0);
            for(int i=0;i<tabs.getChildCount();i++)tabs.getChildAt(i).setEnabled(i!=selected[0]);
            info.setText(message+"  •  "+adapter.getCount()+" results");
        };
        for(String title:new String[]{"Squads","Spheres","Free","Units","Account"}){
            int index=tabs.getChildCount();
            Button tab=new Button(a);tab.setText(title);tab.setTextSize(11);tab.setPadding(2,0,2,0);tab.setAllCaps(false);
            tab.setOnClickListener(v->{selected[0]=index;render.run();});
            tabs.addView(tab,new LinearLayout.LayoutParams(0,-2,1));
        }
        query.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable s){render.run();}
        });
        list.setOnItemClickListener((parent,v,i,id)->{
            AccountGuide.Card card=adapter.getItem(i);
            new AlertDialog.Builder(a).setTitle(card.title).setMessage(card.body).setPositiveButton("Close",null).show();
        });
        Button fetch=new Button(a);fetch.setAllCaps(false);fetch.setText("Refresh BF Companion data");
        fetch.setOnClickListener(v->new AlertDialog.Builder(a).setTitle("Refresh reference data?")
            .setMessage("Download the public item, unit and Elgif catalogs from bfcompanion.app (1.8 MB). No roster or Google token is sent. Save the verified copy for offline use.")
            .setNegativeButton("Cancel",null).setPositiveButton("Download",(d,w)->{dialog.dismiss();open(a,true);}).show());
        box.addView(fetch);
        Button close=new Button(a);close.setText("Back to sync");close.setOnClickListener(v->dialog.dismiss());box.addView(close);
        render.run();dialog.setContentView(box);dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.show();
    }
}
