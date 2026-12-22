package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import java.util.regex.*;

/** Immutable history and conditional updates of a locally receipted latest file. */
final class DriveSnapshot {
    interface Metadata {
        String resolve(String token,String parent)throws IOException;
        String single(String json)throws IOException;
        String note();
    }
    static final ThreadLocal<Metadata> metadata=new ThreadLocal<>();
    interface Progress {void stage(String label,int percent,boolean sending)throws IOException;}
    static final ThreadLocal<Progress> progress=new ThreadLocal<>();
    static void step(String label,int percent,boolean sending)throws IOException{
        Progress p=progress.get();if(p!=null)p.stage(label,percent,sending);
    }
    private static final String ROOT="https://www.googleapis.com";
    private static HttpsURLConnection connect(String address,String method,String token)throws IOException{
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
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
    private static final ThreadLocal<String> phase=new ThreadLocal<>();
    private static final class HttpFailure extends IOException {
        final int code;
        HttpFailure(int code){this.code=code;}
    }
    static String latestReason(Exception e){
        return phase.get()+" • "+reason(e);
    }
    static String reason(Exception e){
        if(e instanceof HttpFailure)return "HTTP "+((HttpFailure)e).code;
        if(e instanceof java.net.SocketTimeoutException)return "timeout";
        if(e instanceof java.net.UnknownHostException)return "network unavailable";
        if(e instanceof javax.net.ssl.SSLException)return "secure connection failed";
        return e.getClass().getSimpleName();
    }
    static String failure(Exception e){
        String stage=phase.get();
        return "R277 "+(stage==null?"Drive":stage)+" • "+reason(e)+
            ("folder lookup".equals(stage)||"upload setup".equals(stage)?" • No file sent.":" • Check Drive before retrying.");
    }
    static void begin(){phase.set("folder lookup");}
    static void clear(){phase.remove();progress.remove();metadata.remove();}
    static boolean retryAllowed(boolean sent,int attempt,Exception error){
        return !sent&&attempt<4&&(transientFailure(error)||error instanceof java.util.concurrent.TimeoutException);
    }
    static boolean transientFailure(Exception e){
        if(e instanceof HttpFailure){
            int c=((HttpFailure)e).code;
            return c==408||c==429||c>=500&&c<=599;
        }
        return e instanceof java.net.UnknownHostException||e instanceof java.net.SocketTimeoutException||
            e instanceof java.net.SocketException||e instanceof java.io.EOFException;
    }
    static String account(String token)throws IOException{
        HttpsURLConnection c=connect(ROOT+"/drive/v3/about?fields=user(permissionId)","GET",token);
        try{
            success(c);
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                for(int b;(b=in.read())!=-1;){if(out.size()>=2048)throw new IOException();out.write(b);}
                Matcher m=Pattern.compile("\"permissionId\"\\s*:\\s*\"([A-Za-z0-9_-]{1,200})\"").matcher(out.toString("UTF-8"));
                if(!m.find())throw new IOException();
                return AiStageJson.digest(m.group(1).getBytes("UTF-8"));
            }
        }finally{c.disconnect();}
    }
    static boolean canFallback(Exception e){
        if(!(e instanceof HttpFailure))return false;
        int code=((HttpFailure)e).code;
        return code==400||code==403||code==404;
    }
    private static void success(HttpsURLConnection c)throws IOException{
        int code=c.getResponseCode();
        if(code!=200&&code!=201)throw new HttpFailure(code);
    }
    static String lookup(String path,String token)throws IOException{
        return lookup(path,token,null);
    }
    private static String lookup(String path,String token,String[] tag)throws IOException{
        return readMetadata(ROOT+"/drive/v3/files"+path,token,tag);
    }
    private static String readMetadata(String url,String token,String[] tag)throws IOException{
        HttpsURLConnection c=connect(url,"GET",token);
        try{
            success(c);
            if(tag!=null)tag[0]=c.getHeaderField("ETag");
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buf=new byte[1024];
                for(int n;(n=in.read(buf))!=-1;){
                    if(out.size()+n>4096)throw new IOException();
                    out.write(buf,0,n);
                }
                return out.toString("UTF-8");
            }
        }finally{c.disconnect();}
    }
    // Only accept a single, owned, private folder visible under drive.file.
    // Unexpected fields (including a pagination token) prevent automatic selection.
    static String destination(String token)throws IOException{
        if(metadata.get()!=null)return metadata.get().resolve(token,null);
        return folder(token,"03 - Account Data","5d90a05d004e7b2a65c966706c14eb13dd08fbeb7d4a6812c702dc60e1dd818b","");
    }
    static String history(String token,String parent)throws IOException{
        if(!parent.matches("[A-Za-z0-9_-]{1,200}"))throw new IOException();
        if(metadata.get()!=null)return metadata.get().resolve(token,parent);
        return folder(token,"Historical Snapshots","0ec6f33f2389c6cd2d826cd12a6988a926f927267acd3a46892122ee7e48c600",
            " and '"+parent+"' in parents");
    }
    static String folder(String token,String name,String pin,String extra)throws IOException{
        String query="trashed = false and 'me' in owners and name = '"+name+"' "+
            "and mimeType = 'application/vnd.google-apps.folder'"+extra;
        String result=lookup("?spaces=drive&pageSize=2&fields=nextPageToken,files(id)&q="+
            java.net.URLEncoder.encode(query,"UTF-8").replace("+","%20"),token);
        Matcher m=Pattern.compile("\\s*\\{\\s*\"files\"\\s*:\\s*\\[\\s*\\{\\s*\"id\"\\s*:\\s*\"([A-Za-z0-9_-]{1,200})\"\\s*\\}\\s*\\]\\s*\\}\\s*").matcher(result);
        if(!m.matches())return null;
        String id=m.group(1);
        if(!pin.equals(AiStageJson.digest(id.getBytes("UTF-8"))))return null;
        return lookup("/"+id+"?fields=shared",token).matches("\\s*\\{\\s*\"shared\"\\s*:\\s*false\\s*\\}\\s*")?id:null;
    }
    static String create(R210VerifiedExport file,String token)throws Exception{
        return create(file,token,null);
    }
    static String create(R210VerifiedExport file,String token,String parent)throws Exception{
        if(parent!=null&&!parent.matches("[A-Za-z0-9_-]{1,200}"))throw new IOException();
        String name="BF-Revived-"+System.currentTimeMillis()+"-"+file.sha256.substring(0,12)+".json";
        try{upload(file,token,parent,name);}
        catch(IOException e){
            // Only a rejected initiation may fall back. Never repeat a media PUT.
            if(parent==null||!"upload setup".equals(phase.get())||!canFallback(e))throw e;
            upload(file,token,null,name);
            return "My Drive fallback • "+name;
        }
        return name;
    }
    private static String upload(R210VerifiedExport file,String token,String parent,String name)throws Exception{
        phase.set("upload setup");step("Preparing Drive transfer",55,false);
        java.util.Map<String,Object> attributes=new java.util.TreeMap<>();
        attributes.put("name",name);
        attributes.put("mimeType","application/json");
        if(parent!=null)attributes.put("parents",java.util.Collections.singletonList(parent));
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
        phase.set("file transfer");step("Uploading snapshot",65,true);
        HttpsURLConnection upload=connect(location,"PUT",token);
        String id;
        try{
            upload.setDoOutput(true);
            upload.setFixedLengthStreamingMode(file.bytes);
            upload.setRequestProperty("Content-Type","application/json");
            try(InputStream in=new FileInputStream(file.file);OutputStream out=upload.getOutputStream()){
                R163ArchiveExport.verify(in,file.bytes,file.sha256,new FilterOutputStream(out){
                    @Override public void write(byte[] b,int off,int len)throws IOException{
                        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                        out.write(b,off,len);
                    }
                });
            }
            success(upload);
            phase.set("file ID verification");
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
        phase.set("file readback");step("Checking uploaded bytes",85,false);
        HttpsURLConnection read=connect(ROOT+"/drive/v3/files/"+id+"?alt=media","GET",token);
        try{
            success(read);
            try(InputStream in=read.getInputStream()){R163ArchiveExport.verify(in,file.bytes,file.sha256,null);}
        }finally{read.disconnect();}
        phase.set("folder verification");
        if(parent!=null&&!lookup("/"+id+"?fields=parents",token).matches(
            "\\s*\\{\\s*\"parents\"\\s*:\\s*\\[\\s*\""+parent+"\"\\s*\\]\\s*\\}\\s*"))throw new IOException();
        return id;
    }
    private static final String LATEST="latest-account.json";
    static String current(String token,String parent)throws IOException{
        if(!parent.matches("[A-Za-z0-9_-]{1,200}"))throw new IOException();
        String q="trashed = false and '"+parent+"' in parents and name = '"+LATEST+"'";
        String result=lookup("?spaces=drive&pageSize=2&fields=incompleteSearch,nextPageToken,files(id)&q="+
            java.net.URLEncoder.encode(q,"UTF-8").replace("+","%20"),token);
        if(metadata.get()!=null)return metadata.get().single(result);
        result=result.replaceAll("\\s","");
        if(result.equals("{\"files\":[]}"))return "";
        Matcher m=Pattern.compile("\\{\"files\":\\[\\{\"id\":\"([A-Za-z0-9_-]{1,200})\"\\}\\]\\}").matcher(result);
        if(!m.matches())throw new IOException("ambiguous latest");
        return m.group(1);
    }
    static boolean strong(String tag){
        if(tag==null||tag.length()<3||tag.length()>512||tag.charAt(0)!='"'||tag.charAt(tag.length()-1)!='"')return false;
        for(int i=1;i<tag.length()-1;i++){
            char c=tag.charAt(i);
            if(c<33||c>126||c=='"')return false;
        }
        return true;
    }
    static String verifyCurrent(String token,String id,long bytes,String sha)throws IOException{
        return verifyCurrent(token,id,bytes,sha,null);
    }
    private static String verifyCurrent(String token,String id,long bytes,String sha,OutputStream copy)throws IOException{
        String[] meta=new String[1];
        if(!id.matches("[A-Za-z0-9_-]{1,200}")||
            !lookup("/"+id+"?fields=shared",token,meta).matches("\\s*\\{\\s*\"shared\"\\s*:\\s*false\\s*\\}\\s*"))
            throw new IOException("private latest required");
        HttpsURLConnection c=connect(ROOT+"/drive/v3/files/"+id+"?alt=media","GET",token);
        try{
            success(c);
            String media=c.getHeaderField("ETag");
            try(InputStream in=c.getInputStream()){R163ArchiveExport.verify(in,bytes,sha,copy);}
            if(strong(media))return media;
            // A metadata validator is usable only when stable across byte verification.
            if(strong(meta[0])){
                String[] after=new String[1];
                lookup("/"+id+"?fields=shared",token,after);
                if(meta[0].equals(after[0]))return meta[0];
            }
            return null;
        }finally{c.disconnect();}
    }
    // A current file may advance only after its exact previous bytes have
    // been independently reread from the pinned historical folder.
    static void archivePrior(File dir,String token,String history,SyncReceipt prior)throws Exception{
        if(history==null||!history.matches("[A-Za-z0-9_-]{1,200}"))throw new IOException("history required");
        R210VerifiedExport backup=R210VerifiedExport.stage(dir,false,
            out->verifyCurrent(token,prior.id,prior.bytes,prior.sha,out));
        try{
            if(backup.bytes!=prior.bytes||!backup.sha256.equals(prior.sha))throw new IOException("backup mismatch");
            String archived=upload(backup,token,history,"BF-Revived-"+prior.at+"-"+prior.sha.substring(0,12)+"-prior.json");
            if(prior.id.equals(archived))throw new IOException("archive identity");
        }finally{backup.discard();}
    }
    private static String revision(String token,String id)throws IOException{
        if(!id.matches("[A-Za-z0-9_-]{1,200}"))throw new IOException();
        String raw=readMetadata(ROOT+"/drive/v2/files/"+id+"?fields=etag",token,null);
        Matcher m=Pattern.compile("\\s*\\{\\s*\"etag\"\\s*:\\s*\"\\\\\"([^\"\\\\\\s]{1,510})\\\\\"\"\\s*\\}\\s*").matcher(raw);
        if(!m.matches())throw new IOException("missing strong file ETag");
        String tag="\""+m.group(1)+"\"";
        if(!strong(tag))throw new IOException();
        return tag;
    }
    static String stableRevision(String token,String id,long bytes,String sha)throws IOException{
        phase.set("Drive v2 file ETag");
        String first=revision(token,id);
        phase.set("prior file byte check");
        verifyCurrent(token,id,bytes,sha);
        phase.set("Drive revision changed or unavailable");
        if(!first.equals(revision(token,id)))throw new IOException("stale revision");
        return first;
    }
    static String publishLatest(R210VerifiedExport file,String token,String parent,String prior,String tag)throws Exception{
        return publishLatest(file,token,parent,prior,tag,false);
    }
    static String publishLatest(R210VerifiedExport file,String token,String parent,String prior,String tag,boolean v2)throws Exception{
        phase.set("latest identity recheck");
        if(!current(token,parent).equals(prior))throw new IOException("latest changed");
        step("Updating latest file",92,false);
        String id=prior;
        if(prior.isEmpty()){
            id=upload(file,token,parent,LATEST);
        }else{
            phase.set("no stable Drive ETag, original preserved");
            if(!strong(tag))throw new IOException("strong validator required");
            phase.set("conditional media upload");
            HttpsURLConnection c=v2?connect(ROOT+"/upload/drive/v2/files/"+id+
                "?uploadType=media&newRevision=true&fields=id","PUT",token):connect(ROOT+"/upload/drive/v3/files/"+id+"?uploadType=media&fields=id","POST",token);
            try{
                if(!v2)c.setRequestProperty("X-HTTP-Method-Override","PATCH");
                c.setRequestProperty("If-Match",tag);
                c.setRequestProperty("Content-Type","application/json");
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(file.bytes);
                try(InputStream in=new FileInputStream(file.file);OutputStream out=c.getOutputStream()){
                    R163ArchiveExport.verify(in,file.bytes,file.sha256,new FilterOutputStream(out){
                    @Override public void write(byte[] b,int off,int len)throws IOException{
                        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                        out.write(b,off,len);
                    }
                });
                }
                success(c);
            }finally{c.disconnect();}
            phase.set("latest byte verification");
            verifyCurrent(token,id,file.bytes,file.sha256);
        }
        phase.set("latest ID verification");
        if(!id.equals(current(token,parent)))throw new IOException("latest readback");
        return id;
    }
}
