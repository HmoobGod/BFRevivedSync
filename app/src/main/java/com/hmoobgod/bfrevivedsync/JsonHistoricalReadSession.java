package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;

/** Explicitly authorized historical mirror read. Never a live account or writable session. */
public final class JsonHistoricalReadSession {
    final JsonHistoricalManifest manifest;
    private final JsonDriveReadTransport transport;
    private final int rootBytes;
    private JsonHistoricalReadSession(JsonHistoricalManifest manifest,JsonDriveReadTransport transport,int rootBytes){this.manifest=manifest;this.transport=transport;this.rootBytes=rootBytes;}
    /** Approval IDs and trusted pins must come from independent, authorized caller evidence. */
    public static JsonHistoricalReadSession open(Collection<String> scopes,Set<String> approved,JsonDriveReadTransport.Descriptor root,String innerSha,long revision,Map<String,String> trusted,JsonDriveReadTransport.Token token,JsonDriveReadTransport.Guard guard)throws IOException{
        return open(scopes,approved,root,innerSha,revision,trusted,token,guard,url->(HttpsURLConnection)url.openConnection(),JsonDriveReadTransport.QUOTA,8192,64L*1024*1024);
    }
    static JsonHistoricalReadSession open(Collection<String> scopes,Set<String> approved,JsonDriveReadTransport.Descriptor root,String innerSha,long revision,Map<String,String> trusted,JsonDriveReadTransport.Token token,JsonDriveReadTransport.Guard guard,JsonDriveReadTransport.ConnectionFactory connections,SheetsRateLimit.Window quota,int requests,long bytes)throws IOException{
        return open(scopes,approved,root,innerSha,revision,trusted,token,guard,connections,JsonDriveReadTransport.adapt(quota),requests,bytes);
    }
    static JsonHistoricalReadSession open(Collection<String> scopes,Set<String> approved,JsonDriveReadTransport.Descriptor root,String innerSha,long revision,Map<String,String> trusted,JsonDriveReadTransport.Token token,JsonDriveReadTransport.Guard guard,JsonDriveReadTransport.ConnectionFactory connections,JsonDriveReadTransport.Quota quota,int requests,long bytes)throws IOException{
        if(root==null||approved==null||approved.size()>4097||!approved.contains(root.fileId)||requests<2||requests>8192||bytes<=root.bytes||bytes>64L*1024*1024)throw new IOException("historical read approval/budget");
        Set<String> pins=new HashSet<>(approved);for(String id:pins)if(!TrackerTarget.isId(id))throw new IOException("invalid approved ID");
        if(trusted==null)throw new IOException("independent table pins required");Map<String,String> tables=new HashMap<>(trusted);
        JsonDriveReadTransport first=new JsonDriveReadTransport(scopes,Collections.singleton(root),token,guard,connections,1,root.bytes,quota);
        byte[] raw=first.read(root.fileId);
        JsonHistoricalManifest manifest=JsonHistoricalManifest.decode(raw,root.sha256,innerSha,revision,tables,pins,root.fileId);
        JsonDriveReadTransport rest=new JsonDriveReadTransport(scopes,manifest.mapped.values(),token,guard,connections,requests-1,bytes-root.bytes,quota);
        return new JsonHistoricalReadSession(manifest,rest,root.bytes);
    }
    public JsonHistoricalQuery.Result findExactAsciiName(String name)throws IOException{return JsonHistoricalQuery.find(this,name);}
    public long historicalRevision(){return manifest.revision;}
    public boolean freshnessVerified(){return false;}
    public int requests(){return 1+transport.requests();}
    public long reservedBytes(){return rootBytes+transport.reservedBytes();}
    public Set<String> availableObjects(){return manifest.mapped.keySet();}
    /** Missing mapping is unknown/unavailable, never evidence of absent account data. */
    public byte[] readObject(String contentAddress)throws IOException{
        JsonDriveReadTransport.Descriptor d=manifest.mapped.get(contentAddress);
        if(d==null)throw new IOException("Object unavailable in partial historical mirror");
        return transport.read(d.fileId);
    }
}
