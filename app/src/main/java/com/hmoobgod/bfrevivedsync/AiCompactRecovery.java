package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;
import static com.hmoobgod.bfrevivedsync.AiCompactBundle.*;
import static com.hmoobgod.bfrevivedsync.AiCompactDetails.Rows;

/** Private, bounded, restartable compact publication input. No credentials or Java
 * object deserialization. Store in the same no-backup directory as the durable
 * journal: its subsequent directory fsync seals both names before remote writes.
 * An orphan file without matching journal cannot authorize a recovered mutation.
 * Exclusive caller required; never replace an outstanding plan. */
final class AiCompactRecovery {
    private static final int MAGIC=0x42464333, MAX_GRIDS=2000, MAX_NODES=20000;
    private static final long LIMIT=64L*1024*1024;
    private static void string(DataOutput out,String s)throws IOException{
        require(literal(s),"recovery literal");byte[] b=s.getBytes(StandardCharsets.UTF_8);require(b.length<=80000,"recovery string length");out.writeInt(b.length);out.write(b);
    }
    private static String string(DataInput in)throws IOException{
        int n=in.readInt();require(n>=0&&n<=80000,"recovery string length");byte[] b=new byte[n];in.readFully(b);String s=new String(b,StandardCharsets.UTF_8);require(literal(s)&&Arrays.equals(b,s.getBytes(StandardCharsets.UTF_8)),"recovery UTF8");return s;
    }
    private static void grid(DataOutput out,Grid g)throws IOException{out.writeInt(g.id);out.writeInt(g.rows);out.writeInt(g.cols);string(out,g.owner);}
    private static Grid grid(DataInput in)throws IOException{return new Grid(in.readInt(),in.readInt(),in.readInt(),string(in));}
    private static void value(DataOutput out,Object v,int depth,int[] budget)throws IOException{
        require(depth<=16&&--budget[0]>=0,"recovery manifest budget");
        if(v instanceof String){out.writeByte(1);string(out,(String)v);}
        else if(v instanceof Integer||v instanceof Long){out.writeByte(2);out.writeLong(((Number)v).longValue());}
        else if(v instanceof List){List<?> a=(List<?>)v;require(a.size()<=budget[0],"recovery array budget");out.writeByte(3);out.writeInt(a.size());for(Object x:a)value(out,x,depth+1,budget);}
        else if(v instanceof Map){Map<?,?> m=(Map<?,?>)v;require(m.size()<=budget[0],"recovery object budget");out.writeByte(4);out.writeInt(m.size());for(Map.Entry<?,?> e:m.entrySet()){require(e.getKey() instanceof String,"recovery key");string(out,(String)e.getKey());value(out,e.getValue(),depth+1,budget);}}
        else if(v instanceof Boolean){out.writeByte((Boolean)v?5:6);}
        else throw new IOException("recovery manifest type");
    }
    private static Object value(DataInput in,int depth,int[] budget)throws IOException{
        require(depth<=16&&--budget[0]>=0,"recovery manifest budget");int tag=in.readUnsignedByte();
        if(tag==1)return string(in);if(tag==2)return in.readLong();if(tag==5||tag==6)return tag==5;
        require(tag==3||tag==4,"recovery manifest tag");int n=in.readInt();require(n>=0&&n<=budget[0],"recovery container size");
        if(tag==3){List<Object>a=new ArrayList<>();for(int i=0;i<n;i++)a.add(value(in,depth+1,budget));return a;}
        Map<String,Object> m=new TreeMap<>();for(int i=0;i<n;i++){String k=string(in);require(!m.containsKey(k),"recovery duplicate key");m.put(k,value(in,depth+1,budget));}return m;
    }
    static void save(File file,AiCompactPublication.Plan plan)throws IOException{
        require(file!=null&&plan!=null&&!file.exists(),"outstanding recovery plan");File dir=file.getAbsoluteFile().getParentFile();require(dir.isDirectory(),"private recovery directory");
        require(plan.base.grids.size()<=MAX_GRIDS&&plan.additions.size()<=MAX_GRIDS&&plan.pointer.equals(new String(encode(plan.candidate),StandardCharsets.UTF_8)),"recovery grid count or candidate changed");File tmp=File.createTempFile(".compact-plan-",".tmp",dir);boolean installed=false;
        try{
            try(FileOutputStream raw=new FileOutputStream(tmp);DataOutputStream out=new DataOutputStream(new BufferedOutputStream(raw))){
                out.writeInt(MAGIC);string(out,plan.fingerprint);out.writeLong(plan.priorRevision);string(out,plan.base.pointer);string(out,plan.base.source);out.writeLong(plan.base.revision);
                out.writeInt(plan.base.grids.size());for(Grid g:plan.base.grids.values())grid(out,g);ByteArrayOutputStream manifest=new ByteArrayOutputStream();try(DataOutputStream m=new DataOutputStream(manifest)){value(m,plan.candidate,0,new int[]{MAX_NODES});}require(manifest.size()<=128*1024,"recovery manifest bytes");out.writeInt(manifest.size());manifest.writeTo(out);out.writeInt(plan.additions.size());
                long bytes=0;int index=1;for(Grid g:plan.additions){grid(out,g);int written=0;
                    while(written<g.rows){AiStagePlan.Chunk chunk=plan.chunk(index++);require(chunk.sheet==g.id&&chunk.start==written,"recovery chunk coverage");for(List<String> row:chunk.rows){for(String cell:row){bytes+=4L+cell.getBytes(StandardCharsets.UTF_8).length;require(bytes<=LIMIT,"recovery disk budget");string(out,cell);}written++;}}
                }
                require(index==plan.parts.size()+1,"recovery chunk count");out.flush();raw.getFD().sync();
            }
            require(tmp.length()<=LIMIT&&!file.exists()&&tmp.renameTo(file),"recovery installation");installed=true;
        }finally{if(!installed&&tmp.exists())tmp.delete();}
    }
    static void start(File file,AiCompactPublication.Plan plan,AiCompactPublication.Backend backend,AiStagedPublisher.Journal journal)throws IOException{
        AiCompactPublication.requireDomain(plan,backend);require(journal.load()==null,"pending compact publication");save(file,plan);AiCompactPublication.publish(plan,backend,journal);
    }
    static void resume(File file,AiCompactPublication.Backend backend,AiStagedPublisher.Journal journal)throws IOException{
        AiCompactPublication.Plan p=load(file,journal.load());AiCompactPublication.publish(p,backend,journal);
    }
    static void startObserved(File file,AiCompactPublication.Plan plan,AiCompactPublication.Backend backend,AiStagedPublisher.Journal journal)throws IOException{
        AiCompactPublication.requireDomain(plan,backend);require(journal.load()==null,"pending compact publication");
        // Same-plan orphan retry only: never replace bytes or admit a different
        // plan. publishObserved independently proves the untouched base before
        // creating the first durable journal entry or sending any mutation.
        AiCompactPublication.Plan durable=plan;
        if(file.exists())durable=load(file,new AiStagedPublisher.Progress(plan.fingerprint,0,plan.base.revision,false),true);
        else save(file,plan);
        AiCompactPublication.publishObserved(durable,backend,journal);
    }
    static void resumeObserved(File file,AiCompactPublication.Backend backend,AiStagedPublisher.Journal journal)throws IOException{
        AiCompactPublication.Plan p=load(file,journal.load(),true);AiCompactPublication.publishObserved(p,backend,journal);
    }
    /** Validate all rows and recompute the exact RAW fingerprint, not just file size.
     * Disk offsets are rebuilt in bounded memory. Every subsequent chunk rechecks SHA. */
    static AiCompactPublication.Plan load(File file,AiStagedPublisher.Progress journal)throws IOException{
        return load(file,journal,false);
    }
    static AiCompactPublication.Plan load(File file,AiStagedPublisher.Progress journal,boolean observed)throws IOException{
        require(journal!=null&&validHash(journal.plan)&&file.isFile()&&file.length()<=LIMIT,"missing recovery plan or journal");
        final long length=file.length();
        try(RandomAccessFile in=new RandomAccessFile(file,"r")){
            require(in.readInt()==MAGIC&&journal.plan.equals(string(in)),"recovery header or journal");long prior=in.readLong();String pointer=string(in),source=string(in);long rev=in.readLong();
            int n=in.readInt();require(n>0&&n<=MAX_GRIDS,"recovery base grids");List<Grid> grids=new ArrayList<>();for(int i=0;i<n;i++)grids.add(grid(in));Observation base=new Observation(pointer,source,rev,grids);
            int size=in.readInt();require(size>0&&size<=128*1024,"recovery manifest bytes");byte[] data=new byte[size];in.readFully(data);Object candidate;try(DataInputStream m=new DataInputStream(new ByteArrayInputStream(data))){candidate=value(m,0,new int[]{MAX_NODES});require(m.read()==-1&&candidate instanceof Map,"recovery candidate");}n=in.readInt();require(n>0&&n<=MAX_GRIDS,"recovery added grids");Map<Grid,Rows> staged=new LinkedHashMap<>();long cells=0;
            for(int i=0;i<n;i++){Grid g=grid(in);require(g.rows>0&&g.cols>0&&g.cols<=128&&(long)g.rows*g.cols<=AiCompactDetails.MAX_CELLS-cells,"recovery row budget");cells+=(long)g.rows*g.cols;long[] offsets=new long[g.rows+1];
                for(int r=0;r<g.rows;r++){offsets[r]=in.getFilePointer();for(int c=0;c<g.cols;c++)string(in);}offsets[g.rows]=in.getFilePointer();
                require(staged.put(g,(start,count,sink)->{require(start>=0&&count>=0&&(long)start+count<=g.rows&&file.length()==length,"recovery range");try(RandomAccessFile f=new RandomAccessFile(file,"r")){f.seek(offsets[start]);for(int row=0;row<count;row++){List<String> values=new ArrayList<>(g.cols);for(int c=0;c<g.cols;c++)values.add(string(f));sink.row(values);}require(f.getFilePointer()==offsets[start+count],"recovery range end");}})==null,"duplicate recovery grid");
            }
            require(in.getFilePointer()==length,"recovery trailing bytes");AiCompactPublication.Plan p=AiCompactPublication.Plan.restore(prior,base,(Map<?,?>)candidate,staged,journal.plan);
            if(observed)AiCompactPublication.validateObservedCursor(p,journal);else require(journal.next>=0&&journal.next<=p.total()&&journal.revision==base.revision+journal.next&&journal.pendingCount<=1&&!(journal.pending&&journal.next==p.total()),"recovery cursor");return p;
        }catch(IllegalArgumentException e){throw new IOException("recovery malformed",e);}
    }
}
