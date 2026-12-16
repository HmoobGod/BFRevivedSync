package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import java.util.*;
import java.util.regex.*;
import javax.net.ssl.HttpsURLConnection;

/** Synthetic HTTP state machine, no Google network or credentials. */
public final class JsonDisposableCasTest {
    static final String ID="synthetic-cas-fixture-001";
    static final String TOKEN="fixture-token";
    static int passed;
    static void check(boolean ok){if(!ok)throw new AssertionError("fixture assertion");}
    static void pass(String s){passed++;System.out.println("PASS "+s);}
    static byte[] bytes(String s){return s.getBytes(StandardCharsets.UTF_8);}
    static final class Server {
        final String fault; int opens,patches,closed,quotaRecords,guardChecks; String name,marker,tag="\"v0\"";byte[] data;
        Server(String fault){this.fault=fault;}
        byte[] metadata(){return bytes("{ \"name\": \""+name+"\", \"id\":\""+ID+"\",\"mimeType\":\"application/json\",\"ownedByMe\":"+(!fault.equals("not-owner"))+",\"shared\":"+fault.equals("shared")+",\"trashed\":false"+(fault.equals("duplicate")?",\"shared\":false":"")+" }");}
        JsonDisposableCas make(){return new JsonDisposableCas(Collections.singleton(TrackerGrant.SCOPE),()->fault.equals("token")?"bad\r\nsecret":TOKEN,()->{if(++guardChecks>=4&&fault.equals("cancel"))throw new IOException();},url->{opens++;return new Mock(url,this);},new JsonDriveReadTransport.Quota(){public void check()throws IOException{if(fault.equals("cooldown"))throw new IOException();}public void record(String retry){quotaRecords++;}});}
    }
    static final class Mock extends HttpsURLConnection {
        final Server s; final ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] body;String etag,method;int status;
        Mock(URL u,Server s){super(u);this.s=s;}
        @Override public void setRequestMethod(String m){method=m;}
        @Override public OutputStream getOutputStream(){return out;}
        @Override public int getResponseCode(){
            check(!getInstanceFollowRedirects()&&!getUseCaches());check(("Bearer "+TOKEN).equals(getRequestProperty("Authorization")));check("identity".equals(getRequestProperty("Accept-Encoding")));
            String url=getURL().toString();int n=s.opens;status=200;
            if(n==1){check("POST".equals(method)&&getDoOutput()&&url.equals(JsonDisposableCas.UPLOAD+"?uploadType=multipart&fields="+JsonDisposableCas.FIELDS)&&getRequestProperty("If-Match")==null);String raw=new String(out.toByteArray(),StandardCharsets.UTF_8);Matcher m=Pattern.compile("BF-R249-DISPOSABLE-CAS-([0-9a-f-]{36})\\.json").matcher(raw);check(m.find());s.name=m.group();s.marker=m.group(1);s.data=bytes("{\"fixture\":\""+s.marker+"\",\"state\":0}");check(raw.contains(new String(s.data,StandardCharsets.UTF_8)));body=s.metadata();if(s.fault.equals("redirect"))status=302;if(s.fault.equals("rate"))status=429;if(s.fault.equals("bad-id"))body=bytes(new String(body,StandardCharsets.UTF_8).replace(ID,"../../target"));}
            else if(n==2){check("GET".equals(method)&&!getDoOutput()&&url.equals(JsonDisposableCas.API+"/"+ID+"?fields="+JsonDisposableCas.FIELDS));body=s.metadata();if(s.fault.equals("wrong-id"))body=bytes(new String(body,StandardCharsets.UTF_8).replace(ID,"synthetic-cas-fixture-999"));}
            else if(n==3||n==5||n==7){check("GET".equals(method)&&!getDoOutput()&&url.equals(JsonDisposableCas.API+"/"+ID+"?alt=media")&&getRequestProperty("If-Match")==null);body=s.data;etag=s.tag;if(n==3&&s.fault.equals("missing-etag"))etag=null;if(n==3&&s.fault.equals("weak-etag"))etag="W/\"v0\"";if(n==3&&s.fault.equals("bad-etag"))etag="*";if(n==3&&s.fault.equals("wrong-bytes"))body=bytes("{}");if(n==3&&s.fault.equals("oversize"))body=new byte[16385];if(n==5&&s.fault.equals("same-etag"))etag="\"v0\"";if(n==7&&s.fault.equals("bad-final"))body=bytes("{}");if(n==7&&s.fault.equals("final-etag"))etag="\"v2\"";}
            else {check("PATCH".equals(method)&&getDoOutput()&&url.equals(JsonDisposableCas.UPLOAD+"/"+ID+"?uploadType=media"));check("\"v0\"".equals(getRequestProperty("If-Match")));s.patches++;byte[] expected=bytes("{\"fixture\":\""+s.marker+"\",\"state\":"+(n==4?1:2)+"}");check(Arrays.equals(expected,out.toByteArray()));body=bytes("{}");if(n==4){if(s.fault.equals("valid-rejected"))status=412;else{s.data=expected;s.tag="\"v1\"";}}else{status=412;if(s.fault.equals("stale-accepted")){status=200;s.data=expected;s.tag="\"v2\"";}if(s.fault.equals("wrong-status"))status=409;}}
            return status;
        }
        @Override public String getHeaderField(String key){if("ETag".equalsIgnoreCase(key))return etag;if("Retry-After".equalsIgnoreCase(key)&&status==429)return "60";return null;}
        @Override public InputStream getInputStream(){return new ByteArrayInputStream(body);}
        public void disconnect(){s.closed++;}public void connect(){}public boolean usingProxy(){return false;}public String getCipherSuite(){return "synthetic";}public Certificate[] getLocalCertificates(){return null;}public Certificate[] getServerCertificates(){return null;}
    }
    static void refused(String fault,int opens,int patches){Server s=new Server(fault);JsonDisposableCas.Receipt r=s.make().run(true);check(!r.passed&&s.opens==opens&&s.patches==patches&&s.closed==opens);pass(fault+" refused");}
    public static void main(String[] args){
        Server s=new Server("");JsonDisposableCas probe=s.make();check(!probe.run(false).passed&&s.opens==0);pass("explicit confirmation");JsonDisposableCas.Receipt r=probe.run(true);check(r.passed&&r.stale==412&&r.requests==7&&s.patches==2&&s.closed==7&&r.finalSha256.matches("[a-f0-9]{64}"));pass("seven requests, actual header assertions and final parity");check(!probe.run(true).passed&&s.opens==7);pass("one-shot instance");
        refused("shared",1,0);refused("not-owner",1,0);refused("duplicate",1,0);refused("bad-id",1,0);refused("wrong-id",2,0);refused("redirect",1,0);refused("missing-etag",3,0);refused("weak-etag",3,0);refused("bad-etag",3,0);refused("wrong-bytes",3,0);refused("oversize",3,0);refused("valid-rejected",4,1);refused("same-etag",5,1);refused("stale-accepted",7,2);refused("wrong-status",7,2);refused("bad-final",7,2);refused("final-etag",7,2);refused("token",0,0);refused("cooldown",0,0);refused("cancel",1,0);
        Server q=new Server("rate");JsonDisposableCas.Receipt qr=q.make().run(true);check(!qr.passed&&q.opens==1&&q.quotaRecords==1&&q.patches==0);pass("rate limit recorded and stopped");
        try{new JsonDisposableCas(Arrays.asList(TrackerGrant.SCOPE,"extra"),()->TOKEN,()->{},u->null,new JsonDriveReadTransport.Quota(){public void check(){}public void record(String r){}});throw new AssertionError();}catch(IllegalArgumentException expected){pass("scope expansion refused");}
        System.out.println("TOTAL "+passed+" PASS");
    }
}
