package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiCompactDetails.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;

/** Desktop Java 8 tests of Android source, not an Android emulator. */
public final class AiCompactDetailsTest {
    private static int tests;
    static void check(boolean b)throws IOException {require(b,"assertion "+(tests+1));tests++;}
    interface Attempt {void run()throws IOException;}
    static void refused(Attempt a)throws IOException {try{a.run();}catch(IOException expected){tests++;return;}throw new IOException("expected refusal");}
    static Rows memory(List<List<String>> rows){return (start,count,sink)->{for(int i=start;i<start+count;i++)sink.row(rows.get(i));};}
    static List<String> row(String id,String value){return Arrays.asList(id,"level",value,"LAST_RECORDED","123","fixture");}
    static String hash(List<List<String>> rows){return digest(encode(rows));}
    static Span span(String alias,int start,List<List<String>> rows,int from,int to){
        List<Object> refs=new ArrayList<>();for(int i=from;i<to;i++)refs.add(Arrays.asList(i==0?"HEADER":rows.get(i).get(0),alias,start+i-from,1,hash(Collections.singletonList(rows.get(i)))));
        return new Span(alias,start,to-from,digest(encode(refs)));
    }
    static void small()throws Exception{
        List<List<String>> base=new ArrayList<>(Arrays.asList(HEADER,row("1","René \" 😀"),row("9007199254740993","001")));
        List<List<String>> patch=new ArrayList<>(Arrays.asList(row("1","new\nvalue")));
        List<List<String>> target=Arrays.asList(base.get(0),patch.get(0),base.get(2));
        Map<String,Source> sources=new TreeMap<>();sources.put("base",new Source(3,hash(base)));sources.put("p1",new Source(1,hash(patch)));
        Map<String,Rows> paths=new HashMap<>();paths.put("base",memory(base));paths.put("p1",memory(patch));
        List<Span> spans=Arrays.asList(span("base",0,base,0,1),span("p1",0,target,1,2),span("base",2,base,2,3));
        String a=String.join("",Collections.nCopies(64,"a")),b=String.join("",Collections.nCopies(64,"b"));
        State s=new State(a,b,12,1000,hash(target),3,sources,spans);List<List<String>> observed=new ArrayList<>();
        Verified v=verify(s,paths,s.receipt(),a,b,12,r->observed.add(new ArrayList<>(r)));
        check(observed.equals(target));check(v.copy("9007199254740993").equals(Collections.singletonList(base.get(2))));check(v.copy("1").equals(patch));check(v.copy("2").isEmpty());
        refused(()->verify(s,paths,s.receipt(),b,b,12,null));refused(()->verify(s,paths,a,a,b,12,null));
        refused(()->verify(s,paths,s.receipt(),a,b,13,null));
        patch.set(0,row("1","tampered"));refused(()->v.copy("1"));refused(()->verify(s,paths,s.receipt(),a,b,12,null));patch.set(0,target.get(1));
        List<Span> bad=new ArrayList<>(spans);bad.set(1,new Span("p1",0,1,a));State wrong=new State(a,b,12,1000,hash(target),3,sources,bad);
        refused(()->verify(wrong,paths,wrong.receipt(),a,b,12,null));
        State cap=new State(a,b,12,BOOK_CELLS+1,hash(target),3,sources,spans);refused(()->verify(cap,paths,cap.receipt(),a,b,12,null));
        State dupe=new State(a,b,12,1000,hash(target),4,sources,Arrays.asList(spans.get(0),spans.get(1),spans.get(2),spans.get(1)));refused(()->verify(dupe,paths,dupe.receipt(),a,b,12,null));
        check(additionalCells(28336,997,2,false,false,295330)==469351);check(additionalCells(0,997,2,true,true,0)==1);
        Planned planned=plan(s,paths,s.receipt(),a,b,12,memory(target),3,hash(target),"p2",b,a,13,true,0);
        check(planned.patchRows==0&&planned.added==1&&planned.state.sources.size()==2);
        List<List<String>> newer=Arrays.asList(HEADER,row("1","changed"),base.get(2));
        Planned changed=plan(s,paths,s.receipt(),a,b,12,memory(newer),3,hash(newer),"p2",b,a,13,true,0);
        check(changed.patchRows==1&&changed.reusedGroups==1&&changed.patchGroups.get(0).start==1);
        Map<String,Rows> newPaths=new HashMap<>(paths);newPaths.put("p2",memory(Collections.singletonList(newer.get(1))));
        check(verify(changed.state,newPaths,changed.state.receipt(),b,a,13,null).copy("1").equals(Collections.singletonList(newer.get(1))));
        refused(()->plan(s,paths,s.receipt(),a,b,12,memory(newer),3,hash(newer),"p2",b,a,13,true,BOOK_CELLS));
        System.out.println("small assertions="+tests);
    }
    /** Private fixture binary format is test-only, offset table plus six length-prefixed UTF8 cells. */
    static final class FileRows implements Rows {
        final File file;final long[] offsets;
        FileRows(File f,int rows)throws IOException{file=f;offsets=new long[rows+1];try(RandomAccessFile in=new RandomAccessFile(f,"r")){
            for(int i=0;i<rows;i++){offsets[i]=in.getFilePointer();for(int j=0;j<6;j++){int n=in.readInt();require(n>=0&&n<=80000&&in.getFilePointer()+n<=in.length(),"fixture cell");in.seek(in.getFilePointer()+n);}}offsets[rows]=in.getFilePointer();require(offsets[rows]==in.length(),"fixture trailing bytes");}}
        public void read(int start,int count,Sink sink)throws IOException{require(start>=0&&count>=0&&(long)start+count<offsets.length,"fixture range");
            try(FileInputStream f=new FileInputStream(file)){f.getChannel().position(offsets[start]);DataInputStream in=new DataInputStream(new BufferedInputStream(f));long consumed=0;for(int i=0;i<count;i++){List<String> row=new ArrayList<>(6);for(int j=0;j<6;j++){int n=in.readInt();require(n>=0&&n<=80000,"fixture cell");byte[] b=new byte[n];in.readFully(b);consumed+=4L+n;String text=new String(b,StandardCharsets.UTF_8);require(Arrays.equals(text.getBytes(StandardCharsets.UTF_8),b),"fixture UTF8");row.add(text);}sink.row(row);}require(offsets[start]+consumed==offsets[start+count],"fixture range end");}}
    }
    static final class Fixture {
        final State state;final Map<String,Rows> paths;final String[] h;
        Fixture(File dir,String name)throws Exception{
            List<String> lines=java.nio.file.Files.readAllLines(new File(dir,name+".tsv").toPath(),StandardCharsets.UTF_8);h=lines.get(0).split("\t");
            Map<String,Source> sources=new TreeMap<>();paths=new HashMap<>();List<Span> spans=new ArrayList<>();
            for(String line:lines.subList(1,lines.size())){String[] a=line.split("\t");if(a[0].equals("source")){Source s=new Source(Integer.parseInt(a[2]),a[3]);sources.put(a[1],s);paths.put(a[1],new FileRows(new File(dir,a[1]+".bin"),s.rows));}else if(a[0].equals("span")){spans.add(new Span(a[1],Integer.parseInt(a[2]),Integer.parseInt(a[3]),a[4]));}else throw new IOException("fixture shape");}
            state=new State(h[0],h[1],Long.parseLong(h[2]),Long.parseLong(h[3]),h[4],Integer.parseInt(h[5]),sources,spans);check(state.receipt().equals(h[6]));
        }
    }
    static void fixture(File dir,String name)throws Exception{
        Fixture f=new Fixture(dir,name);State s=f.state;String[] h=f.h;
        long t=System.nanoTime();Verified v=verify(s,f.paths,h[6],s.pointer,s.source,s.revision,null);
        check(v.groups.size()==Integer.parseInt(h[7]));
        File spoolDir=java.nio.file.Files.createTempDirectory("compact-bench-spool").toFile();Map<String,Rows> cached=new HashMap<>();List<AiCompactSpool> opened=new ArrayList<>();int[] calls={0};int expectedCalls=0;
        try{
            for(Map.Entry<String,Source> e:s.sources.entrySet()){
                Rows original=f.paths.get(e.getKey());expectedCalls+=(e.getValue().rows+AiCompactSpool.PAGE-1)/AiCompactSpool.PAGE;
                AiCompactSpool spool=AiCompactSpool.capture(spoolDir,e.getValue(),(start,count)->{calls[0]++;List<List<String>> page=new ArrayList<>();original.read(start,count,page::add);return page;});opened.add(spool);cached.put(e.getKey(),spool);
            }
            check(calls[0]==expectedCalls);int before=calls[0];Verified cachedView=verify(s,cached,h[6],s.pointer,s.source,s.revision,null);check(hash(cachedView.copy(h[8])).equals(h[9]));check(calls[0]==before);System.out.println(name+" simulated literal page reads="+calls[0]+" additional reads for verification/lookup=0 PASS");
        }finally{for(AiCompactSpool spool:opened)spool.close();require(spoolDir.delete(),"benchmark spool cleanup");}
        for(String id:Arrays.asList(h[8],h[10]))check(hash(v.copy(id)).equals(id.equals(h[8])?h[9]:h[11]));
        System.out.printf(Locale.ROOT,"%s rows=%d groups=%d spans=%d sources=%d allocated=%d seconds=%.3f PASS%n",name,s.rows,v.groups.size()-1,s.spans.size(),s.sources.size(),s.allocated,(System.nanoTime()-t)/1e9);
        int step=Integer.parseInt(name.substring(5));if(step==0)return;
        Fixture prior=new Fixture(dir,"state"+(step-1));State o=prior.state;
        long start=System.nanoTime();Planned p=plan(o,prior.paths,prior.h[6],o.pointer,o.source,o.revision,new FileRows(new File(dir,"target"+step+".bin"),s.rows),s.rows,s.target,"p"+step,s.pointer,s.source,s.revision,step>1,step==1?295330:0);
        check(p.state.receipt().equals(h[6]));check(p.added==Long.parseLong(h[12]));check(p.patchRows==Integer.parseInt(h[13]));check(p.reusedGroups==Integer.parseInt(h[14]));
        System.out.printf(Locale.ROOT,"%s planner parity added=%d patch_rows=%d reused=%d seconds=%.3f PASS%n",name,p.added,p.patchRows,p.reusedGroups,(System.nanoTime()-start)/1e9);
    }
    static void spool()throws Exception{
        File dir=java.nio.file.Files.createTempDirectory("compact-spool-test").toFile();
        try{
            List<List<String>> rows=new ArrayList<>();rows.add(HEADER);for(int i=1;i<2502;i++)rows.add(row(Integer.toString(i),"001"));
            int[] calls={0};Source source=new Source(rows.size(),hash(rows));
            try(AiCompactSpool spool=AiCompactSpool.capture(dir,source,(start,count)->{calls[0]++;return rows.subList(start,start+count);})){
                check(calls[0]==3);List<List<String>> result=new ArrayList<>();spool.read(1199,3,result::add);check(result.equals(rows.subList(1199,1202)));check(calls[0]==3);
            }
            check(dir.list().length==0);
            refused(()->AiCompactSpool.capture(dir,source,(start,count)->Collections.emptyList()));check(dir.list().length==0);
            refused(()->AiCompactSpool.capture(dir,new Source(rows.size(),hash(Collections.singletonList(HEADER))),(start,count)->rows.subList(start,start+count)));check(dir.list().length==0);
        }finally{require(dir.delete(),"test spool cleanup");}
    }
    public static void main(String[] args)throws Exception{small();spool();if(args.length==2)fixture(new File(args[0]),args[1]);System.out.println("assertions="+tests+" PASS");}
}
