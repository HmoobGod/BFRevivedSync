package com.hmoobgod.bfrevivedsync;

import android.util.JsonReader;
import android.util.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.require;

/** Strict, bounded manifest parser. No coercion, duplicate keys or trailing data. */
final class AiManifestAndroidDecoder {
    static Map<?,?> decode(String pointer)throws IOException{
        require(AiStageJson.literal(pointer)&&!pointer.isEmpty(),"manifest size or literal");
        try(JsonReader in=new JsonReader(new StringReader(pointer))){
            Object value=value(in,0,new int[]{20000});
            require(value instanceof Map&&in.peek()==JsonToken.END_DOCUMENT,"manifest root or trailing token");
            require(pointer.equals(new String(AiStageJson.encode(value),StandardCharsets.UTF_8)),"manifest canonical bytes");
            return (Map<?,?>)value;
        }catch(IllegalStateException|NumberFormatException e){throw new IOException("invalid manifest",e);}
    }
    private static Object value(JsonReader in,int depth,int[] budget)throws IOException{
        require(depth<=16&&--budget[0]>=0,"manifest depth or node budget");
        switch(in.peek()){
            case BEGIN_OBJECT:
                Map<String,Object> m=new TreeMap<>();in.beginObject();while(in.hasNext()){
                    String key=in.nextName();require(AiStageJson.literal(key)&&!m.containsKey(key),"manifest duplicate key or literal");m.put(key,value(in,depth+1,budget));
                }in.endObject();return m;
            case BEGIN_ARRAY:
                List<Object> list=new ArrayList<>();in.beginArray();while(in.hasNext())list.add(value(in,depth+1,budget));in.endArray();return list;
            case STRING:
                String s=in.nextString();require(AiStageJson.literal(s),"manifest literal");return s;
            case NUMBER:return AiStagePlan.readInteger(in);
            default:throw new IOException("manifest token");
        }
    }
}
