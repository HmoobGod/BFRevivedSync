package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;

public final class JsonDriveCooldownTest {
    static int passed;
    static void pass(String s){passed++;System.out.println("PASS "+s);}
    interface Checked{void run()throws Exception;}
    static void reject(Checked f)throws Exception{try{f.run();throw new AssertionError("accepted");}catch(IOException expected){}}
    static void check(boolean b){if(!b)throw new AssertionError();}
    static class Store implements JsonDriveCooldown.Store {long v;boolean fail;public long load(){return v;}public void save(long n)throws IOException{if(fail)throw new IOException();v=n;}}
    static class Clock {long elapsed,wall=1700000000000L;}
    static JsonDriveCooldown newWindow(Store s,Clock c)throws IOException{return new JsonDriveCooldown(s,()->c.elapsed,()->c.wall);}
    public static void main(String[] args)throws Exception {
        Store s=new Store();Clock c=new Clock();JsonDriveCooldown w=newWindow(s,c);w.check();pass("initial read");
        w.record("120");check(s.v==120);reject(w::check);pass("persisted rate limit");
        c.elapsed=119999;c.wall+=999999999;reject(w::check);pass("wall jump cannot shorten");
        c.elapsed=120000;w.check();check(s.v==0);pass("expire and clear");
        w.record("60");Clock restarted=new Clock();JsonDriveCooldown r=newWindow(s,restarted);reject(r::check);restarted.elapsed=59999;reject(r::check);restarted.elapsed=60000;r.check();check(s.v==0);pass("restart replays full delay");
        w.record("90");w.record("1");check(s.v==90);pass("shorter retry does not shorten window");
        Store huge=new Store();JsonDriveCooldown h=newWindow(huge,c);h.record("99999999999999999999999");check(huge.v==Long.MAX_VALUE);reject(h::check);reject(newWindow(huge,new Clock())::check);pass("unbounded server pause fails closed");
        Store corrupt=new Store();corrupt.v=-1;reject(()->newWindow(corrupt,c));corrupt.v=604801;reject(()->newWindow(corrupt,c));pass("corrupt store rejected");
        Store fail=new Store();JsonDriveCooldown f=newWindow(fail,c);fail.fail=true;reject(()->f.record("60"));reject(f::check);pass("failed persistence poisons process window");
        Store integration=new Store();Clock clock=new Clock();JsonDriveCooldown quota=newWindow(integration,clock);
        JsonHistoricalReadSessionTest.Fixture fixture=new JsonHistoricalReadSessionTest.Fixture();JsonHistoricalReadSessionTest.Harness http=new JsonHistoricalReadSessionTest.Harness();byte[] bytes=fixture.bytes();http.responses.put(JsonHistoricalReadSessionTest.ROOT,bytes);http.responses.put(JsonHistoricalReadSessionTest.ID,JsonHistoricalReadSessionTest.DATA);
        JsonDriveReadTransport.Descriptor root=new JsonDriveReadTransport.Descriptor(JsonHistoricalReadSessionTest.ROOT,AiStageJson.digest(bytes),bytes.length);
        http.status=429;http.retry="60";reject(()->JsonHistoricalReadSession.open(Collections.singleton(TrackerGrant.SCOPE),fixture.approved,root,fixture.inner(),1,fixture.trusted,()->"fixture-token",()->{},http::connection,quota,8192,64L*1024*1024));check(integration.v==60&&http.opens==1);http.status=200;
        Clock restart=new Clock();JsonDriveCooldown recovered=newWindow(integration,restart);reject(()->JsonHistoricalReadSession.open(Collections.singleton(TrackerGrant.SCOPE),fixture.approved,root,fixture.inner(),1,fixture.trusted,()->"fixture-token",()->{},http::connection,recovered,8192,64L*1024*1024));check(http.opens==1);restart.elapsed=60000;
        JsonHistoricalReadSession session=JsonHistoricalReadSession.open(Collections.singleton(TrackerGrant.SCOPE),fixture.approved,root,fixture.inner(),1,fixture.trusted,()->"fixture-token",()->{},http::connection,recovered,8192,64L*1024*1024);check(Arrays.equals(session.readObject(JsonHistoricalReadSessionTest.ADDRESS),JsonHistoricalReadSessionTest.DATA)&&http.opens==3);pass("actual session blocks after simulated restart");
        System.out.println("TOTAL "+passed+" PASS");
    }
}
