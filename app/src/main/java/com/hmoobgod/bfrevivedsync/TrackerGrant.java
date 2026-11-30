package com.hmoobgod.bfrevivedsync;
import java.util.*;
/** Picker grants are accepted only for the explicit tracker, not an arbitrary selected file. */
public final class TrackerGrant {
    public static final String SCOPE="https://www.googleapis.com/auth/drive.file";
    private TrackerGrant(){}
    public static boolean allowed(String target, Collection<String> scopes, String picked, boolean picker){
        try{if(target==null||!target.equals(TrackerTarget.parse(target)))return false;}catch(IllegalArgumentException e){return false;}
        if(scopes==null||scopes.size()!=1||!scopes.contains(SCOPE))return false;
        // Non-picker refresh of an already-approved target still requires header readback.
        if(!picker)return picked==null||picked.isEmpty()||target.equals(picked);
        return target.equals(picked);
    }
}
