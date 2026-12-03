package com.hmoobgod.bfrevivedsync;

import java.util.*;
/** Compare complete rendered scans of the owner-confirmed intended account.
 * No authoritative identity, removals or unobserved upgrade fields inferred. */
final class R60RosterDelta {
    static long first(R50DomUnitSweep.Saved s){long t=Long.MAX_VALUE;for(R50DomUnitSweep.Copy c:s.copies)t=Math.min(t,c.at);return t;}
    static long last(R50DomUnitSweep.Saved s){long t=0;for(R50DomUnitSweep.Copy c:s.copies)t=Math.max(t,c.at);return t;}
    private static String join(List<String> labels){StringBuilder out=new StringBuilder();for(String label:labels){if(out.length()>0)out.append("; ");out.append(label);}return out.toString();}
    static String compare(R50DomUnitSweep.Saved current,List<R50DomUnitSweep.Saved> candidates){
        if(current==null||!current.listComplete)return "Changes unavailable: incomplete scan.";
        R50DomUnitSweep.Saved prior=null;long at=0;boolean tied=false;
        for(R50DomUnitSweep.Saved s:candidates){
            if(s==null||!s.listComplete||current.capture.equals(s.capture)||last(s)>=first(current))continue;
            long t=last(s);if(t>at){prior=s;at=t;tied=false;}else if(t==at&&!s.capture.equals(prior.capture))tied=true;
        }
        if(prior==null||tied)return "Changes unavailable: no unambiguous earlier complete local scan.";
        Map<String,String> before=new HashMap<>();for(R50DomUnitSweep.Copy c:prior.copies)before.put(c.id,c.label);
        int added=0,changed=0,shared=0;List<String> preview=new ArrayList<>();
        for(R50DomUnitSweep.Copy c:current.copies){
            String old=before.get(c.id);if(old==null){added++;if(preview.size()<5){int comma=c.label.indexOf(',');String name=comma>0?c.label.substring(0,comma):c.label;preview.add(name.substring(0,Math.min(name.length(),80)));}}
            else{shared++;if(!old.equals(c.label))changed++;}
        }
        if(shared==0)return "Changes unavailable: no shared copy IDs with earlier scan.";
        return "Compared with earlier complete local scan (same account confirmed by you): "+added+" newly observed copies, "+changed+" changed list labels, "+(before.size()-shared)+" previously observed copies not seen (not confirmed removals)."+(preview.isEmpty()?"":" New-copy preview: "+join(preview)+".")+" Changes within unit details are not measured.";
    }
}
