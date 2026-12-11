package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;

/** Durable binding for the private segmented publication lifecycle. The plan
 * file is immutable and every recovered byte is checked against its fingerprint. */
final class AiSegmentedIntent {
    static final int LIMIT=512;
    final String tracker,scope,source,fingerprint;
    final long sourceRevision,baseRevision;
    AiSegmentedIntent(String tracker,String scope,String source,String fingerprint,long sourceRevision,long baseRevision)throws IOException{
        require(tracker!=null&&TrackerTarget.isId(tracker)&&scope!=null&&R74BulkDelta.validScope(scope)&&validHash(source)&&validHash(fingerprint)&&sourceRevision>0&&baseRevision>=sourceRevision,"segmented intent binding");
        this.tracker=tracker;this.scope=scope;this.source=source;this.fingerprint=fingerprint;this.sourceRevision=sourceRevision;this.baseRevision=baseRevision;
    }
    byte[] encode()throws IOException{
        String body=String.join("\n","bf-ai-segmented-intent-v1",tracker,scope,source,fingerprint,Long.toString(sourceRevision),Long.toString(baseRevision));
        byte[] result=(digest(body.getBytes(StandardCharsets.US_ASCII))+"\n"+body).getBytes(StandardCharsets.US_ASCII);
        require(result.length<=LIMIT,"segmented intent size");return result;
    }
    static AiSegmentedIntent decode(byte[] bytes)throws IOException{
        require(bytes!=null&&bytes.length<=LIMIT,"segmented intent size");String value=new String(bytes,StandardCharsets.US_ASCII);String[] a=value.split("\n",-1);
        require(a.length==8&&"bf-ai-segmented-intent-v1".equals(a[1])&&validHash(a[0])&&digest(value.substring(65).getBytes(StandardCharsets.US_ASCII)).equals(a[0]),"segmented intent checksum");
        try{AiSegmentedIntent result=new AiSegmentedIntent(a[2],a[3],a[4],a[5],Long.parseLong(a[6]),Long.parseLong(a[7]));require(java.util.Arrays.equals(bytes,result.encode()),"noncanonical segmented intent");return result;}
        catch(NumberFormatException e){throw new IOException("segmented intent revision",e);}
    }
    void bind(String tracker,String scope,byte[] checkpoint)throws IOException{
        require(this.tracker.equals(tracker)&&this.scope.equals(scope)&&checkpoint!=null&&source.equals(digest(checkpoint)),"segmented pending source or account changed");
    }
    AiStagedPublisher.Progress initial(){return new AiStagedPublisher.Progress(fingerprint,0,baseRevision,false);}
    void bindPlan(AiCompactPublication.Plan plan)throws IOException{
        require(fingerprint.equals(plan.fingerprint)&&baseRevision==plan.base.revision&&source.equals(plan.base.source)&&AiSegmentedBundle.LIVE_VERSION.equals(plan.candidate.get("schema"))&&sourceRevision==((Number)plan.candidate.get("source_revision")).longValue(),"segmented pending plan changed");
    }
}
