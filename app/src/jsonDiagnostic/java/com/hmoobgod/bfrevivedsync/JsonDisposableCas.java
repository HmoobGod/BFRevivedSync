package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.*;
import javax.net.ssl.HttpsURLConnection;

/** Diagnostic-only one-shot raw media probe. Never accepts an existing target ID. */
final class JsonDisposableCas {
    static final String API="https://www.googleapis.com/drive/v3/files";
    static final String UPLOAD="https://www.googleapis.com/upload/drive/v3/files";
    static final String FIELDS="id,name,mimeType,ownedByMe,shared,trashed";
    static final int CAP=16384;
    private final JsonDriveReadTransport.Token token;
    private final JsonDriveReadTransport.Guard guard;
    private final JsonDriveReadTransport.ConnectionFactory factory;
    private final JsonDriveReadTransport.Quota quota;
    private boolean used;
    static final class Receipt {
        String stage="NOT_RUN", fixtureId, fixtureName, finalSha256;
        int requests, create, metadata, initial, valid, updated, stale, last;
        boolean passed;
    }
    private static final class Response {
        final int status; final byte[] body; final String etag;
        Response(int s,byte[] b,String e){status=s;body=b;etag=e;}
    }
    JsonDisposableCas(Collection<String> scopes, JsonDriveReadTransport.Token token,
            JsonDriveReadTransport.Guard guard, JsonDriveReadTransport.ConnectionFactory factory,
            JsonDriveReadTransport.Quota quota) {
        if(scopes==null||scopes.size()!=1||!scopes.contains(TrackerGrant.SCOPE)||token==null||guard==null||factory==null||quota==null)
            throw new IllegalArgumentException("Exact drive.file scope and guard required");
        this.token=token;this.guard=guard;this.factory=factory;this.quota=quota;
    }
    private static void require(boolean ok)throws IOException{if(!ok)throw new IOException("Disposable verification refused");}
    private static byte[] bytes(String s){return s.getBytes(StandardCharsets.UTF_8);}
    private static String hash(byte[] b)throws Exception{StringBuilder s=new StringBuilder();for(byte x:MessageDigest.getInstance("SHA-256").digest(b))s.append(String.format(Locale.ROOT,"%02x",x&255));return s.toString();}
    private static boolean strong(String e){return e!=null&&e.length()<=256&&e.matches("\"[!#-~]+\"");}
    // Flat provider response: reject duplicate/extra keys, escaping, coercion and trailing text.
    private static final Pattern FIELD=Pattern.compile("\\s*\"([A-Za-z]+)\"\\s*:\\s*(\"[A-Za-z0-9._/\\-]+\"|true|false)\\s*");
    private static Map<String,String> metadata(byte[] raw)throws IOException {
        String s=new String(raw,StandardCharsets.UTF_8).trim();require(s.startsWith("{")&&s.endsWith("}"));
        Map<String,String> m=new HashMap<>();int p=1;Matcher f=FIELD.matcher(s);
        while(p<s.length()-1){f.region(p,s.length()-1);require(f.lookingAt());require(m.put(f.group(1),f.group(2))==null);p=f.end();if(p==s.length()-1)break;require(s.charAt(p++)==','&&p<s.length()-1);}
        require(m.keySet().equals(new HashSet<>(Arrays.asList(FIELDS.split(",")))));return m;
    }
    private static String privateId(byte[] b,String name)throws IOException {
        Map<String,String> m=metadata(b);String id=m.get("id");require(id!=null&&id.startsWith("\"")&&id.endsWith("\""));id=id.substring(1,id.length()-1);
        require(TrackerTarget.isId(id)&&("\""+name+"\"").equals(m.get("name"))&&"\"application/json\"".equals(m.get("mimeType"))&&"true".equals(m.get("ownedByMe"))&&"false".equals(m.get("shared"))&&"false".equals(m.get("trashed")));return id;
    }
    private Response send(Receipt r,String url,String method,byte[] payload,String type,String match)throws IOException {
        require(r.requests<7);quota.check();guard.check();String auth=token.accessToken();
        require(auth!=null&&auth.length()<=16384&&auth.matches("[\\x21-\\x7E]+"));guard.check();r.requests++;
        HttpsURLConnection c=factory.open(new URL(url));
        try {
            c.setInstanceFollowRedirects(false);c.setUseCaches(false);c.setConnectTimeout(15000);c.setReadTimeout(30000);
            c.setRequestMethod(method);c.setRequestProperty("Authorization","Bearer "+auth);c.setRequestProperty("Accept","application/json");c.setRequestProperty("Accept-Encoding","identity");
            if(match!=null){require(strong(match));c.setRequestProperty("If-Match",match);}
            if(payload!=null){require(payload.length<=CAP&&type!=null);c.setDoOutput(true);c.setRequestProperty("Content-Type",type);c.setFixedLengthStreamingMode(payload.length);guard.check();try(OutputStream out=c.getOutputStream()){out.write(payload);}}else c.setDoOutput(false);
            guard.check();int code=c.getResponseCode();String retry=c.getHeaderField("Retry-After");
            if(code==429||code==500||code==502||code==503||code==504||retry!=null){quota.record(retry!=null&&retry.length()<=128?retry:null);throw new IOException("Drive retry window");}
            if(code<200||code>=300)return new Response(code,new byte[0],null);
            require(c.getContentEncoding()==null||"identity".equalsIgnoreCase(c.getContentEncoding()));
            ByteArrayOutputStream buf=new ByteArrayOutputStream();try(InputStream in=c.getInputStream()){byte[] block=new byte[1024];int n;while((n=in.read(block))!=-1){guard.check();require(n>0&&buf.size()+n<=CAP);buf.write(block,0,n);}}
            guard.check();return new Response(code,buf.toByteArray(),c.getHeaderField("ETag"));
        }finally{c.disconnect();}
    }
    synchronized Receipt run(boolean confirmed) {
        Receipt r=new Receipt();if(!confirmed||used)return r;used=true;
        String marker=UUID.randomUUID().toString(), name="BF-R249-DISPOSABLE-CAS-"+marker+".json", boundary="bf_"+UUID.randomUUID().toString();r.fixtureName=name;
        byte[] zero=bytes("{\"fixture\":\""+marker+"\",\"state\":0}"),one=bytes("{\"fixture\":\""+marker+"\",\"state\":1}"),two=bytes("{\"fixture\":\""+marker+"\",\"state\":2}");
        byte[] multipart=bytes("--"+boundary+"\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n{\"name\":\""+name+"\",\"mimeType\":\"application/json\"}\r\n--"+boundary+"\r\nContent-Type: application/json\r\n\r\n"+new String(zero,StandardCharsets.UTF_8)+"\r\n--"+boundary+"--\r\n");
        try {
            r.stage="CREATE";Response c=send(r,UPLOAD+"?uploadType=multipart&fields="+FIELDS,"POST",multipart,"multipart/related; boundary="+boundary,null);r.create=c.status;require(c.status==200||c.status==201);String id=privateId(c.body,name);r.fixtureId=id;
            r.stage="PRIVATE_METADATA";Response m=send(r,API+"/"+id+"?fields="+FIELDS,"GET",null,null,null);r.metadata=m.status;require(m.status==200&&id.equals(privateId(m.body,name)));
            String media=API+"/"+id+"?alt=media",target=UPLOAD+"/"+id+"?uploadType=media";
            r.stage="INITIAL";Response a=send(r,media,"GET",null,null,null);r.initial=a.status;require(a.status==200&&Arrays.equals(zero,a.body)&&strong(a.etag));
            r.stage="VALID_PATCH";Response v=send(r,target,"PATCH",one,"application/json",a.etag);r.valid=v.status;require(v.status==200||v.status==201);
            r.stage="UPDATED";Response b=send(r,media,"GET",null,null,null);r.updated=b.status;require(b.status==200&&Arrays.equals(one,b.body)&&strong(b.etag)&&!a.etag.equals(b.etag));
            r.stage="STALE_PATCH";Response s=send(r,target,"PATCH",two,"application/json",a.etag);r.stale=s.status;
            r.stage="FINAL";Response f=send(r,media,"GET",null,null,null);r.last=f.status;r.finalSha256=hash(f.body);require(s.status==412&&f.status==200&&Arrays.equals(one,f.body)&&b.etag.equals(f.etag));
            r.stage="PASS";r.passed=true;
        }catch(Exception refused){/* No retry, cleanup, token, provider exception or arbitrary target. */}
        return r;
    }
}
