package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.util.*;
import java.security.MessageDigest;

/** Rendered copy-link evidence only, never authoritative server identity/removal evidence.
 * All accepted windows are persisted and read back before the caller may scroll. */
public final class R50DomUnitSweep {
    public static final int MAX_COPIES=5000, MAX_WINDOWS=1000;
    /** Fixed codes are safe to display; no raw copy IDs, labels or exception messages. */
    public static final class Rejection extends IOException {
        public final String code;
        Rejection(String code){super(code);this.code=code;}
    }
    public interface Checkpoint { void saveAndVerify(byte[] bytes) throws IOException; }
    public static final class Copy {
        public final String id,label; public final long at;
        public Copy(String id,String route,String label,long at){
            if(id==null||!id.matches("[0-9]{1,32}")||!("/my-summoner/units/"+id).equals(route)||!PublicItemCatalog.label(label)||at<=0)throw new IllegalArgumentException("invalid copy evidence");
            this.id=id;this.label=label;this.at=at;
        }
    }
    public static final class Frame {
        public final int total,shown; public final double top,extent,viewport; public final boolean bottom; public final List<Copy> rows;
        public Frame(int total,int shown,double top,double extent,double viewport,boolean bottom,List<Copy> rows){
            if(total<1||total>MAX_COPIES||shown!=total||!Double.isFinite(top)||!Double.isFinite(extent)||!Double.isFinite(viewport)||viewport<48||extent<0||extent>10000000||top<0||top>extent+2||bottom!=(top>=extent-2)||rows==null||rows.isEmpty()||rows.size()>total)throw new IllegalArgumentException("invalid frame");
            this.total=total;this.shown=shown;this.top=top;this.extent=extent;this.viewport=viewport;this.bottom=bottom;
            Set<String> ids=new HashSet<>();for(Copy r:rows)if(r==null||!ids.add(r.id))throw new IllegalArgumentException("duplicate frame ID");
            this.rows=Collections.unmodifiableList(new ArrayList<>(rows));
        }
        public boolean sameRender(Frame o){
            if(o==null||total!=o.total||shown!=o.shown||Math.abs(top-o.top)>0.1||Math.abs(extent-o.extent)>0.1||Math.abs(viewport-o.viewport)>0.1||bottom!=o.bottom||rows.size()!=o.rows.size())return false;
            for(int i=0;i<rows.size();i++){Copy a=rows.get(i),b=o.rows.get(i);if(!a.id.equals(b.id)||!a.label.equals(b.label))return false;}return true;
        }
    }
    public static final class Saved {
        public final String capture; public final int expected,windows; public final boolean listComplete; public final List<Copy> copies;
        private Saved(String capture,int expected,int windows,boolean complete,Collection<Copy> rows){this.capture=capture;this.expected=expected;this.windows=windows;this.listComplete=complete;this.copies=Collections.unmodifiableList(new ArrayList<>(rows));}
    }
    private final String capture;private final Checkpoint disk; private final Map<String,Copy> copies=new TreeMap<>();
    private Frame last;private int windows;private boolean complete;
    public R50DomUnitSweep(String capture,Checkpoint disk){if(capture==null||!capture.matches("[0-9a-f-]{36}"))throw new IllegalArgumentException("capture");this.capture=capture;this.disk=Objects.requireNonNull(disk);}
    public synchronized Saved accept(Frame f,Frame confirmation)throws IOException{
        if(complete)throw new Rejection("SWEEP_CLOSED");
        if(windows>=MAX_WINDOWS)throw new Rejection("WINDOW_LIMIT");
        if(f==null||!f.sameRender(confirmation))throw new Rejection("UNSTABLE_WINDOW");
        if(last==null&&f.top>2)throw new Rejection("NOT_AT_TOP");
        if(last!=null){
            if(f.total!=last.total)throw new Rejection("COUNT_CHANGED");
            // Virtualized row measurements can legitimately change extent. A settled,
            // monotonic bounded move and actual shared copy evidence remain mandatory.
            if(f.top<last.top||f.top-last.top>Math.floor(last.viewport*.75)+2)throw new Rejection("SCROLL_GEOMETRY_CHANGED");
            if(f.top<=last.top+0.1)throw new Rejection("SCROLL_STALLED");
            Set<String> previous=new HashSet<>();for(Copy c:last.rows)previous.add(c.id);
            if(f.rows.stream().noneMatch(c->previous.contains(c.id)))throw new Rejection("WINDOW_OVERLAP_MISSING");
        }
        Map<String,Copy> staged=new TreeMap<>(copies);
        for(Copy c:confirmation.rows){Copy old=staged.get(c.id);if(old!=null&&!old.label.equals(c.label))throw new Rejection("COPY_LABEL_CHANGED");if(old==null)staged.put(c.id,c);}
        if(staged.size()>f.total)throw new Rejection("COUNT_EXCEEDED");
        boolean done=f.bottom&&staged.size()==f.total;
        Saved s=new Saved(capture,f.total,windows+1,done,staged.values());
        // Caller must not advance on storage failure. Previous in-memory state remains intact.
        try{disk.saveAndVerify(encode(s));}catch(IOException|RuntimeException e){throw new Rejection("CHECKPOINT_WRITE_OR_READBACK_FAILED");}copies.clear();copies.putAll(staged);last=confirmation;windows++;complete=done;return s;
    }
    public synchronized int count(){return copies.size();}
    public static byte[] encode(Saved s)throws IOException{
        ByteArrayOutputStream b=new ByteArrayOutputStream();DataOutputStream out=new DataOutputStream(b);
        out.writeInt(0x42464431);out.writeUTF(s.capture);out.writeInt(s.expected);out.writeInt(s.windows);out.writeBoolean(s.listComplete);out.writeInt(s.copies.size());
        for(Copy c:s.copies){out.writeUTF(c.id);out.writeUTF(c.label);out.writeLong(c.at);}out.flush();out.write(EvidenceStore.hash(b.toByteArray()));out.flush();return b.toByteArray();
    }
    public static Saved decode(byte[] bytes)throws IOException{
        if(bytes==null||bytes.length<60||bytes.length>8*1024*1024)throw new IOException("checkpoint size");
        byte[] body=Arrays.copyOf(bytes,bytes.length-32);if(!MessageDigest.isEqual(EvidenceStore.hash(body),Arrays.copyOfRange(bytes,body.length,bytes.length)))throw new IOException("checkpoint hash");
        try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(body))){
            if(in.readInt()!=0x42464431)throw new IOException("checkpoint version");String capture=in.readUTF();int expected=in.readInt(),windows=in.readInt();boolean complete=in.readBoolean();int n=in.readInt();
            if(!capture.matches("[0-9a-f-]{36}")||expected<1||expected>MAX_COPIES||windows<1||windows>MAX_WINDOWS||n<1||n>expected||complete&&n!=expected)throw new IOException("checkpoint shape");
            List<Copy> rows=new ArrayList<>();Set<String> ids=new HashSet<>();for(int i=0;i<n;i++){String id=in.readUTF();Copy c=new Copy(id,"/my-summoner/units/"+id,in.readUTF(),in.readLong());if(!ids.add(id))throw new IOException("duplicate copy");rows.add(c);}if(in.available()!=0)throw new IOException("trailing checkpoint data");return new Saved(capture,expected,windows,complete,rows);
        }catch(IllegalArgumentException e){throw new IOException("checkpoint evidence",e);}
    }
}
