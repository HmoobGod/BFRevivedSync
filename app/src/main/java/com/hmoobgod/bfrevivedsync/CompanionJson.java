package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import org.json.*;

/** Android JSON adapter for the exact hash-pinned local APK. */
final class CompanionJson {
    static CompanionReference decode(byte[] version,byte[] units,byte[] items)throws IOException{
        try{
            if(!CompanionReference.VERSION.equals(object(version).getString("version")))throw new IOException("catalog version");
            CompanionReference result=new CompanionReference();JSONObject u=object(units),i=object(items);
            if(u.length()!=3394||i.length()!=1639)throw new IOException("catalog counts");
            for(Iterator<String> keys=u.keys();keys.hasNext();){String id=keys.next();JSONArray row=u.getJSONArray(id);result.add("UNITS",id,row.getString(0),row.getString(2),Integer.toString(row.getInt(1)));}
            for(Iterator<String> keys=i.keys();keys.hasNext();){String id=keys.next();JSONObject row=i.getJSONObject(id);if(!id.equals(row.getString("id")))throw new IOException("item ID");String kind=row.isNull("type")?"":row.getString("type");result.add(kind.isEmpty()?"ITEMS":"SPHERES",id,row.getString("name"),kind,Integer.toString(row.getInt("rarity")));}
            if(result.size("SPHERES")!=1037||result.size("ITEMS")!=602)throw new IOException("catalog category counts");return result;
        }catch(JSONException|IllegalArgumentException e){throw new IOException("catalog JSON",e);}
    }
    private static JSONObject object(byte[] b)throws JSONException{return new JSONObject(new String(b,StandardCharsets.UTF_8));}
}
