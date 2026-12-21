package com.hmoobgod.bfrevivedsync;

import android.app.*;
import android.content.*;
import android.os.*;
import androidx.core.app.NotificationCompat;
import androidx.work.WorkManager;
import java.util.UUID;

/** Started only from the visible Sync All button. No periodic work or game automation. */
public final class SyncService extends Service {
    static final String CHANNEL="bf_sync_progress";
    static final int ID=258;
    static SharedPreferences state(Context c){return c.getSharedPreferences("phase_f_sync",MODE_PRIVATE);}
    static boolean owns(Context c,String id){return id!=null&&!id.isEmpty()&&id.equals(state(c).getString("id",""));}
    static volatile String live;
    private String job;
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
            .setContentTitle(pct>=100?"BF Revived Sync":"BF Revived Sync • "+pct+"%")
            .setContentText(text).setStyle(new NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open).setOnlyAlertOnce(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOngoing(pct<100).setAutoCancel(pct>=100);
        if(pct<100){
            PendingIntent cancel=PendingIntent.getBroadcast(c,id.hashCode(),
                new Intent(c,Cancel.class).putExtra("id",id),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            b.setProgress(100,pct,false).addAction(android.R.drawable.ic_delete,"Cancel",cancel);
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
        state(c).edit().remove("id").remove("queued").putInt("pct",100).putString("status",label).commit();
        live=null;
        c.stopService(new Intent(c,SyncService.class));
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        nm.cancel(ID);
        try{nm.notify(ID+1,notice(c,id,label,100));}catch(RuntimeException ignored){}
    }
    static void cancel(Context c,String id){
        if(!owns(c,id))return;
        finish(c,id,"Sync cancelled. Check Drive if transfer had already started.");
        WorkManager.getInstance(c).cancelWorkById(UUID.fromString(id));
        UploadWorker.remove(c,id);
    }
    public static final class Cancel extends BroadcastReceiver {
        @Override public void onReceive(Context c,Intent i){cancel(c,i.getStringExtra("id"));}
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        job=intent==null?null:intent.getStringExtra("id");
        if(!owns(this,job)){stopSelf(startId);return START_NOT_STICKY;}
        startForeground(ID,notice(this,job,state(this).getString("status","Starting"),state(this).getInt("pct",5)));
        lock=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"BF:AccountSync");
        lock.acquire(10*60*1000L);
        handler.postDelayed(()->{
            if(owns(this,job)&&!state(this).getBoolean("queued",false))finish(this,job,"Capture timed out. Reopen Sync All.");
        },120000);
        handler.postDelayed(()->stopSelf(startId),10*60*1000L);
        return START_NOT_STICKY;
    }
    @Override public IBinder onBind(Intent i){return null;}
    @Override public void onDestroy(){
        handler.removeCallbacksAndMessages(null);
        if(lock!=null&&lock.isHeld())lock.release();
        super.onDestroy();
    }
}
