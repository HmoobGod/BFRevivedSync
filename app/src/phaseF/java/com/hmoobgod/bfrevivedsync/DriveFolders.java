package com.hmoobgod.bfrevivedsync;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;
import java.util.*;
import org.json.*;

/** IDs are persisted only after a successful private, writable folder check.
 * OAuth tokens never enter preferences. No folder creation or name-only selection. */
final class DriveFolders implements DriveSnapshot.Metadata {
    static final String ROOT="03 - Account Data", HISTORY="Historical Snapshots";
    static final String MIME="application/vnd.google-apps.folder";
    static final String ROOT_PIN="5d90a05d004e7b2a65c966706c14eb13dd08fbeb7d4a6812c702dc60e1dd818b";
    static final String HISTORY_PIN="0ec6f33f2389c6cd2d826cd12a6988a926f927267acd3a46892122ee7e48c600";
    private final SharedPreferences prefs;
    private String note="";
    DriveFolders(Context c){prefs=c.getSharedPreferences("r259_destinations",Context.MODE_PRIVATE);}
    boolean ready(){return prefs.contains(ROOT)&&prefs.contains(HISTORY);}
    boolean hasRoot(){return prefs.contains(ROOT);}
    public String note(){return note;}
    static boolean pinned(String id,String pin)throws IOException{
        return id!=null&&id.matches("[A-Za-z0-9_-]{1,200}")&&pin.equals(AiStageJson.digest(id.getBytes("UTF-8")));
    }
    static String only(String json)throws IOException{
        try{
            JSONObject o=new JSONObject(json);
            if(o.has("nextPageToken")||o.optBoolean("incompleteSearch",false))throw new IOException("partial list");
            JSONArray rows=o.getJSONArray("files");
            if(rows.length()==0)return "";
            if(rows.length()!=1)throw new IOException("ambiguous list");
            Object id=rows.getJSONObject(0).get("id");
            if(!(id instanceof String)||!id.toString().matches("[A-Za-z0-9_-]{1,200}"))throw new IOException("invalid ID");
            return id.toString();
        }catch(JSONException e){throw new IOException("list format");}
    }
    public String single(String json)throws IOException{return only(json);}
    static boolean valid(String json,String id,String parent)throws IOException{
        try{
            JSONObject o=new JSONObject(json);
            if(!id.equals(o.get("id"))||!MIME.equals(o.get("mimeType"))||
               !Boolean.FALSE.equals(o.get("trashed"))||!Boolean.FALSE.equals(o.get("shared"))||
               !Boolean.TRUE.equals(o.get("ownedByMe"))||
               !Boolean.TRUE.equals(o.getJSONObject("capabilities").get("canAddChildren")))return false;
            if(parent==null)return true;
            JSONArray parents=o.getJSONArray("parents");
            return parents.length()==1&&parent.equals(parents.get(0));
        }catch(JSONException invalid){throw new IOException("folder metadata");}
    }
    private static boolean check(String token,String id,String parent)throws IOException{
        if(!pinned(id,parent==null?ROOT_PIN:HISTORY_PIN))return false;
        return valid(DriveSnapshot.lookup("/"+id+
            "?fields=id,mimeType,trashed,shared,ownedByMe,parents,capabilities(canAddChildren)",token),id,parent);
    }
    public String resolve(String token,String parent)throws IOException{
        String name=parent==null?ROOT:HISTORY;
        String id=prefs.getString(name,"");
        try{
            if(id.isEmpty()){
                String q="trashed = false and 'me' in owners and name = '"+name+"' and mimeType = '"+MIME+"'"+
                    (parent==null?"":" and '"+parent+"' in parents");
                id=only(DriveSnapshot.lookup("?spaces=drive&pageSize=2&fields=incompleteSearch,nextPageToken,files(id)&q="+
                    java.net.URLEncoder.encode(q,"UTF-8").replace("+","%20"),token));
                if(id.isEmpty()){note=name+" not visible. Tap Select sync folder.";return null;}
            }
            if(!check(token,id,parent)){note=name+" failed identity or privacy check.";return null;}
            prefs.edit().putString(name,id).apply();
            return id;
        }catch(IOException e){
            if(DriveSnapshot.transientFailure(e))throw e;
            note=name+" unavailable ("+DriveSnapshot.reason(e)+"). Tap Select sync folder.";
            return null;
        }
    }
    String accept(String token,String selected)throws IOException{
        String root=prefs.getString(ROOT,""),history=prefs.getString(HISTORY,"");
        if(selected==null||selected.trim().isEmpty())return "Google returned no selection. Choose the project folders.";
        String[] ids=selected.split(",",-1);
        if(ids.length>2)return "Choose only the two project folders.";
        for(String raw:ids){
            String id=raw.trim();
            if(pinned(id,ROOT_PIN))root=id;
            else if(pinned(id,HISTORY_PIN))history=id;
            else return "Different folder selected. Existing destination unchanged.";
        }
        if(root.isEmpty())return "Select 03 - Account Data first.";
        if(!check(token,root,null))return "Account Data must be private and writable.";
        if(!history.isEmpty()&&!check(token,history,root))return "Historical Snapshots must be private inside Account Data.";
        SharedPreferences.Editor edit=prefs.edit().putString(ROOT,root);
        if(!history.isEmpty())edit.putString(HISTORY,history);
        if(!edit.commit())throw new IOException("folder storage");
        if(history.isEmpty())history=resolve(token,root);
        return history==null||history.isEmpty()?"Account Data linked. Tap Select sync folder again for Historical Snapshots.":
            "Both folders verified. Tap Sync All.";
    }
}
