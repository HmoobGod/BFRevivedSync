package com.hmoobgod.bfrevivedsync;

import android.app.*;
import android.content.*;
import android.os.*;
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
    private void check(){
        if(session!=this)return;
        DriveSyncActivity a=page.get();
        if(a==null||a.isFinishing()||a.isDestroyed()){stopAuto();return;}
        long now=SystemClock.elapsedRealtime();
        boolean occupied=state(this).contains("id");
        if(cadence.due(now,occupied))a.autoCapture();
        a.render();
        if(session==this)handler.postDelayed(tick,occupied?30000:Math.max(1000,Math.min(30000,cadence.remaining(now))));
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
            stopAuto();
            getSystemService(NotificationManager.class).notify(ID+1,notice(this,"",AutoPolicy.summary(result),100));
            return;
        }
        startForeground(ID,notice(this,"auto","Auto sync on • About every 5 minutes",-1));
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
            if(session!=null&&("auto".equals(id)||owns(c,id)))session.stopAuto();
            if(!"auto".equals(id))cancel(c,id);}
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        String id=intent==null?null:intent.getStringExtra("id");
        if(!owns(this,id)){stopSelf(startId);return START_NOT_STICKY;}
        if(intent.getBooleanExtra("auto",false)&&page.get()!=null){
            session=this;
            handler.postDelayed(tick,30000);
        }
        track(id);
        if(session!=this)handler.postDelayed(()->stopSelf(startId),10*60*1000L);
        return START_NOT_STICKY;
    }
    void track(String id){
        cadence.defer(SystemClock.elapsedRealtime());
        if(session!=this)startForeground(ID,notice(this,id,"Reading My Summoner",5));
        else startForeground(ID,notice(this,id,"Auto sync • Reading My Summoner",5));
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
        handler.removeCallbacksAndMessages(null);
        if(lock!=null&&lock.isHeld())lock.release();
        super.onDestroy();
    }
}
