package com.hmoobgod.bfrevivedsync;
import java.io.*;import java.util.*;import java.nio.file.*;import java.nio.charset.StandardCharsets;
public final class R51MobileSweepTest {
 static int n;static void ok(boolean x){if(!x)throw new AssertionError("check "+n);n++;}
 static final String ID="12345678-1234-1234-1234-123456789abc";
 static final class Disk implements R50DomUnitSweep.Checkpoint {byte[] bytes;int writes;boolean fail;public void saveAndVerify(byte[] b)throws IOException{if(fail)throw new IOException("private path");bytes=b.clone();writes++;}}
 static R50DomUnitSweep.Copy c(int id){return new R50DomUnitSweep.Copy(""+id,"/my-summoner/units/"+id,"Fixture, Omni fire, level 1",1234);}
 static R50DomUnitSweep.Frame f(int total,double top,double extent,double view,R50DomUnitSweep.Copy... rows){return new R50DomUnitSweep.Frame(total,total,top,extent,view,top>=extent-2,Arrays.asList(rows));}
 static void reject(R50DomUnitSweep s,R50DomUnitSweep.Frame f,String code)throws Exception{int before=s.count();try{s.accept(f,f);throw new AssertionError("accepted "+code);}catch(R50DomUnitSweep.Rejection e){ok(e.code.equals(code)&&s.count()==before&&!e.getMessage().contains("private path"));}}
 public static void main(String[] args)throws Exception{
  Disk disk=new Disk();R50DomUnitSweep s=new R50DomUnitSweep(ID,disk);
  R50DomUnitSweep.Copy a=c(1),b=c(2),c=c(3),d=c(4),e=c(5);
  reject(s,f(5,4,160,100,a,b),"NOT_AT_TOP");R50DomUnitSweep.Frame first=f(5,0,160,100,a,b);s.accept(first,first);
  reject(s,f(6,60,180,90,b,c),"COUNT_CHANGED");reject(s,f(5,80,180,90,b,c),"SCROLL_GEOMETRY_CHANGED");
  reject(s,f(5,0,180,90,a,b),"SCROLL_STALLED");reject(s,f(5,60,180,90,c,d),"WINDOW_OVERLAP_MISSING");ok(disk.writes==1);
  R50DomUnitSweep.Frame back=f(5,30,180,90,b,c);disk.fail=true;reject(s,back,"CHECKPOINT_WRITE_OR_READBACK_FAILED");ok(R50DomUnitSweep.decode(disk.bytes).copies.size()==2);disk.fail=false;s.accept(back,back);ok(s.count()==3);
  R50DomUnitSweep.Frame change=f(5,75,150,100,new R50DomUnitSweep.Copy("3","/my-summoner/units/3","changed",1234),d);reject(s,change,"COPY_LABEL_CHANGED");
  R50DomUnitSweep.Frame mid=f(5,75,150,110,c,d),end=f(5,150,150,130,d,e);s.accept(mid,mid);R50DomUnitSweep.Saved done=s.accept(end,end);ok(done.listComplete&&done.copies.size()==5&&disk.writes==4);ok(R50DomUnitSweep.decode(disk.bytes).listComplete);reject(s,end,"SWEEP_CLOSED");
  List<R50DomUnitSweep.Copy> rows=new ArrayList<>();if(args.length==1){for(String line:Files.readAllLines(Paths.get(args[0]),StandardCharsets.UTF_8)){String[] v=line.split("\t",-1);rows.add(new R50DomUnitSweep.Copy(v[0],"/my-summoner/units/"+v[0],new String(Base64.getDecoder().decode(v[1]),StandardCharsets.UTF_8),Long.parseLong(v[2])));}}else for(int i=1;i<=2863;i++)rows.add(c(i));ok(rows.size()==2863);
  // Simulate mobile windows with five-column tiles, changing layout metrics, small overlaps.
  Disk mobile=new Disk();R50DomUnitSweep scan=new R50DomUnitSweep(ID,mobile);int start=0,top=0;R50DomUnitSweep.Saved saved=null;
  int steps=(int)Math.ceil((rows.size()-35)/15.0),finalTop=steps*60;
  for(int i=0;i<=steps;i++){int extent=i==steps?finalTop:finalTop+(i%2==0?80:20);int vp=i%2==0?100:120;
   R50DomUnitSweep.Frame window=new R50DomUnitSweep.Frame(rows.size(),rows.size(),top,extent,vp,i==steps,rows.subList(start,Math.min(start+35,rows.size())));
   saved=scan.accept(window,window);start+=15;top+=60;
  }
  ok(saved!=null&&saved.listComplete&&saved.copies.size()==2863);ok(mobile.writes==steps+1);ok(R50DomUnitSweep.decode(mobile.bytes).copies.size()==2863);ok(ProvisionalUnitSnapshot.createDomList(saved).rows().stream().filter(r->r.get(7).equals("rendered_copy_id")).count()==2863);
  System.out.println(n+"/"+n+" R51 mobile geometry, overlap and checkpoint assertions PASS"+(args.length==1?" (private real-export replay)":" (synthetic inventory)"));
 }
}
