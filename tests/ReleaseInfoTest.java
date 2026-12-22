package com.hmoobgod.bfrevivedsync;

public class ReleaseInfoTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    static void reject(String s){
        try{new ReleaseInfo(s);throw new AssertionError();}catch(IllegalArgumentException expected){}
    }
    public static void main(String[] args)throws Exception{
        String body=new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("releases/stable.txt")),"UTF-8");
        ReleaseInfo r=new ReleaseInfo(body);
        check(r.code==113&&r.version.equals("1.0.1")&&r.revision==277);
        check(!r.newer(113)&&!r.newer(114)&&r.newer(112));
        check(ReleaseInfo.due(1,0)&&ReleaseInfo.due(86400001,1)&&!ReleaseInfo.due(86400000,1));
        check(new ReleaseInfo(body.replace("113","114").replace("1.0.1","1.0.2")).newer(113));
        reject(body.replace("stable\n","beta\n"));
        reject(body.replace("2026-12-22","2026-02-31"));
        reject(body.replace("hmoobgod","another"));
        reject(body.replace("277","../apk"));
        reject(body+"extra");
        reject(body.replace("113","-113"));
        check(ReleaseInfo.category("Tracker pending • private@example.com").equals("Tracker pending"));
        check(ReleaseInfo.category("private@example.com secret token").equals("Incomplete"));
        System.out.println("Stable manifest validation, scheduling and diagnostics passed");
    }
}
