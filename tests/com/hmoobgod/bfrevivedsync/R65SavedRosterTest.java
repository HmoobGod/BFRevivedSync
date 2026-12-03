package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.nio.file.*;
import java.util.*;
public final class R65SavedRosterTest {
 static int checks;
 static void check(boolean ok){if(!ok)throw new AssertionError("check "+checks);checks++;}
 interface Attempt{void run()throws Exception;}
 static void reject(Attempt a)throws Exception{try{a.run();}catch(IOException e){checks++;return;}throw new AssertionError("expected rejection");}
 static R50DomUnitSweep.Saved scan(long at,int tag,boolean partial,String... rows)throws Exception{
  List<R50DomUnitSweep.Copy> copies=new ArrayList<>();for(int i=0;i<rows.length;i++)copies.add(new R50DomUnitSweep.Copy(Integer.toString(i+1),"/my-summoner/units/"+(i+1),rows[i],at+i));
  int total=copies.size()+(partial?1:0);R50DomUnitSweep.Frame f=new R50DomUnitSweep.Frame(total,total,0,partial?100:0,100,!partial,copies);
  return new R50DomUnitSweep(String.format(Locale.ROOT,"00000000-0000-0000-0000-%012d",tag),b->{}).accept(f,f);
 }
 public static void main(String[] args)throws Exception{
  R50DomUnitSweep.Saved a=scan(100,1,false,"Same","Same"),b=scan(200,2,false,"Same","Changed"),p=scan(300,3,true,"Same");
  check(R65SavedRoster.latest(Arrays.asList(b,a,p))==b);
  check(R65SavedRoster.latest(Arrays.asList(p))==null);
  check(R65SavedRoster.latest(Collections.emptyList())==null);
  reject(()->R65SavedRoster.latest(Arrays.asList(a,scan(100,4,false,"Same","Other"))));
  reject(()->R65SavedRoster.latest(Arrays.asList(a,scan(101,5,false,"Same","Other"))));
  Path dir=Files.createTempDirectory("r65-test");
  try{
   check(R65SavedRoster.load(dir.toFile(),FileInputStream::new)==null);
   Path old=dir.resolve(a.capture+".bin"),newer=dir.resolve(b.capture+".bin"),partial=dir.resolve(p.capture+".bin");
   Files.write(old,R50DomUnitSweep.encode(a));Files.write(newer,R50DomUnitSweep.encode(b));Files.write(partial,R50DomUnitSweep.encode(p));
   old.toFile().setLastModified(999999);newer.toFile().setLastModified(1000);
   R50DomUnitSweep.Saved result=R65SavedRoster.load(dir.toFile(),FileInputStream::new);
   check(result.capture.equals(b.capture)&&result.copies.size()==2&&result.copies.get(1).at==201);
   Files.write(partial,new byte[70]);reject(()->R65SavedRoster.load(dir.toFile(),FileInputStream::new));
   Files.delete(partial);Files.write(dir.resolve("00000000-0000-0000-0000-000000000099.bin"),R50DomUnitSweep.encode(a));reject(()->R65SavedRoster.load(dir.toFile(),FileInputStream::new));
  }finally{try(java.util.stream.Stream<Path> paths=Files.list(dir)){for(Path pth:(Iterable<Path>)paths::iterator)Files.delete(pth);}Files.delete(dir);}
  String[] labels=new String[2882];Arrays.fill(labels,"Duplicate label");
  R50DomUnitSweep.Saved large=scan(1000,6,false,labels);check(R65SavedRoster.latest(Arrays.asList(a,large)).copies.size()==2882);
  System.out.println(checks+"/"+checks+" R65 saved roster checks PASS");
 }
}
