package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import org.junit.Test;
import static org.junit.Assert.*;

public class DriveFoldersTest {
    private static final String FOLDER="{\"parents\":[\"parent\"],\"mimeType\":\"application/vnd.google-apps.folder\","
        +"\"ownedByMe\":true,\"id\":\"folder\",\"capabilities\":{\"canAddChildren\":true},\"trashed\":false,\"shared\":false}";
    @Test public void reorderedAndExtraFields()throws Exception{
        assertEquals("id_1",DriveFolders.only("{\"kind\":\"drive#fileList\", \"files\":[{\"name\":\"n\",\"id\":\"id_1\"}],\"incompleteSearch\":false}"));
        assertEquals("",DriveFolders.only("{\"files\":[]}"));
        assertTrue(DriveFolders.valid(FOLDER,"folder","parent"));
    }
    @Test public void partialAndAmbiguous()throws Exception{
        for(String x:new String[]{"{}","bad","{\"files\":[{},{}]}","{\"files\":[],\"nextPageToken\":\"more\"}",
                "{\"files\":[],\"incompleteSearch\":true}","{\"files\":[{\"id\":\"../x\"}]}"}){
            try{DriveFolders.only(x);fail();}catch(IOException expected){}
        }
    }
    @Test public void privateWritableAndExact()throws Exception{
        assertFalse(DriveFolders.valid(FOLDER,"other","parent"));
        assertFalse(DriveFolders.valid(FOLDER,"folder","wrong"));
        assertFalse(DriveFolders.valid(FOLDER.replace("false","true"),"folder","parent"));
        assertFalse(DriveFolders.valid(FOLDER.replace("true","false"),"folder","parent"));
        assertFalse(DriveFolders.valid(FOLDER.replace("apps.folder","apps.document"),"folder","parent"));
        assertFalse(DriveFolders.valid(FOLDER.replace("\"shared\":false","\"shared\":true"),"folder","parent"));
        assertFalse(DriveFolders.valid(FOLDER.replace("\"canAddChildren\":true","\"canAddChildren\":false"),"folder","parent"));
        assertFalse(DriveFolders.pinned("wrong",DriveFolders.ROOT_PIN));
        assertFalse(DriveFolders.pinned("wrong",DriveFolders.HISTORY_PIN));
        assertTrue(DriveFolders.pinned("synthetic",AiStageJson.digest("synthetic".getBytes("UTF-8"))));
    }
}
