package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;

/** Host-Java regression test. Synthetic in-memory HTTP fixtures only. */
public final class JsonDriveReadTransportTest {
    static final String ID="synthetic-file-id-00001", OTHER="synthetic-file-id-00002";
    static final byte[] PAYLOAD="[\"fixture 水\"]".getBytes(StandardCharsets.UTF_8);
    static int passed;
    interface Checked { void run() throws Exception; }
    static void check(boolean b){if(!b)throw new AssertionError();}
    static void reject(Checked r)throws Exception{try{r.run();throw new AssertionError("accepted invalid input");}catch(IOException|IllegalArgumentException expected){}}
    static String hash(byte[] b)throws Exception{StringBuilder s=new StringBuilder();for(byte x:MessageDigest.getInstance("SHA-256").digest(b))s.append(String.format(Locale.ROOT,"%02x",x&255));return s.toString();}
    static void pass(String name){passed++;System.out.println("PASS "+name);}
    static final class Mock extends HttpsURLConnection {
        byte[] bytes=PAYLOAD; int status=200; String encoding,length,retry;boolean closed,streamClosed;
        Mock(URL url){super(url);}
        public int getResponseCode(){check("GET".equals(getRequestMethod())&&!getInstanceFollowRedirects()&&!getDoOutput()&&!getUseCaches());check("Bearer fixture-token".equals(getRequestProperty("Authorization")));return status;}
        public String getHeaderField(String name){return "Content-Length".equals(name)?length:"Retry-After".equals(name)?retry:null;}
        public String getContentEncoding(){return encoding;}
        public InputStream getInputStream(){check(status==200);return new ByteArrayInputStream(bytes){public void close(){streamClosed=true;}};}
        public void disconnect(){closed=true;}public boolean usingProxy(){return false;}public void connect(){}public String getCipherSuite(){return "fixture";}
        public Certificate[] getLocalCertificates(){return null;}public Certificate[] getServerCertificates(){return null;}
    }
    static final class Harness {
        int opens; Mock last; int status=200;byte[] bytes=PAYLOAD;String encoding,length,retry,token="fixture-token";int guards;int cancelAt=Integer.MAX_VALUE;
        JsonDriveReadTransport session(int requests,long budget)throws Exception {
            return new JsonDriveReadTransport(Collections.singletonList(TrackerGrant.SCOPE),Collections.singletonList(new JsonDriveReadTransport.Descriptor(ID,hash(PAYLOAD),PAYLOAD.length)),()->token,()->{if(++guards>=cancelAt)throw new IOException("cancelled");},url->{check(url.toString().equals("https://www.googleapis.com/drive/v3/files/"+ID+"?alt=media"));opens++;last=new Mock(url);last.bytes=bytes;last.status=status;last.encoding=encoding;last.length=length;last.retry=retry;return last;},requests,budget,new SheetsRateLimit.Window(()->0L,()->0L));
        }
    }
    public static void main(String[] args)throws Exception {
        Harness h=new Harness();JsonDriveReadTransport t=h.session(2,2L*PAYLOAD.length);check(Arrays.equals(t.read(ID),PAYLOAD)&&h.last.closed&&h.last.streamClosed);pass("exact GET and resource close");
        reject(()->t.read(OTHER));check(h.opens==1);pass("unapproved ID");
        check(Arrays.equals(t.read(ID),PAYLOAD));reject(()->t.read(ID));check(h.opens==2&&t.reservedBytes()==2L*PAYLOAD.length);pass("request budget");
        Harness hb=new Harness();JsonDriveReadTransport tb=hb.session(2,PAYLOAD.length-1);reject(()->tb.read(ID));check(hb.opens==0);pass("byte budget");
        for(int code:new int[]{301,302,401,403,404,429,500,503,206}) {
            Harness x=new Harness();x.status=code;x.retry="60";JsonDriveReadTransport s=x.session(3,3L*PAYLOAD.length);
            try{s.read(ID);throw new AssertionError();}catch(JsonDriveReadTransport.HttpFailure e){check(e.status==code&&e.retryAfterPresent);}
            reject(()->s.read(ID));check(x.opens==1&&x.last.closed);pass("HTTP "+code+" fail closed");
        }
        for(int mode=0;mode<5;mode++) {
            Harness x=new Harness();if(mode==0)x.bytes=Arrays.copyOf(PAYLOAD,PAYLOAD.length-1);if(mode==1)x.bytes=Arrays.copyOf(PAYLOAD,PAYLOAD.length+1);if(mode==2){x.bytes=PAYLOAD.clone();x.bytes[0]='!';}if(mode==3)x.length="0";if(mode==4)x.encoding="gzip";
            JsonDriveReadTransport s=x.session(3,3L*PAYLOAD.length);reject(()->s.read(ID));reject(()->s.read(ID));check(x.opens==1&&x.last.closed);pass("bad response "+mode);
        }
        Harness c=new Harness();c.cancelAt=3;JsonDriveReadTransport ct=c.session(2,2L*PAYLOAD.length);reject(()->ct.read(ID));check(c.last.closed);pass("cancel during body");
        Harness bad=new Harness();bad.token="bad\r\nsecret";JsonDriveReadTransport bt=bad.session(2,2L*PAYLOAD.length);reject(()->bt.read(ID));check(bad.opens==0);pass("token header injection");
        reject(()->new JsonDriveReadTransport.Descriptor("https://other.example/",hash(PAYLOAD),PAYLOAD.length));pass("URL injection refused");
        reject(()->new JsonDriveReadTransport.Descriptor(ID,hash(PAYLOAD),524289));pass("oversized descriptor");
        JsonDriveReadTransport.Descriptor d=new JsonDriveReadTransport.Descriptor(ID,hash(PAYLOAD),PAYLOAD.length);
        reject(()->new JsonDriveReadTransport(Arrays.asList(TrackerGrant.SCOPE,"extra"),Collections.singletonList(d),()->"fixture",()->{}));pass("scope expansion refused");
        reject(()->new JsonDriveReadTransport(Collections.singletonList(TrackerGrant.SCOPE),Arrays.asList(d,d),()->"fixture",()->{}));pass("duplicate descriptor refused");
        System.out.println("TOTAL "+passed+" PASS");
    }
}
