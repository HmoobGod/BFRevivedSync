package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import javax.net.ssl.HttpsURLConnection;

/** Isolated read-only candidate for historical JSON. Not connected to Sync All.
 * A caller must independently pin and verify the manifest, and obtain approval
 * for the exact files. A declared scope is not proof of an OAuth grant.
 */
public final class JsonDriveReadTransport {
    public static final int MAX_OBJECT_BYTES = 512 * 1024;
    public static final long MAX_READ_BYTES = 64L * 1024 * 1024;
    public static final int MAX_REQUESTS = 8192;
    public interface Token { String accessToken() throws IOException; }
    public interface Guard { void check() throws IOException; }
    interface ConnectionFactory { HttpsURLConnection open(URL url) throws IOException; }
    public static final class Descriptor {
        public final String fileId, sha256;
        public final int bytes;
        public Descriptor(String fileId, String sha256, int bytes) {
            if (!TrackerTarget.isId(fileId) || sha256 == null || !sha256.matches("[0-9a-f]{64}") || bytes <= 0 || bytes > MAX_OBJECT_BYTES)
                throw new IllegalArgumentException("Invalid JSON descriptor");
            this.fileId = fileId; this.sha256 = sha256; this.bytes = bytes;
        }
    }
    public static final class HttpFailure extends IOException {
        public final int status;
        public final boolean retryAfterPresent;
        HttpFailure(int status, boolean retryAfterPresent) {
            super("Drive read refused (HTTP " + status + ")");
            this.status = status; this.retryAfterPresent = retryAfterPresent;
        }
    }
    private final Map<String,Descriptor> files = new HashMap<>();
    private final Token token;
    private final Guard guard;
    private final ConnectionFactory connections;
    private final int requestBudget;
    private final long byteBudget;
    interface Quota {
        void check() throws IOException;
        void record(String retryAfter) throws IOException;
    }
    static Quota adapt(SheetsRateLimit.Window w) {
        if(w==null)throw new IllegalArgumentException("Quota required");
        return new Quota(){public void check()throws IOException{w.check();}public void record(String retry){w.record(retry);}};
    }
    private final Quota quota;
    private static final long START_NANOS = System.nanoTime();
    // Shared by default sessions in this process; reopening does not clear backoff.
    static final SheetsRateLimit.Window QUOTA = new SheetsRateLimit.Window(
        () -> Math.max(0L, (System.nanoTime()-START_NANOS)/1000000L), System::currentTimeMillis);
    private int requests;
    private long reservedBytes;
    // The session is deliberately stopped after any HTTP/transport failure.
    // A caller must handle Retry-After, reauthorization or retry policy before a new session.
    private boolean stopped;

    public JsonDriveReadTransport(Collection<String> scopes, Collection<Descriptor> approvedFiles, Token token, Guard guard) {
        this(scopes, approvedFiles, token, guard, url -> (HttpsURLConnection)url.openConnection(), MAX_REQUESTS, MAX_READ_BYTES);
    }
    JsonDriveReadTransport(Collection<String> scopes, Collection<Descriptor> approvedFiles, Token token, Guard guard,
                           ConnectionFactory connections, int requestBudget, long byteBudget) {
        this(scopes,approvedFiles,token,guard,connections,requestBudget,byteBudget,QUOTA);
    }
    JsonDriveReadTransport(Collection<String> scopes, Collection<Descriptor> approvedFiles, Token token, Guard guard,
                           ConnectionFactory connections, int requestBudget, long byteBudget, SheetsRateLimit.Window quota) {
        this(scopes,approvedFiles,token,guard,connections,requestBudget,byteBudget,adapt(quota));
    }
    JsonDriveReadTransport(Collection<String> scopes, Collection<Descriptor> approvedFiles, Token token, Guard guard,
                           ConnectionFactory connections, int requestBudget, long byteBudget, Quota quota) {
        if (quota == null || scopes == null || scopes.size() != 1 || !scopes.contains(TrackerGrant.SCOPE)
            || approvedFiles == null || approvedFiles.isEmpty() || approvedFiles.size() > 4097
            || token == null || guard == null || connections == null || requestBudget <= 0 || requestBudget > MAX_REQUESTS
            || byteBudget <= 0 || byteBudget > MAX_READ_BYTES) throw new IllegalArgumentException("Explicit restricted JSON read session required");
        for (Descriptor d : approvedFiles) {
            if (d == null || files.put(d.fileId,d) != null) throw new IllegalArgumentException("Duplicate or missing approved file");
        }
        this.token=token; this.guard=guard; this.connections=connections;
        this.requestBudget=requestBudget; this.byteBudget=byteBudget; this.quota=quota;
    }
    public synchronized int requests() { return requests; }
    public synchronized long reservedBytes() { return reservedBytes; }
    public synchronized byte[] read(String fileId) throws IOException {
        Descriptor d=files.get(fileId);
        if (d==null || stopped) throw new IOException("JSON read not approved or session stopped");
        if (requests>=requestBudget || d.bytes>byteBudget-reservedBytes) throw new IOException("JSON read budget exhausted");
        // Check before obtaining a token or reserving any budget. No implicit retry.
        quota.check();
        guard.check();
        // Reserve before network I/O: repeated failures must not bypass the limits.
        requests++; reservedBytes+=d.bytes;
        HttpsURLConnection c=null;
        try {
            String auth=token.accessToken();
            if (auth==null || auth.isEmpty() || auth.length()>16384 || !auth.matches("[\\x21-\\x7E]+")) throw new IOException("Google authorization required");
            guard.check();
            c=connections.open(new URL("https://www.googleapis.com/drive/v3/files/"+d.fileId+"?alt=media"));
            c.setInstanceFollowRedirects(false); c.setUseCaches(false); c.setConnectTimeout(15000); c.setReadTimeout(30000);
            c.setRequestMethod("GET"); c.setDoOutput(false);
            c.setRequestProperty("Authorization","Bearer "+auth);
            c.setRequestProperty("Accept","application/json"); c.setRequestProperty("Accept-Encoding","identity");
            int code=c.getResponseCode();
            if (code!=200) {
                String retry=c.getHeaderField("Retry-After");
                if (code==429 || code==500 || code==502 || code==503 || code==504 || retry!=null) {
                    // Bound untrusted header work and default to a pause if malformed.
                    quota.record(retry!=null && retry.length()<=128 ? retry : null);
                }
                throw new HttpFailure(code,retry!=null);
            }
            String encoding=c.getContentEncoding();
            if (encoding!=null && !encoding.equalsIgnoreCase("identity")) throw new IOException("Unexpected Drive encoding");
            String length=c.getHeaderField("Content-Length");
            if (length!=null && !length.equals(Integer.toString(d.bytes))) throw new IOException("Unexpected Drive length");
            byte[] data=new byte[d.bytes];
            try (InputStream in=c.getInputStream()) {
                int offset=0;
                while (offset<data.length) {
                    guard.check(); int n=in.read(data,offset,data.length-offset);
                    if(n<=0)throw new IOException("Incomplete Drive object");
                    offset+=n;
                }
                guard.check(); if(in.read()!=-1)throw new IOException("Oversized Drive object");
            }
            if(!MessageDigest.isEqual(digest(data), hexBytes(d.sha256)))throw new IOException("Drive object digest mismatch");
            guard.check(); return data;
        } catch (HttpFailure e) { stopped=true; throw e; }
        catch (IOException | RuntimeException e) {
            stopped=true;
            // Do not expose arbitrary provider exception text, request URLs or credentials.
            throw new IOException("JSON Drive read stopped; verify grant, content and retry policy");
        } finally { if(c!=null)c.disconnect(); }
    }
    private static byte[] digest(byte[] data) {
        try { return MessageDigest.getInstance("SHA-256").digest(data); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException("SHA-256 unavailable"); }
    }
    private static byte[] hexBytes(String hex) {
        byte[] result=new byte[32]; for(int i=0;i<result.length;i++)result[i]=(byte)Integer.parseInt(hex.substring(i*2,i*2+2),16); return result;
    }
}
