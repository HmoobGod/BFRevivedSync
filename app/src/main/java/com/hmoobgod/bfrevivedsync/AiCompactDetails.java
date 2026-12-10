package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;

/** Experimental R130 compact detail wire verifier. Read-only, no live pointer migration.
 * Sources must be private immutable snapshots. Callers must independently prove native
 * grid ownership and stable source/pointer context; this class does not establish either. */
final class AiCompactDetails {
    static final String SCHEMA = "bf-compact-details-offline-v1";
    static final int MAX_GROUPS=20000, MAX_GROUP_ROWS=1024, MAX_SPAN_ROWS=4096, MAX_SOURCES=64;
    static final int MAX_GROUP_BYTES=2*1024*1024;
    static final long BOOK_CELLS=10000000L, MAX_BYTES=32L*1024*1024, MAX_CELLS=2000000L;
    static final List<String> HEADER=Collections.unmodifiableList(Arrays.asList("copy_id","field","value","state","recorded_at","source"));
    interface Sink { void row(List<String> row) throws IOException; }
    /** Adapters must return exactly the requested literal rows, in physical order. */
    interface Rows { void read(int start,int count,Sink sink) throws IOException; }
    static final class Source {
        final int rows; final String sha;
        Source(int rows,String sha){this.rows=rows;this.sha=sha;}
        Map<String,Object> wire(){Map<String,Object> m=new TreeMap<>();m.put("rows",rows);m.put("sha256",sha);return m;}
    }
    static final class Span {
        final String source,sha; final int start,count;
        Span(String source,int start,int count,String sha){this.source=source;this.start=start;this.count=count;this.sha=sha;}
        List<Object> wire(){return Arrays.asList(source,start,count,sha);}
    }
    static final class State {
        final String pointer,source,target; final long revision,allocated; final int rows;
        final Map<String,Source> sources; final List<Span> spans;
        State(String pointer,String source,long revision,long allocated,String target,int rows,Map<String,Source> sources,List<Span> spans){
            this.pointer=pointer;this.source=source;this.revision=revision;this.allocated=allocated;this.target=target;this.rows=rows;
            this.sources=Collections.unmodifiableMap(new TreeMap<>(sources));this.spans=Collections.unmodifiableList(new ArrayList<>(spans));
        }
        Map<String,Object> wire(){Map<String,Object> m=new TreeMap<>(),s=new TreeMap<>();List<Object> ix=new ArrayList<>();
            for(Map.Entry<String,Source> e:sources.entrySet())s.put(e.getKey(),e.getValue().wire());for(Span x:spans)ix.add(x.wire());
            m.put("schema",SCHEMA);m.put("context",Arrays.asList(pointer,source,revision));m.put("allocated",allocated);m.put("target_sha256",target);m.put("rows",rows);m.put("sources",s);m.put("spans",ix);return m;}
        String receipt(){return digest(encode(wire()));}
    }
    static final class Group {
        final String key,source,sha; final int start,count;
        Group(String key,String source,int start,int count,String sha){this.key=key;this.source=source;this.start=start;this.count=count;this.sha=sha;}
        List<Object> wire(){return Arrays.asList(key,source,start,count,sha);}
    }
    static final class HashRows {
        final MessageDigest hash=sha256(); long bytes=2; int rows;
        HashRows(){hash.update((byte)'[');}
        void add(byte[] b)throws IOException{bytes+=b.length+(rows==0?0:1);require(bytes<=MAX_BYTES&&(long)(rows+1)*6<=MAX_CELLS,"compact row budget");if(rows++!=0)hash.update((byte)',');hash.update(b);}
        String finish(){hash.update((byte)']');return R90Fast.hex(hash.digest());}
    }
    private static byte[] literalRow(List<String> row)throws IOException{
        require(row!=null&&row.size()==6,"detail row width");for(Object x:row)require(literal(x),"detail literal");return encode(row);
    }
    static final class Verified {
        final State state; final Map<String,Rows> sources; final Map<String,Group> groups;
        Verified(State s,Map<String,Rows> r,Map<String,Group> g){state=s;sources=new HashMap<>(r);groups=Collections.unmodifiableMap(new LinkedHashMap<>(g));}
        List<List<String>> copy(String id)throws IOException{
            require(R90Fast.id(id),"copy identity");Group g=groups.get(id);if(g==null)return Collections.emptyList();
            return readGroup(g);
        }
        private List<List<String>> readGroup(Group g)throws IOException{
            List<List<String>> result=new ArrayList<>();HashRows h=new HashRows();
            sources.get(g.source).read(g.start,g.count,row->{byte[] b=literalRow(row);require(h.rows<g.count&&(g.key.equals("HEADER")?row.equals(HEADER):g.key.equals(row.get(0))),"copy changed");h.add(b);require(h.bytes-1<=MAX_GROUP_BYTES,"copy bytes");result.add(new ArrayList<>(row));});
            require(h.rows==g.count&&h.finish().equals(g.sha),"copy changed");return result;
        }
    }
    static Verified verify(State s,Map<String,Rows> inputs,String receipt,String pointer,String source,long revision,Sink output)throws IOException{
        require(s!=null&&validHash(receipt)&&validHash(pointer)&&validHash(source)&&revision>0&&pointer.equals(s.pointer)&&source.equals(s.source)&&revision==s.revision,"compact context");
        require(s.allocated>=0&&s.allocated<=BOOK_CELLS&&s.rows>0&&(long)s.rows*6<=MAX_CELLS&&validHash(s.target),"compact capacity/shape");
        require(!s.sources.isEmpty()&&s.sources.size()<=MAX_SOURCES&&s.sources.keySet().equals(inputs.keySet())&&!s.spans.isEmpty()&&s.spans.size()<=MAX_GROUPS+1,"compact coverage");
        long booked=0;for(Map.Entry<String,Source> e:s.sources.entrySet()){
            Source v=e.getValue();require(e.getKey().matches("[A-Za-z0-9_-]{1,32}")&&v.rows>0&&(long)v.rows*6<=MAX_CELLS&&validHash(v.sha),"physical source descriptor");booked+=(long)v.rows*6;}
        require(booked<=s.allocated&&s.receipt().equals(receipt),"state receipt or allocation");
        for(Map.Entry<String,Source> e:s.sources.entrySet()){
            Source v=e.getValue();HashRows h=new HashRows();inputs.get(e.getKey()).read(0,v.rows,row->{require(h.rows<v.rows,"physical row count");h.add(literalRow(row));});
            require(h.rows==v.rows&&h.finish().equals(v.sha),"physical source digest");}
        HashRows logical=new HashRows();Map<String,Group> groups=new LinkedHashMap<>();Map<String,List<Span>> used=new HashMap<>();
        for(Span span:s.spans){
            Source v=s.sources.get(span.source);require(v!=null&&span.start>=0&&span.count>0&&span.count<=MAX_SPAN_ROWS&&span.start<=(long)v.rows-span.count&&validHash(span.sha),"span bounds");
            used.computeIfAbsent(span.source,k->new ArrayList<>()).add(span);
            List<Group> part=new ArrayList<>();final String[] key={null};final HashRows[] group={null};final int[] n={0},start={span.start};
            inputs.get(span.source).read(span.start,span.count,row->{
                require(n[0]<span.count,"span row count");byte[] b=literalRow(row);String k=logical.rows==0?"HEADER":row.get(0);
                if(logical.rows==0)require(row.equals(HEADER),"detail header");else require(R90Fast.id(k),"copy identity");
                if(!k.equals(key[0])){if(group[0]!=null)part.add(new Group(key[0],span.source,start[0],group[0].rows,group[0].finish()));key[0]=k;group[0]=new HashRows();start[0]=span.start+n[0];}
                group[0].add(b);require(group[0].rows<=MAX_GROUP_ROWS&&group[0].bytes-1<=MAX_GROUP_BYTES,"group cap");logical.add(b);n[0]++;if(output!=null)output.row(row);
            });
            require(n[0]==span.count&&group[0]!=null,"span count");part.add(new Group(key[0],span.source,start[0],group[0].rows,group[0].finish()));
            List<Object> desc=new ArrayList<>();for(Group g:part){require(groups.size()<MAX_GROUPS+1&&!groups.containsKey(g.key),"duplicate copy group");groups.put(g.key,g);desc.add(g.wire());}
            require(digest(encode(desc)).equals(span.sha),"span descriptor digest");
        }
        for(List<Span> ranges:used.values()){ranges.sort(Comparator.comparingInt(x->x.start));long end=0;for(Span x:ranges){require(x.start>=end,"overlapping physical ranges");end=(long)x.start+x.count;}}
        require(logical.rows==s.rows&&logical.finish().equals(s.target),"logical detail digest");
        require(compact(groups.values()).equals(wireSpans(s.spans)),"noncanonical compact spans");
        return new Verified(s,inputs,groups);
    }
    static List<Object> wireSpans(List<Span> spans){List<Object> out=new ArrayList<>();for(Span s:spans)out.add(s.wire());return out;}
    static List<Object> compact(Collection<Group> groups){List<Object> out=new ArrayList<>(),part=new ArrayList<>();Group first=null,last=null;int n=0;
        for(Group g:groups){if(last!=null&&(!last.source.equals(g.source)||last.start+last.count!=g.start||n+g.count>MAX_SPAN_ROWS)){out.add(Arrays.asList(first.source,first.start,n,digest(encode(part))));part.clear();n=0;first=null;}
            if(first==null)first=g;part.add(g.wire());n+=g.count;last=g;}
        if(first!=null)out.add(Arrays.asList(first.source,first.start,n,digest(encode(part))));return out;}
    /** No remote writes. Compute a prospective state and changed target ranges only.
     * The target and all physical sources must be read from private immutable snapshots.
     * Caller must verify the resulting physical patch and complete logical state before any publication. */
    static final class Planned {
        final State state; final int patchRows,reusedGroups; final long added;
        final List<Group> patchGroups;
        Planned(State s,int rows,int reused,long added,List<Group> changed){state=s;patchRows=rows;reusedGroups=reused;this.added=added;patchGroups=Collections.unmodifiableList(new ArrayList<>(changed));}
    }
    static Planned plan(State old,Map<String,Rows> inputs,String oldReceipt,String oldPointer,String oldSource,long oldRevision,
            Rows target,int targetRows,String targetSha,String alias,String pointer,String source,long revision,boolean priorCompactAllocated,long otherCells)throws IOException{
        require(targetRows>0&&(long)targetRows*6<=MAX_CELLS&&validHash(targetSha)&&alias!=null&&alias.matches("[A-Za-z0-9_-]{1,32}")&&!old.sources.containsKey(alias)&&old.sources.size()<MAX_SOURCES,"target or patch identity");
        require(validHash(pointer)&&validHash(source)&&revision>oldRevision,"new context");
        Verified prior=verify(old,inputs,oldReceipt,oldPointer,oldSource,oldRevision,null);
        final class Planner implements Sink {
            final HashRows all=new HashRows(),patch=new HashRows(); HashRows group=new HashRows();
            final List<Group> refs=new ArrayList<>(),changed=new ArrayList<>(); final Set<String> seen=new HashSet<>();
            final List<List<String>> part=new ArrayList<>(); String key; int start,reused;
            void flush()throws IOException{
                if(part.isEmpty())return;
                String sha=group.finish();Group previous=prior.groups.get(key);
                if(previous!=null&&previous.count==part.size()&&previous.sha.equals(sha)&&prior.readGroup(previous).equals(part)){
                    refs.add(previous);if(!key.equals("HEADER"))reused++;
                }else{
                    refs.add(new Group(key,alias,patch.rows,part.size(),sha));
                    changed.add(new Group(key,"target",start,part.size(),sha));
                    for(List<String> r:part)patch.add(literalRow(r));
                }
                part.clear();group=new HashRows();
            }
            public void row(List<String> row)throws IOException{
                require(all.rows<targetRows,"target row count");byte[] b=literalRow(row);
                String k=all.rows==0?"HEADER":row.get(0);
                if(all.rows==0)require(row.equals(HEADER),"target header");else require(R90Fast.id(k),"target copy identity");
                if(!k.equals(key)){flush();require(seen.size()<MAX_GROUPS+1&&seen.add(k),"target duplicate group");key=k;start=all.rows;}
                group.add(b);require(group.rows<=MAX_GROUP_ROWS&&group.bytes-1<=MAX_GROUP_BYTES,"target group cap");all.add(b);part.add(new ArrayList<>(row));
            }
        }
        Planner p=new Planner();target.read(0,targetRows,p);p.flush();require(p.all.rows==targetRows&&p.all.finish().equals(targetSha),"target digest");
        Map<String,Source> sources=new TreeMap<>(old.sources);if(p.patch.rows>0)sources.put(alias,new Source(p.patch.rows,p.patch.finish()));
        List<Span> spans=new ArrayList<>();List<Object> compact=compact(p.refs);for(Object v:compact){List<?> x=(List<?>)v;spans.add(new Span((String)x.get(0),(Integer)x.get(1),(Integer)x.get(2),(String)x.get(3)));}
        boolean indexReused=priorCompactAllocated&&compact.equals(wireSpans(old.spans));boolean sourcesReused=priorCompactAllocated&&p.patch.rows==0;
        long added=additionalCells(p.patch.rows,spans.size(),sources.size(),indexReused,sourcesReused,otherCells);require(old.allocated+added<=BOOK_CELLS,"compact workbook cap");
        return new Planned(new State(pointer,source,revision,old.allocated+added,targetSha,targetRows,sources,spans),p.patch.rows,p.reused,added,p.changed);
    }
    /** Exact prospective allocation; old grids remain allocated. */
    static long additionalCells(int patchRows,int spans,int sources,boolean indexReused,boolean sourcesReused,long other)throws IOException{
        require(patchRows>=0&&(long)patchRows*6<=MAX_CELLS&&spans>0&&spans<=MAX_GROUPS+1&&sources>0&&sources<=MAX_SOURCES&&other>=0&&other<=BOOK_CELLS,"allocation inputs");
        return patchRows*6L+(indexReused?0:(spans+1)*4L)+(sourcesReused?0:(sources+1)*4L)+1+other;
    }
}
