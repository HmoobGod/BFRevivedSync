package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;
import static com.hmoobgod.bfrevivedsync.AiCompactDetails.*;
import static com.hmoobgod.bfrevivedsync.AiCompactBundle.*;

public final class AiCompactBundleTest {
    static int assertions;
    static void check(boolean b)throws IOException{require(b,"assertion "+(assertions+1));assertions++;}
    interface Attempt{void run()throws IOException;}
    static void refuse(Attempt a)throws IOException{try{a.run();}catch(IOException e){assertions++;return;}throw new IOException("expected refusal");}
    static Map<String,Object> obj(Object... fields){Map<String,Object> m=new TreeMap<>();for(int i=0;i<fields.length;i+=2)m.put((String)fields[i],fields[i+1]);return m;}
    static String text(Object v){return new String(encode(v),StandardCharsets.UTF_8);}
    static String h(Object v){return digest(encode(v));}
    static String hex(char c){return String.join("",Collections.nCopies(64,String.valueOf(c)));}
    static List<List<String>> rows(String[]... a){List<List<String>> r=new ArrayList<>();for(String[] x:a)r.add(new ArrayList<>(Arrays.asList(x)));return r;}
    static Map<String,Object> entry(Grid g,String sha){return obj("sheetId",g.id,"rows",g.rows,"cols",g.cols,"owner",g.owner,"sha256",sha);}
    static final class Book implements Backend {
        final List<Grid> grids=new ArrayList<>(); final Map<Integer,Rows> data=new HashMap<>(); final Map<String,Object> pointer; int inspections; boolean moved; String source;
        Book(State state,Map<String,Rows> inputs,Map<String,Rows> direct,Map<String,Source> sizes,Map<String,Integer> widths,String membership,String roster)throws IOException{
            grids.add(new Grid(99,1,1,"pointer"));List<Object> manifest=new ArrayList<>();int id=100;
            for(String name:new TreeSet<>(direct.keySet())){Source s=sizes.get(name);Grid g=new Grid(id++,s.rows,widths.get(name),"stage:fixture");grids.add(g);data.put(g.id,direct.get(name));Map<String,Object> e=entry(g,s.sha);e.put("name",name);manifest.add(e);}
            List<List<String>> ix=new ArrayList<>(),ds=new ArrayList<>();ix.add(INDEX);ds.add(DESCRIPTORS);
            for(Map.Entry<String,Source> e:state.sources.entrySet()){Grid g=new Grid(id++,e.getValue().rows,6,"stage:fixture");grids.add(g);data.put(g.id,inputs.get(e.getKey()));ds.add(Arrays.asList(e.getKey(),Integer.toString(g.id),g.owner,e.getValue().sha));}
            for(Span x:state.spans)ix.add(Arrays.asList(x.source,Integer.toString(x.start),Integer.toString(x.count),x.sha));
            Grid i=new Grid(id++,ix.size(),4,"stage:fixture"),d=new Grid(id++,ds.size(),4,"stage:fixture");grids.add(i);grids.add(d);data.put(i.id,AiCompactDetailsTest.memory(ix));data.put(d.id,AiCompactDetailsTest.memory(ds));
            long cells=0;for(Grid g:grids)cells+=(long)g.rows*g.cols;if(state.allocated>cells)grids.add(new Grid(id,(int)(state.allocated-cells),1,"manual"));
            manifest.add(obj("name","Unit details","rows",state.rows,"cols",6,"sha256",state.target,"storage","compact"));
            source=state.source;pointer=obj("schema",VERSION,"generation","fixture","proof_scope","OFFLINE_SYNTHETIC_ONLY","source_revision",state.revision,"source_sha256",state.source,"membership_sha256",membership,"roster_sha256",roster,"tables",manifest,"overlay",obj("parent_pointer_sha256",state.pointer,"state_sha256",state.receipt(),"allocated",state.allocated,"index",entry(i,h(ix)),"descriptors",entry(d,h(ds))));
        }
        public Observation inspect()throws IOException{return new Observation(text(pointer),source,moved&&inspections++>0?501:500,grids);}
        public Rows rows(int sheet)throws IOException{Rows r=data.get(sheet);require(r!=null,"no grid");return r;}
    }
    static Map<String,List<List<String>>> direct(){Map<String,List<List<String>>> t=new TreeMap<>();
        t.put("Current roster",rows(new String[]{"copy_id","unit_id","name","membership"},new String[]{"1","123","Example","Current"}));
        t.put("Unit builds",rows(new String[]{"copy_id","unit_id","name"},new String[]{"1","123","Example"}));
        t.put("Metadata",rows(new String[]{"key","value"},new String[]{"comparison_status","OFFLINE_FINAL_COMPARISON_MATCH"},new String[]{"ledger_revision","221"},new String[]{"final_revision","221"},new String[]{"membership_count","1"},new String[]{"membership_sha256",hex('b')},new String[]{"roster_sha256",hex('c')}));
        t.put("Equipment",rows(new String[]{"copy_id","slot","state","assignment_recorded_at"}));
        t.put("Squads",rows(new String[]{"copy_id","position","slot_state","leader_state"}));
        t.put("Sphere availability",rows(new String[]{"sphere_id","available_now","availability_state"},new String[]{"4","","UNKNOWN"}));
        t.put("Sphere catalog",rows(new String[]{"sphere_id","field","value"}));return t;
    }
    static void small()throws Exception{
        List<List<String>> base=new ArrayList<>(Arrays.asList(HEADER,AiCompactDetailsTest.row("1","150"),AiCompactDetailsTest.row("3","149")));
        State s=new State(hex('a'),hex('d'),221,1000,h(base),3,Collections.singletonMap("base",new Source(3,h(base))),Collections.singletonList(AiCompactDetailsTest.span("base",0,base,0,3)));
        Map<String,Rows> inputs=Collections.singletonMap("base",AiCompactDetailsTest.memory(base));Map<String,Rows> direct=new TreeMap<>();Map<String,Source> shapes=new TreeMap<>();Map<String,Integer> widths=new TreeMap<>();
        Map<String,List<List<String>>> tables=direct();for(Map.Entry<String,List<List<String>>> e:tables.entrySet()){direct.put(e.getKey(),AiCompactDetailsTest.memory(e.getValue()));shapes.put(e.getKey(),new Source(e.getValue().size(),h(e.getValue())));widths.put(e.getKey(),e.getValue().get(0).size());}
        Book b=new Book(s,inputs,direct,shapes,widths,hex('b'),hex('c'));Result r=AiCompactBundle.verify(b.pointer,b);check(r.state.receipt().equals(s.receipt()));check(r.details.copy("3").equals(Collections.singletonList(base.get(2))));
        b.moved=true;refuse(()->AiCompactBundle.verify(b.pointer,b));b.moved=false;
        Grid g=b.grids.get(1);b.grids.set(1,new Grid(g.id,g.rows,g.cols,"manual"));refuse(()->AiCompactBundle.verify(b.pointer,b));b.grids.set(1,g);
        String previous=b.source;b.source=hex('f');refuse(()->AiCompactBundle.verify(b.pointer,b));b.source=previous;
        b.pointer.put("proof_scope","FOREGROUND_CONFIRMED_LEDGER");refuse(()->AiCompactBundle.verify(b.pointer,b));b.pointer.put("proof_scope","OFFLINE_SYNTHETIC_ONLY");
        tables.get("Sphere availability").get(1).set(1,"1");refuse(()->AiCompactBundle.verify(b.pointer,b));tables.get("Sphere availability").get(1).set(1,"");
        List<List<String>> target=Arrays.asList(HEADER,AiCompactDetailsTest.row("1","151"),base.get(2));String parent=digest(text(b.pointer).getBytes(StandardCharsets.UTF_8));
        Planned p=r.plan(AiCompactDetailsTest.memory(target),3,h(target),"p1",parent,hex('e'),222,0);check(p.patchRows==1);refuse(()->r.plan(AiCompactDetailsTest.memory(target),3,h(target),"p1",hex('a'),hex('e'),222,0));
        File dir=java.nio.file.Files.createTempDirectory("compact-patch-test").toFile();try{
            try(AiCompactSpool spool=AiCompactPatch.emit(dir,p,AiCompactDetailsTest.memory(target),inputs,"p1")){List<List<String>> actual=new ArrayList<>();spool.read(0,1,actual::add);check(actual.equals(Collections.singletonList(target.get(1))));}
            check(dir.list().length==0);List<List<String>> tampered=Arrays.asList(HEADER,AiCompactDetailsTest.row("1","999"),base.get(2));refuse(()->AiCompactPatch.emit(dir,p,AiCompactDetailsTest.memory(tampered),inputs,"p1"));check(dir.list().length==0);
            Planned same=r.plan(AiCompactDetailsTest.memory(base),3,h(base),"p2",parent,hex('e'),222,0);check(AiCompactPatch.emit(dir,same,AiCompactDetailsTest.memory(base),inputs,"p2")==null);check(same.added==1);
        }finally{require(dir.delete(),"patch cleanup");}
    }
    static void large(File dir,int step)throws Exception{
        AiCompactDetailsTest.Fixture old=new AiCompactDetailsTest.Fixture(dir,"state"+(step-1)),next=new AiCompactDetailsTest.Fixture(dir,"state"+step);State s=next.state,o=old.state;
        Rows target=new AiCompactDetailsTest.FileRows(new File(dir,"target"+step+".bin"),s.rows);
        Planned p=AiCompactDetails.plan(o,old.paths,o.receipt(),o.pointer,o.source,o.revision,target,s.rows,s.target,"p"+step,s.pointer,s.source,s.revision,step>1,step==1?295330:0);
        check(p.state.receipt().equals(s.receipt()));File temp=java.nio.file.Files.createTempDirectory("compact-patch-large").toFile();long begin=System.nanoTime();
        try(AiCompactSpool spool=AiCompactPatch.emit(temp,p,target,old.paths,"p"+step)){
            check(spool!=null);HashRows h=new HashRows();spool.read(0,p.patchRows,r->h.add(encode(r)));check(h.finish().equals(s.sources.get("p"+step).sha));
        }finally{require(temp.delete(),"patch cleanup");}
        System.out.printf(Locale.ROOT,"step=%d emitted=%d cells=%d seconds=%.3f PASS%n",step,p.patchRows,p.added,(System.nanoTime()-begin)/1e9);
    }
    static final class DirectFile implements Rows {
        final File file;final long[] offsets;final int width;
        DirectFile(File file,int n,int width)throws IOException{this.file=file;this.width=width;offsets=new long[n+1];try(RandomAccessFile in=new RandomAccessFile(file,"r")){for(int i=0;i<n;i++){offsets[i]=in.getFilePointer();for(int j=0;j<width;j++){int len=in.readInt();require(len>=0&&len<=80000&&in.getFilePointer()+len<=in.length(),"fixture cell");in.seek(in.getFilePointer()+len);}}offsets[n]=in.getFilePointer();require(offsets[n]==in.length(),"fixture length");}}
        public void read(int start,int n,Sink sink)throws IOException{require(start>=0&&n>0&&(long)start+n<offsets.length,"fixture page");try(RandomAccessFile in=new RandomAccessFile(file,"r")){in.seek(offsets[start]);for(int i=0;i<n;i++){List<String> r=new ArrayList<>(width);for(int j=0;j<width;j++){int len=in.readInt();require(len>=0&&len<=80000,"fixture cell");byte[] b=new byte[len];in.readFully(b);String text=new String(b,StandardCharsets.UTF_8);require(Arrays.equals(text.getBytes(StandardCharsets.UTF_8),b),"fixture UTF8");r.add(text);}sink.row(r);}require(in.getFilePointer()==offsets[start+n],"fixture page end");}}
    }
    static void full(File dir)throws Exception{
        AiCompactDetailsTest.Fixture f=new AiCompactDetailsTest.Fixture(dir,"state1");Map<String,Rows> direct=new TreeMap<>();Map<String,Source> sizes=new TreeMap<>();Map<String,Integer> widths=new TreeMap<>();
        List<String> lines=java.nio.file.Files.readAllLines(new File(dir,"direct.tsv").toPath(),StandardCharsets.UTF_8);String[] meta=lines.get(0).split("\t");int[] calls={0};
        for(String line:lines.subList(1,lines.size())){String[] a=line.split("\t");int n=Integer.parseInt(a[2]),w=Integer.parseInt(a[3]);Rows r=new DirectFile(new File(dir,a[1]+".bin"),n,w);direct.put(a[0],(start,count,sink)->{calls[0]++;r.read(start,count,sink);});sizes.put(a[0],new Source(n,a[4]));widths.put(a[0],w);}
        File temp=java.nio.file.Files.createTempDirectory("compact-full").toFile();Map<String,Rows> physical=new TreeMap<>();List<AiCompactSpool> opened=new ArrayList<>();int[] pages={0};long start=System.nanoTime();
        try{
            for(Map.Entry<String,Source> e:f.state.sources.entrySet()){Rows r=f.paths.get(e.getKey());AiCompactSpool spool=AiCompactSpool.captureRows(temp,e.getValue(),(a,n,sink)->{pages[0]++;r.read(a,n,sink);});opened.add(spool);physical.put(e.getKey(),spool);}
            Book b=new Book(f.state,physical,direct,sizes,widths,meta[0],meta[1]);Result v=AiCompactBundle.verify(b.pointer,b);check(v.state.receipt().equals(f.h[6]));check(h(v.details.copy(f.h[8])).equals(f.h[9]));check(h(v.details.copy(f.h[10])).equals(f.h[11]));
            System.out.printf(Locale.ROOT,"full logical tables=8 rows=%d physical_pages=%d direct_pages=%d seconds=%.3f PASS%n",v.state.rows,pages[0],calls[0],(System.nanoTime()-start)/1e9);
        }finally{for(AiCompactSpool spool:opened)spool.close();require(temp.delete(),"spool cleanup");}
    }
    public static void main(String[] args)throws Exception{small();if(args.length==2){if(args[1].equals("full"))full(new File(args[0]));else large(new File(args[0]),Integer.parseInt(args[1]));}System.out.println("assertions="+assertions+" PASS");}
}
