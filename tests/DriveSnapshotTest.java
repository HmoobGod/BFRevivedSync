package com.hmoobgod.bfrevivedsync;
import java.net.*;
import java.io.*;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import java.security.cert.Certificate;

public final class DriveSnapshotTest {
    static String fault;
    static List<String> calls=new ArrayList<>();
    static byte[] payload=new byte[7595876];
    static void require(boolean b){if(!b)throw new AssertionError(fault);}
    static class Fake extends HttpsURLConnection {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        Fake(URL url){super(url);}
        public void connect(){}
        public void disconnect(){}
        public boolean usingProxy(){return false;}
        public String getCipherSuite(){return null;}
        public Certificate[] getLocalCertificates(){return null;}
        public Certificate[] getServerCertificates(){return null;}
        public OutputStream getOutputStream(){return out;}
        public int getResponseCode(){
            require(!getInstanceFollowRedirects()&&"Bearer dummy".equals(getRequestProperty("Authorization")));
            require(url.getHost().equals("www.googleapis.com"));
            calls.add(method);
            if(method.equals("POST"))return fault.equals("grant")?403:200;
            if(method.equals("PUT")){
                require(Arrays.equals(payload,out.toByteArray()));
                return fault.equals("partial")?308:200;
            }
            require(method.equals("GET")&&url.getFile().equals("/drive/v3/files/file_1?alt=media"));
            return fault.equals("redirect")?302:200;
        }
        public String getHeaderField(String key){
            return fault.equals("foreign")?"https://example.invalid/upload":"https://www.googleapis.com/upload/drive/v3/files?upload_id=example";
        }
        public InputStream getInputStream(){
            if(method.equals("PUT"))return new ByteArrayInputStream((fault.equals("id")?"{\"id\":\"../\"}":"{ \"id\": \"file_1\" }\n").getBytes());
            byte[] data=payload.clone();
            if(fault.equals("corrupt"))data[0]++;
            return new ByteArrayInputStream(data,0,data.length-(fault.equals("short")?1:0));
        }
    }
    public static void main(String[] args)throws Exception{
        URL.setURLStreamHandlerFactory(proto->proto.equals("https")?new URLStreamHandler(){
            protected URLConnection openConnection(URL u){return new Fake(u);}
        }:null);
        new Random(255).nextBytes(payload);
        R210VerifiedExport file=R210VerifiedExport.stage(new File(System.getProperty("java.io.tmpdir")),false,o->o.write(payload));
        try{
            for(String mode:new String[]{"ok","grant","foreign","partial","id","redirect","corrupt","short"}){
                fault=mode;calls.clear();
                try{DriveSnapshot.create(file,"dummy");require(mode.equals("ok"));}
                catch(IOException e){require(!mode.equals("ok"));}
                int expected=mode.matches("grant|foreign")?1:mode.matches("partial|id")?2:3;
                require(calls.equals(Arrays.asList("POST","PUT","GET").subList(0,expected)));
                System.out.println("PASS "+mode);
            }
        }finally{file.discard();}
    }
}
