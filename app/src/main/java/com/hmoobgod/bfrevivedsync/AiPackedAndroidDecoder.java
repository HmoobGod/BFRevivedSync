package com.hmoobgod.bfrevivedsync;

import android.util.JsonReader;
import android.util.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.require;

/** Strict bounded Android parser; does not accept numeric coercion or nested objects. */
final class AiPackedAndroidDecoder {
    static List<List<String>> group(String json)throws IOException{
        require(json.length()<=AiCompactDetails.MAX_GROUP_BYTES,"packed decoder bound");List<List<String>> out=new ArrayList<>();
        try(JsonReader reader=new JsonReader(new StringReader(json))){reader.beginArray();while(reader.hasNext()){
            require(out.size()<AiCompactDetails.MAX_GROUP_ROWS,"packed group rows");List<String> row=new ArrayList<>(6);reader.beginArray();while(reader.hasNext()){
                require(row.size()<6&&reader.peek()==JsonToken.STRING,"packed literal token");row.add(reader.nextString());}
            reader.endArray();require(row.size()==6,"packed detail width");out.add(row);}
            reader.endArray();require(reader.peek()==JsonToken.END_DOCUMENT,"packed trailing token");return out;
        }catch(IllegalStateException|NumberFormatException bad){throw new IOException("packed group JSON",bad);}
    }
}
