package com.hmoobgod.bfrevivedsync;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.AtomicFile;
import android.webkit.WebView;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** Foreground WebView integration. MainActivity owns one instance, cancels on
 * touch/navigation/pause/detach and explicitly confirms same account before
 * start or publication. No persistent JS interface is installed. */
public final class R50DomUnitHost implements AutoCloseable {
    public interface Listener {
        void progress(int saved,int expected);
        void finished(File checkpoint,R50DomUnitSweep.Saved result,String changes);
        void stopped(String code,File partialCheckpoint);
    }
    private final WebView view;private final Context context;private final Listener listener;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService disk=Executors.newSingleThreadExecutor();
    private int generation;private boolean active,closed;private File target;private R50DomUnitSweep sweep;
    private R50DomUnitSweep.Frame previous,accepted;private int polls,stableReads,recoveries;private double fraction;private String scripts;
    public R50DomUnitHost(Context context,WebView view,Listener listener){this.context=context.getApplicationContext();this.view=Objects.requireNonNull(view);this.listener=Objects.requireNonNull(listener);}
    private void ui(){if(Looper.myLooper()!=Looper.getMainLooper())throw new IllegalStateException("UI thread required");}
    static boolean allowedUrl(String url){try{Uri u=Uri.parse(url);return "https".equals(u.getScheme())&&"bfrevive.net".equals(u.getHost())&&"bfrevive.net".equals(u.getEncodedAuthority())&&("/my-summoner/units".equals(u.getEncodedPath())||"/my-summoner/units/".equals(u.getEncodedPath()))&&u.getEncodedQuery()==null&&u.getEncodedFragment()==null;}catch(RuntimeException e){return false;}}
    private boolean allowed(){return allowedUrl(view.getUrl());}
    private boolean current(int g){return active&&!closed&&g==generation&&allowed();}
    public boolean active(){ui();return active;}
    public void start(boolean explicitSameAccountConfirmation){
        ui();if(closed||active||!explicitSameAccountConfirmation||!allowed())throw new IllegalStateException("foreground account confirmation and Units route required");
        String id=UUID.randomUUID().toString();File dir=new File(context.getNoBackupFilesDir(),"dom-unit-sweeps");if(!dir.isDirectory()&&!dir.mkdirs())throw new IllegalStateException("private directory unavailable");
        File[] existing=dir.listFiles();if(existing==null||existing.length>=128)throw new IllegalStateException("private checkpoint limit; clear only after preserving records");
        target=new File(dir,id+".bin");final AtomicFile atomic=new AtomicFile(target);
        sweep=new R50DomUnitSweep(id,bytes->{FileOutputStream out=null;try{out=atomic.startWrite();out.write(bytes);atomic.finishWrite(out);out=null;}catch(IOException|RuntimeException e){if(out!=null)atomic.failWrite(out);throw e;}if(!Arrays.equals(bytes,atomic.readFully()))throw new IOException("checkpoint readback mismatch");});
        try{scripts=asset("my_summoner_extractor.js")+"\n"+asset("my_summoner_unit_host.js");}catch(IOException e){throw new IllegalStateException("adapter asset unavailable",e);}
        accepted=null;recoveries=0;fraction=0.60;active=true;int g=++generation;command(g,"reset",0,0,obj->settle(g));
    }
    private String asset(String name)throws IOException{try(InputStream in=context.getAssets().open(name);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){out.write(b,0,n);if(out.size()>128000)throw new IOException("asset size");}return new String(out.toByteArray(),StandardCharsets.UTF_8);}}
    private interface Result {void accept(JSONObject obj)throws Exception;}
    private void command(int g,String action,double top,double extent,Result next){command(g,action,top,extent,fraction,next);}
    private void command(int g,String action,double top,double extent,double move,Result next){
        if(!current(g)){if(active&&g==generation)stop("ROUTE_CHANGED");return;}
        String js="(function(){"+scripts+"\nreturn JSON.stringify(BFRSyncUnitHost.command(document,"+JSONObject.quote(action)+","+top+","+extent+","+move+"));})()";
        final boolean[] answered={false};
        main.postDelayed(()->{if(!answered[0]&&active&&g==generation)stop("WEBVIEW_TIMEOUT");},8000);
        try{view.evaluateJavascript(js,value->{answered[0]=true;if(!current(g)){if(active&&g==generation)stop("ROUTE_CHANGED");return;}try{
            if(value==null||value.length()>2000000)throw new IOException("callback size");Object decoded=new JSONTokener(value).nextValue();if(!(decoded instanceof String))throw new IOException("callback shape");JSONObject obj=new JSONObject((String)decoded);
            if(!obj.getBoolean("ok")){String code=obj.optString("code","DOM_FAILED");stop(code.matches("[A-Z_]{1,50}")?code:"DOM_FAILED");return;}next.accept(obj);
        }catch(Exception e){stop("INVALID_DOM_CALLBACK");}});}catch(RuntimeException e){stop("WEBVIEW_FAILED");}
    }
    private void settle(int g){previous=null;polls=0;stableReads=0;poll(g);}
    private void poll(int g){if(!current(g)){if(active&&g==generation)stop("ROUTE_CHANGED");return;}if(++polls>40){stop("DOM_DID_NOT_SETTLE");return;}
        main.postDelayed(()->{if(!current(g)){if(active&&g==generation)stop("ROUTE_CHANGED");return;}command(g,"read",0,0,obj->{R50DomUnitSweep.Frame f=frame(obj);R50DomUnitSweep.Frame p=previous;previous=f;if(p==null||!p.sameRender(f)){stableReads=1;poll(g);return;}if(++stableReads<3){poll(g);return;}persist(g,p,f);});},150);
    }
    private static R50DomUnitSweep.Frame frame(JSONObject obj)throws JSONException{
        JSONArray rows=obj.getJSONArray("rows");if(rows.length()>R50DomUnitSweep.MAX_COPIES)throw new JSONException("row limit");List<R50DomUnitSweep.Copy> copies=new ArrayList<>();
        for(int i=0;i<rows.length();i++){JSONObject r=rows.getJSONObject(i);Object id=r.get("copyId"),route=r.get("route"),label=r.get("label"),at=r.get("observedAt");if(!(id instanceof String)||!(route instanceof String)||!(label instanceof String)||!(at instanceof String))throw new JSONException("row type");long ms=parseTime((String)at);copies.add(new R50DomUnitSweep.Copy((String)id,(String)route,(String)label,ms));}
        int total=integer(obj,"total"),shown=integer(obj,"shown");return new R50DomUnitSweep.Frame(total,shown,obj.getDouble("top"),obj.getDouble("extent"),obj.getDouble("viewport"),obj.getBoolean("bottom"),copies);
    }
    private static long parseTime(String text)throws JSONException{try{if(!text.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}\\.[0-9]{3}Z"))throw new IllegalArgumentException();java.text.SimpleDateFormat fmt=new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",Locale.ROOT);fmt.setLenient(false);fmt.setTimeZone(TimeZone.getTimeZone("UTC"));return fmt.parse(text).getTime();}catch(Exception e){throw new JSONException("timestamp");}}
    private static int integer(JSONObject o,String key)throws JSONException{double d=o.getDouble(key);if(!Double.isFinite(d)||d!=Math.rint(d)||d<0||d>R50DomUnitSweep.MAX_COPIES)throw new JSONException("count");return (int)d;}
    private void persist(int g,R50DomUnitSweep.Frame p,R50DomUnitSweep.Frame f){final R50DomUnitSweep s=sweep;final File file=target;
        disk.execute(()->{try{R50DomUnitSweep.Saved saved=s.accept(p,f);
            // Reopen the completed, immutable checkpoint before returning evidence.
            final R50DomUnitSweep.Saved result;try{result=saved.listComplete?R50DomUnitSweep.decode(new AtomicFile(file).readFully()):saved;}catch(IOException|RuntimeException e){throw new R50DomUnitSweep.Rejection("FINAL_CHECKPOINT_READBACK_FAILED");}
            final String changes=result.listComplete?comparePrevious(file,result):"";
            main.post(()->{if(!current(g)){if(active&&g==generation)stop("ROUTE_CHANGED");return;}accepted=f;recoveries=0;listener.progress(result.copies.size(),result.expected);if(!current(g)){if(active&&g==generation)stop("ROUTE_CHANGED");return;}
            if(result.listComplete){active=false;++generation;listener.finished(file,result,changes);}
            else if(f.bottom)stop("INCOMPLETE_AT_BOTTOM");else command(g,"advance",f.top,f.extent,obj->settle(g));});}
            catch(R50DomUnitSweep.Rejection e){main.post(()->{if(!current(g)){if(active&&g==generation)stop("ROUTE_CHANGED");return;}if("WINDOW_OVERLAP_MISSING".equals(e.code)&&recoverOverlap(g,f))return;stop(e.code);});}
            catch(IOException|RuntimeException e){main.post(()->{if(active&&g==generation)stop("CHECKPOINT_PROCESSING_FAILED");});}});
    }
    /** A rejected disjoint window is never saved. Seek only halfway toward the
     * last durable position, with a strict bounded retry budget and a fresh read. */
    private boolean recoverOverlap(int g,R50DomUnitSweep.Frame rejected){
        if(accepted==null||recoveries>=4||rejected.total!=accepted.total)return false;
        double gap=rejected.top-accepted.top,mid=accepted.top+Math.floor(gap/2.0);
        if(gap<4||mid<=accepted.top||rejected.top-mid>Math.floor(rejected.viewport*.75)+2)return false;
        recoveries++;fraction=Math.max(0.20,fraction/2.0);
        command(g,"recover",rejected.top,rejected.extent,mid,obj->settle(g));return true;
    }
    /** Cancel on every main-frame navigation, user interaction, pause or detach.
     * An already in-flight private write may finish; no callback may resume scrolling. */
    public void cancel(){ui();if(active)stop("CANCELLED");}
    public void clearCheckpoints(){ui();cancel();if(!closed)disk.execute(()->{File dir=new File(context.getNoBackupFilesDir(),"dom-unit-sweeps");File[] files=dir.listFiles();if(files!=null)for(File file:files)if(file.isFile())file.delete();});}
    /** Review a previously completed immutable scan, never silently publish or rescan. */
    public void reviewLatest(boolean explicitSameAccountConfirmation){
        ui();if(closed||active||!explicitSameAccountConfirmation||!allowed())throw new IllegalStateException("review scope");
        active=true;int g=++generation;target=null;
        disk.execute(()->{
            try{
                File dir=new File(context.getNoBackupFilesDir(),"dom-unit-sweeps");
                File[] files=dir.listFiles(f->f.isFile()&&f.getName().matches("[0-9a-f-]{36}\\.bin"));
                if(files==null||files.length==0||files.length>128)throw new IOException("no bounded saved scans");
                Arrays.sort(files,Comparator.comparingLong(File::lastModified).reversed().thenComparing(File::getName));
                File found=null;R50DomUnitSweep.Saved saved=null;
                for(File f:files){
                    if(f.length()>8*1024*1024)throw new IOException("checkpoint size");
                    R50DomUnitSweep.Saved candidate=R50DomUnitSweep.decode(new AtomicFile(f).readFully());
                    if(!f.getName().equals(candidate.capture+".bin"))throw new IOException("checkpoint filename");
                    if(candidate.listComplete){found=f;saved=candidate;break;}
                }
                final File file=found;final R50DomUnitSweep.Saved result=saved;
                final String changes=result==null?"":comparePrevious(file,result);
                main.post(()->{if(!current(g)){if(active&&g==generation)stop("ROUTE_CHANGED");return;}
                    if(result==null){stop("NO_COMPLETE_SCAN");return;}active=false;++generation;listener.finished(file,result,changes);});
            }catch(IOException|RuntimeException e){main.post(()->{if(active&&g==generation)stop("SAVED_SCAN_UNAVAILABLE");});}
        });
    }
    /** Disk thread only. Corrupt, oversized or ambiguous history never blocks a fresh upload. */
    private String comparePrevious(File current,R50DomUnitSweep.Saved result){
        try{
            File[] files=current.getParentFile().listFiles(f->f.isFile()&&f.getName().matches("[0-9a-f-]{36}\\.bin")&&!f.equals(current));
            if(files==null||files.length>127)throw new IOException("history bounds");
            List<R50DomUnitSweep.Saved> candidates=new ArrayList<>();long bytes=0;
            for(File f:files){long size=f.length();bytes+=size;if(size<60||size>8*1024*1024||bytes>32*1024*1024)throw new IOException("history bounds");
                R50DomUnitSweep.Saved s=R50DomUnitSweep.decode(new AtomicFile(f).readFully());
                if(!f.getName().equals(s.capture+".bin"))throw new IOException("history identity");if(s.listComplete)candidates.add(s);
            }
            return R60RosterDelta.compare(result,candidates);
        }catch(IOException|RuntimeException e){return "Changes unavailable: local history could not be safely compared.";}
    }
    private void stop(String code){if(!active)return;active=false;++generation;listener.stopped(code,target);}
    @Override public void close(){ui();cancel();closed=true;disk.shutdown();}
}
