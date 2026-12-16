package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

/** Gated Android entry point. No UI invocation, scope request, or write endpoint.
 * Caller must supply a separately approved, pinned historical mirror and a
 * lifecycle guard. Actual file authorization is checked by each Google GET.
 */
public final class JsonHistoricalGrant {
    private static JsonDriveCooldown cooldown;
    private JsonHistoricalGrant(){}
    private static synchronized JsonDriveCooldown cooldown(Context context)throws IOException {
        if(cooldown==null){
            final SharedPreferences prefs=context.getApplicationContext().getSharedPreferences("bf_json_drive_cooldown_v1",Context.MODE_PRIVATE);
            cooldown=new JsonDriveCooldown(new JsonDriveCooldown.Store(){
                public long load()throws IOException{try{return prefs.getLong("seconds",0);}catch(RuntimeException e){throw new IOException("Invalid Drive cooldown store");}}
                public void save(long seconds)throws IOException{if(!prefs.edit().putLong("seconds",seconds).commit())throw new IOException("Drive cooldown commit failed");}
            },SystemClock::elapsedRealtime,System::currentTimeMillis);
        }
        return cooldown;
    }
    public static JsonHistoricalReadSession open(Context context,AuthorizationResult result,Set<String> approved,
            JsonDriveReadTransport.Descriptor root,String innerSha,long revision,Map<String,String> trusted,
            JsonDriveReadTransport.Guard guard)throws IOException {
        if(context==null||result==null||result.hasResolution()||guard==null)throw new IOException("Completed authorization required");
        final Collection<String> scopes=result.getGrantedScopes(); final String token=result.getAccessToken();
        if(scopes==null||scopes.size()!=1||!scopes.contains(TrackerGrant.SCOPE)||token==null||token.isEmpty())throw new IOException("Exact drive.file authorization required");
        guard.check();
        return JsonHistoricalReadSession.open(scopes,approved,root,innerSha,revision,trusted,()->token,guard,
            url->(HttpsURLConnection)url.openConnection(),cooldown(context),8192,64L*1024*1024);
    }
}
