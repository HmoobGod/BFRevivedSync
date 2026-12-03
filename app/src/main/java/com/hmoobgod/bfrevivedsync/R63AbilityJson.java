package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import org.json.*;

/** Reads only the exact details member from the user-owned pinned APK. */
final class R63AbilityJson {
    static R63AbilityIndex decode(byte[] bytes,CompanionReference ref)throws IOException{
        try{
            if(bytes==null||bytes.length!=R63AbilityIndex.DETAILS_SIZE||!R63AbilityIndex.DETAILS_SHA.equals(CompanionReference.hex(MessageDigest.getInstance("SHA-256").digest(bytes))))throw new IOException("ability member hash");
            JSONObject root=new JSONObject(new String(bytes,StandardCharsets.UTF_8));if(root.length()!=R63AbilityIndex.UNIT_COUNT||ref.size("UNITS")!=R63AbilityIndex.UNIT_COUNT)throw new IOException("ability count");
            R63AbilityIndex out=new R63AbilityIndex(ref);
            for(Iterator<String> keys=root.keys();keys.hasNext();){String id=keys.next();JSONObject u=root.getJSONObject(id),leader=u.getJSONObject("leader");StringBuilder text=new StringBuilder();
                append(text,"LS",leader.getString("name"),leader.getString("desc"));
                JSONArray skills=u.getJSONArray("skills");if(skills.length()>3)throw new IOException("skill count");Set<String> seen=new HashSet<>();
                for(int i=0;i<skills.length();i++){JSONObject s=skills.getJSONObject(i);String label=s.getString("label");if(!Arrays.asList("BB","SBB","UBB").contains(label)||!seen.add(label))throw new IOException("skill label");
                    append(text,label,s.getString("name"),s.getString("desc"));String bc=s.getString("bc");if(bc.matches("[0-9]{1,4}"))text.append("BC cost: ").append(bc).append("\n");}
                append(text,"ES","",u.getString("extra"));out.add(id,text.length()==0?"No displayed ability descriptions in this reference.":text.toString());
            }return out;
        }catch(JSONException|NoSuchAlgorithmException|IllegalArgumentException e){throw new IOException("ability reference decode",e);}
    }
    private static void append(StringBuilder b,String label,String name,String desc)throws IOException{
        if(name.length()>256||desc.length()>1024||name.matches("(?s).*[\\p{Cntrl}].*")||desc.matches("(?s).*[\\p{Cntrl}].*"))throw new IOException("ability text bounds");
        if(!name.isEmpty()||!desc.isEmpty())b.append(label).append(": ").append(name).append(name.isEmpty()||desc.isEmpty()?"":" — ").append(desc).append("\n");
    }
}
