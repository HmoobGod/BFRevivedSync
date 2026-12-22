package com.hmoobgod.bfrevivedsync;

import android.app.*;
import android.content.*;
import android.os.*;
import android.net.*;
import androidx.core.app.NotificationCompat;
import androidx.work.WorkManager;
import java.util.UUID;

/** A visible user action starts a single transfer or a stoppable live session. */
public final class SyncService extends Service {
    static final String CHANNEL="bf_sync_progress";
    static final int ID=258;
    static SharedPreferences state(Context c){return c.getSharedPreferences("phase_f_sync",MODE_PRIVATE);}
    static boolean owns(Context c,String id){return id!=null&&!id.isEmpty()&&id.equals(state(c).getString("id",""));}
    static volatile String live;
    static volatile SyncService session;
    static java.lang.ref.WeakReference<DriveSyncActivity> page=new java.lang.ref.WeakReference<>(null);
    final AutoPolicy cadence=new AutoPolicy();
    private final Runnable tick=this::check;
    static boolean enabled(Context c){return state(c).getBoolean("autoEnabled",false);}
    static void disable(Context c){
        state(c).edit().putBoolean("autoEnabled",false).apply();
        if(session!=null)session.stopAuto();
    }
    boolean offline;
    private ConnectivityManager.NetworkCallback network;
    private BroadcastReceiver wake;
    private boolean online(){
        ConnectivityManager cm=getSystemService(ConnectivityManager.class);
        NetworkCapabilities caps=cm.getNetworkCapabilities(cm.getActiveNetwork());
        return caps!=null&&caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }
    void recheck(){
        if(session!=this)return;
        handler.removeCallbacks(tick);
        handler.postDelayed(tick,750);
    }
    private void watch(){
        if(network==null){
            network=new ConnectivityManager.NetworkCallback(){
                @Override public void onCapabilitiesChanged(Network n,NetworkCapabilities caps){handler.post(SyncService.this::recheck);}
                @Override public void onLost(Network n){handler.post(SyncService.this::recheck);}
            };
            try{getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(network);}
            catch(RuntimeException unavailable){network=null;}
        }
        if(wake==null){
            wake=new BroadcastReceiver(){
                @Override public void onReceive(Context c,Intent intent){recheck();}
            };
            try{registerReceiver(wake,new IntentFilter(Intent.ACTION_SCREEN_ON));}
            catch(RuntimeException unavailable){wake=null;}
        }
    }
    private void check(){
        if(session!=this)return;
        DriveSyncActivity a=page.get();
        if(!enabled(this)||a==null||a.isFinishing()||a.isDestroyed()){stopAuto();return;}
        long now=SystemClock.elapsedRealtime();
        boolean occupied=state(this).contains("id");
        offline=!online();
        if(!offline)ReleaseCenter.check(this,null);
        long delay=60000;
        if(cadence.ready(now,occupied,!offline)){
            if(a.readyForCheck()){
                cadence.defer(now);
                a.autoCapture();
            }else delay=10000;
        }
        a.render();
        if(session==this){
            long left=cadence.remaining(now);
            handler.postDelayed(tick,left>0?Math.min(left,delay):delay);
        }
    }
    void stopAuto(){
        if(session!=this)return;
        session=null;
        handler.removeCallbacks(tick);
        if(!state(this).contains("id"))stopSelf();
        else {
            String current=state(this).getString("id","");
            handler.postDelayed(()->{if(session==null&&owns(this,current))stopSelf();},600000);
        }
        DriveSyncActivity a=page.get();
        if(a!=null)a.render();
    }
    private void idle(String result){
        if(session!=this||state(this).contains("id"))return;
        unlock();
        if(AutoPolicy.requiresAction(result)){
            disable(this);
            getSystemService(NotificationManager.class).notify(ID+1,notice(this,"",AutoPolicy.summary(result),100));
            return;
        }
        recheck();
        getSystemService(NotificationManager.class).notify(ID,notice(this,"auto","Auto sync on • About every 5 minutes",-1));
    }
    private void unlock(){
        if(lock!=null&&lock.isHeld())lock.release();
        lock=null;
    }
    private PowerManager.WakeLock lock;
    private final Handler handler=new Handler(Looper.getMainLooper());

    static Notification notice(Context c,String id,String text,int pct){
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        if(Build.VERSION.SDK_INT>=26)nm.createNotificationChannel(new NotificationChannel(CHANNEL,
            "Account sync",NotificationManager.IMPORTANCE_LOW));
        PendingIntent open=PendingIntent.getActivity(c,ID,new Intent(c,DriveSyncActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder b=new NotificationCompat.Builder(c,CHANNEL)
            .setSmallIcon(pct>=100?android.R.drawable.stat_sys_download_done:android.R.drawable.stat_notify_sync)
            .setContentTitle(pct<0||pct>=100?"BF Revived Sync":"BF Revived Sync • "+pct+"%")
            .setContentText(text).setStyle(new NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open).setOnlyAlertOnce(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOngoing(pct<100).setAutoCancel(pct>=100);
        if(pct<100){
            PendingIntent cancel=PendingIntent.getBroadcast(c,id.hashCode(),
                new Intent(c,Cancel.class).putExtra("id",id),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            if(pct>=0)b.setProgress(100,pct,false);
            b.addAction(android.R.drawable.ic_delete,pct<0?"Stop auto sync":"Cancel",cancel);
        }
        return b.build();
    }
    static synchronized void update(Context c,String id,String label,int pct){
        if(!owns(c,id))return;
        state(c).edit().putString("status",label).putInt("pct",pct).apply();
        try{c.getSystemService(NotificationManager.class).notify(ID,notice(c,id,label,pct));}catch(RuntimeException ignored){}
    }
    static synchronized void finish(Context c,String id,String label){
        if(!owns(c,id))return;
        SharedPreferences.Editor edit=state(c).edit().remove("id").remove("queued").putInt("pct",100).putString("status",label);
        if(AutoPolicy.verified(label))edit.putLong("lastVerified",System.currentTimeMillis());
        if(AutoPolicy.requiresAction(label))edit.putBoolean("autoEnabled",false);
        ReleaseCenter.record(state(c),edit,label);
        live=null;
        edit.commit();
        SyncService active=session;
        if(active!=null){
            active.handler.post(()->active.idle(label));
            return;
        }
        c.stopService(new Intent(c,SyncService.class));
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        nm.cancel(ID);
        try{nm.notify(ID+1,notice(c,id,AutoPolicy.summary(label),100));}catch(RuntimeException ignored){}
    }
    static void cancel(Context c,String id){
        if(!owns(c,id))return;
        finish(c,id,"Sync cancelled. Check Drive if transfer had already started.");
        WorkManager.getInstance(c).cancelWorkById(UUID.fromString(id));
        UploadWorker.remove(c,id);
    }
    public static final class Cancel extends BroadcastReceiver {
        @Override public void onReceive(Context c,Intent i){String id=i.getStringExtra("id");
            if("auto".equals(id)||owns(c,id))disable(c);
            if(!"auto".equals(id))cancel(c,id);}
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        String id=intent==null?null:intent.getStringExtra("id");
        if(intent!=null&&intent.getBooleanExtra("restore",false)){
            if(session==this){recheck();return START_NOT_STICKY;}
            if(!enabled(this)||page.get()==null||state(this).contains("id")){
                if(!state(this).contains("id"))stopSelf(startId);
                return START_NOT_STICKY;
            }
            startForeground(ID,notice(this,"auto","Auto sync on • About every 5 minutes",-1));
            session=this;
            cadence.restore(SystemClock.elapsedRealtime(),System.currentTimeMillis(),state(this).getLong("lastVerified",0));
            watch();
            recheck();
            return START_NOT_STICKY;
        }
        if(!owns(this,id)){if(session!=this)stopSelf(startId);return START_NOT_STICKY;}
        track(id);
        if(session!=this)handler.postDelayed(()->stopSelf(startId),10*60*1000L);
        return START_NOT_STICKY;
    }
    void track(String id){
        cadence.defer(SystemClock.elapsedRealtime());
        if(session!=this)startForeground(ID,notice(this,id,"Reading My Summoner",5));
        else getSystemService(NotificationManager.class).notify(ID,notice(this,id,"Auto sync • Reading My Summoner",5));
        unlock();
        lock=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"BF:AccountSync");
        lock.acquire(10*60*1000L);
        handler.postDelayed(()->{
            if(owns(this,id)&&!state(this).getBoolean("queued",false))finish(this,id,"Capture timed out. Reopen Sync All.");
        },120000);
    }
    @Override public IBinder onBind(Intent i){return null;}
    @Override public void onDestroy(){
        if(session==this)session=null;
        if(network!=null)getSystemService(ConnectivityManager.class).unregisterNetworkCallback(network);
        if(wake!=null)unregisterReceiver(wake);
        handler.removeCallbacksAndMessages(null);
        if(lock!=null&&lock.isHeld())lock.release();
        super.onDestroy();
    }
}
