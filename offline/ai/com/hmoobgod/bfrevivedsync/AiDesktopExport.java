package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** Offline desktop helper for exclusive publication of a completed file. */
final class AiDesktopExport {
    static String save(Map<String,List<List<String>>> tables,Path path)throws IOException{
        Path target=path.toAbsolutePath();if(Files.exists(target))throw new IOException("export exists");
        Path temp=Files.createTempFile(target.getParent(),".bf-ai-",".tmp");
        try{
            String hash;try(OutputStream out=Files.newOutputStream(temp)){hash=AiExport.write(tables,out,AiExport.MAX_BYTES);}
            // Hard link publishes an already completed file without overwriting a race-created target.
            Files.createLink(target,temp);return hash;
        }finally{Files.deleteIfExists(temp);}
    }
}
