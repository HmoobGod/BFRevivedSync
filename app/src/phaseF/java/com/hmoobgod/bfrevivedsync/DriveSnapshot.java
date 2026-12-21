package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import java.util.regex.*;

/** Create only. Never update an existing file, including on failed readback. */
final class DriveSnapshot {
    private static final String ROOT="https://www.googleapis.com";
    private static HttpsURLConnection connect(String address,String method,String token)throws IOException{
        URL url=new URL(address);
        if(!"https".equals(url.getProtocol())||!"www.googleapis.com".equals(url.getHost())||
            url.getUserInfo()!=null||url.getPort()!=-1||url.getRef()!=null)throw new IOException();
        HttpsURLConnection c=(HttpsURLConnection)url.openConnection();
        c.setInstanceFollowRedirects(false);
        c.setUseCaches(false);
        c.setConnectTimeout(20000);
        c.setReadTimeout(90000);
        c.setRequestMethod(method);
        c.setRequestProperty("Authorization","Bearer "+token);
        c.setRequestProperty("Accept-Encoding","identity");
        return c;
    }
    private static void success(HttpsURLConnection c)throws IOException{
        int code=c.getResponseCode();
        if(code!=200&&code!=201)throw new IOException();
    }
    static String create(R210VerifiedExport file,String token)throws Exception{
        String name="BF-Revived-"+System.currentTimeMillis()+"-"+file.sha256.substring(0,12)+".json";
        java.util.Map<String,String> attributes=new java.util.TreeMap<>();
        attributes.put("name",name);
        attributes.put("mimeType","application/json");
        byte[] metadata=AiStageJson.encode(attributes);
        HttpsURLConnection start=connect(ROOT+"/upload/drive/v3/files?uploadType=resumable&fields=id","POST",token);
        String location;
        try{
            start.setDoOutput(true);
            start.setFixedLengthStreamingMode(metadata.length);
            start.setRequestProperty("Content-Type","application/json; charset=UTF-8");
            start.setRequestProperty("X-Upload-Content-Type","application/json");
            start.setRequestProperty("X-Upload-Content-Length",Long.toString(file.bytes));
            try(OutputStream out=start.getOutputStream()){out.write(metadata);}
            success(start);
            location=start.getHeaderField("Location");
            if(location==null||!location.startsWith(ROOT+"/upload/drive/v3/files?"))throw new IOException();
        }finally{start.disconnect();}
        HttpsURLConnection upload=connect(location,"PUT",token);
        String id;
        try{
            upload.setDoOutput(true);
            upload.setFixedLengthStreamingMode(file.bytes);
            upload.setRequestProperty("Content-Type","application/json");
            try(InputStream in=new FileInputStream(file.file);OutputStream out=upload.getOutputStream()){
                R163ArchiveExport.verify(in,file.bytes,file.sha256,out);
            }
            success(upload);
            try(InputStream in=upload.getInputStream();ByteArrayOutputStream data=new ByteArrayOutputStream()){
                byte[] b=new byte[4096];
                for(int n;(n=in.read(b))!=-1;){
                    if(data.size()+n>65536)throw new IOException();
                    data.write(b,0,n);
                }
                // The create request selects only id. Reject duplicate keys and extra fields.
                Matcher match=Pattern.compile("\\s*\\{\\s*\"id\"\\s*:\\s*\"([A-Za-z0-9_-]{1,200})\"\\s*\\}\\s*")
                    .matcher(data.toString("UTF-8"));
                if(!match.matches())throw new IOException();
                id=match.group(1);
            }
        }finally{upload.disconnect();}
        HttpsURLConnection read=connect(ROOT+"/drive/v3/files/"+id+"?alt=media","GET",token);
        try{
            success(read);
            try(InputStream in=read.getInputStream()){R163ArchiveExport.verify(in,file.bytes,file.sha256,null);}
        }finally{read.disconnect();}
        return name;
    }
}
