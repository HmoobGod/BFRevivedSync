package com.hmoobgod.bfrevivedsync;

import android.app.*;
import android.content.*;
import android.net.*;
import android.os.*;
import android.widget.*;
import java.io.*;
import java.net.URL;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.HttpsURLConnection;

final class ReleaseCenter {
    private static final String FEED="https://raw.githubusercontent.com/HmoobGod/BFRevivedSync/stable-releases/releases/stable.txt";
    private static final AtomicBoolean running=new AtomicBoolean();
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("stable_release",0);}
    static ReleaseInfo latest(Context c){
        try{return new ReleaseInfo(prefs(c).getString("manifest",""));}
        catch(IllegalArgumentException invalid){return null;}
    }
    static boolean available(Context c){
        ReleaseInfo r=latest(c);
        return r!=null&&r.newer(BuildConfig.VERSION_CODE);
    }
    private static String fetch()throws IOException{
        HttpsURLConnection h=(HttpsURLConnection)new URL(FEED).openConnection();
        h.setInstanceFollowRedirects(false);h.setUseCaches(false);
        h.setConnectTimeout(6000);h.setReadTimeout(6000);
        try{
            if(h.getResponseCode()!=200)throw new IOException();
            try(InputStream in=h.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buf=new byte[512];
                for(int n;(n=in.read(buf))!=-1;){
                    if(out.size()+n>1400)throw new IOException();
                    out.write(buf,0,n);
                }
                return out.toString("UTF-8");
            }
        }finally{h.disconnect();}
    }
    static void check(Context context,Runnable done){
        Context app=context.getApplicationContext();
        SharedPreferences p=prefs(app);
        long now=System.currentTimeMillis();
        if(done==null&&(!p.getBoolean("daily",true)||!ReleaseInfo.due(now,p.getLong("attempt",0))))return;
        if(!running.compareAndSet(false,true)){
            if(done!=null)Toast.makeText(context,"Already checking",Toast.LENGTH_SHORT).show();
            return;
        }
        new Thread(()->{
            boolean ok=false;
            try{
                ConnectivityManager cm=app.getSystemService(ConnectivityManager.class);
                NetworkCapabilities caps=cm.getNetworkCapabilities(cm.getActiveNetwork());
                if(caps==null||!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))throw new IOException();
                p.edit().putLong("attempt",now).apply();
                String body=fetch();
                ReleaseInfo r=new ReleaseInfo(body),old=latest(app);
                if(r.code<BuildConfig.VERSION_CODE||(old!=null&&r.code<old.code)
                    ||(r.code==BuildConfig.VERSION_CODE&&!r.version.equals(BuildConfig.VERSION_NAME)))throw new IOException();
                p.edit().putString("manifest",body).putLong("checked",now).apply();
                ok=true;
            }catch(Exception ignored){/* retain last validated manifest */}
            finally{
                running.set(false);
                if(done!=null){
                    boolean success=ok;
                    new Handler(Looper.getMainLooper()).post(()->{
                        Toast.makeText(app,success?"Release checked":"Check unavailable. Try again when connected.",Toast.LENGTH_SHORT).show();
                        done.run();
                    });
                }
            }
        },"ReleaseCheck").start();
    }
    static void record(SharedPreferences p,SharedPreferences.Editor edit,String label){
        String category=ReleaseInfo.category(label);
        int failures="Verified".equals(category)?0:p.getInt("incomplete",0)+1;
        String[] prior=p.getString("healthLog","").split("\n");
        StringBuilder log=new StringBuilder(when(System.currentTimeMillis())+"  "+category);
        for(int i=0;i<Math.min(4,prior.length);i++)if(!prior[i].isEmpty())log.append("\n").append(prior[i]);
        edit.putString("healthLog",log.toString()).putString("outcome",category).putInt("incomplete",failures);
    }
    private static String when(long t){
        return t==0?"Not yet checked":java.text.DateFormat.getDateTimeInstance(3,3).format(new java.util.Date(t));
    }
    static String health(Context c){
        SharedPreferences p=SyncService.state(c);
        String outcome=p.getString("outcome","");
        if(p.contains("id"))return "Syncing";
        if(outcome.isEmpty())return "Awaiting first check";
        if("Attention needed".equals(outcome))return "Interrupted";
        if(!"Verified".equals(outcome))return "Degraded";
        return "Last sync healthy";
    }
    private static String report(Context c){
        SharedPreferences p=SyncService.state(c);
        return "BF Revived Sync "+BuildConfig.VERSION_NAME+" (R277) • Android API "+Build.VERSION.SDK_INT+
            "\n"+health(c)+"\nLast verified · "+when(p.getLong("lastVerified",0))+
            "\nConsecutive incomplete checks · "+p.getInt("incomplete",0)+
            "\nAuto sync · "+(!SyncService.enabled(c)?"Off":SyncService.session==null?"Waiting to resume":SyncService.session.offline?"Waiting for internet":"Active")+
            "\n\nRecent checks\n"+p.getString("healthLog","None yet");
    }
    static void show(Activity a){
        if(a.isFinishing()||a.isDestroyed())return;
        SharedPreferences p=prefs(a);
        ReleaseInfo r=latest(a);
        boolean update=available(a);
        ScrollView scroll=new ScrollView(a);
        LinearLayout box=new LinearLayout(a);box.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(18*a.getResources().getDisplayMetrics().density);
        box.setPadding(pad,pad,pad,0);scroll.addView(box);
        TextView info=new TextView(a);
        info.setText("Stable · "+BuildConfig.VERSION_NAME+" · R277 · Build "+BuildConfig.VERSION_CODE+
            "\nReleased December 22, 2026\n\n"+health(a)+"\n\n"+
            (r==null?"Latest version unknown":(update?"Update available":"Up to date at last check")+" · "+r.version+" · "+r.date)+
            "\nLast checked · "+when(p.getLong("checked",0))+
            "\n\nWhat’s new\n"+(r==null?"New Omni Selena launcher icon with adaptive and legacy support.":r.notes));
        box.addView(info);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("About & Updates").setView(scroll).setPositiveButton("Close",null).create();
        if(update)button(a,box,"Find R"+r.revision+" APK in Drive",()->{
            String file="BF-Revived-Sync-R"+r.revision+".apk";
            try{a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://drive.google.com/drive/search?q="+Uri.encode(file))));}
            catch(ActivityNotFoundException e){Toast.makeText(a,"Search Drive for "+file,Toast.LENGTH_LONG).show();}
        });
        button(a,box,"Check for updates",()->check(a,()->{if(dialog.isShowing()){dialog.dismiss();show(a);}}));
        CheckBox daily=new CheckBox(a);daily.setText("Check daily while in use");
        daily.setChecked(p.getBoolean("daily",true));
        daily.setOnCheckedChangeListener((v,on)->p.edit().putBoolean("daily",on).apply());box.addView(daily);
        button(a,box,"Diagnostics & report a problem",()->{
            String text=report(a);
            new AlertDialog.Builder(a).setTitle("Sync diagnostics").setMessage(text+"\n\nCopy this report to share it yourself.")
                .setNegativeButton("Close",null).setPositiveButton("Copy report",(d,w)->
                    a.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("BF Sync",text))).show();
        });
        dialog.show();
    }
    private static void button(Activity a,LinearLayout box,String title,Runnable action){
        Button b=new Button(a);b.setText(title);b.setAllCaps(false);b.setOnClickListener(v->action.run());box.addView(b);
    }
}
