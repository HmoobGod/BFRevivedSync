package com.hmoobgod.bfrevivedsync;

import java.text.SimpleDateFormat;
import java.util.Locale;

/** Fixed fields. No URLs, HTML, intents or filenames from remote data. */
final class ReleaseInfo {
    static final long DAY=86400000L;
    final int code,revision;
    final String version,date,notes;
    ReleaseInfo(String body){
        String[] f=body.split("\n",-1);
        if(body.length()>1400||f.length!=8||!f[7].isEmpty()
            ||!f[0].equals("com.hmoobgod.bfrevivedsync")||!f[1].equals("stable")
            ||!f[2].matches("[1-9][0-9]{0,8}")||!f[4].matches("[1-9][0-9]{0,7}")
            ||!f[3].matches("[0-9]{1,4}([.][0-9]{1,4}){2}")
            ||!f[5].matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")||!f[6].matches("[ -~]{1,1024}"))
            throw new IllegalArgumentException();
        SimpleDateFormat fmt=new SimpleDateFormat("yyyy-MM-dd",Locale.US);
        fmt.setLenient(false);
        try{fmt.parse(f[5]);}catch(java.text.ParseException e){throw new IllegalArgumentException();}
        code=Integer.parseInt(f[2]);revision=Integer.parseInt(f[4]);version=f[3];date=f[5];notes=f[6];
    }
    boolean newer(int installed){return code>installed;}
    static boolean due(long now,long then){return then==0||now<then||now-then>=DAY;}
    static String category(String result){
        if(AutoPolicy.verified(result))return "Verified";
        if(AutoPolicy.requiresAction(result))return "Attention needed";
        if(result.contains("latest preserved")||result.contains("Latest preserved"))return "Inventory protected";
        if(result.startsWith("Tracker pending"))return "Tracker pending";
        if(result.contains("cancelled"))return "Cancelled";
        return "Incomplete";
    }
}
