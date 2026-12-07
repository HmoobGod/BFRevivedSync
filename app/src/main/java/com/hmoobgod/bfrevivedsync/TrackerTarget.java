package com.hmoobgod.bfrevivedsync;

import java.util.regex.*;

/** Accept an explicitly selected tracker, not credentials or arbitrary URLs. */
public final class TrackerTarget {
    private static final Pattern ID=Pattern.compile("[A-Za-z0-9_-]{15,200}");
    private static final Pattern URL=Pattern.compile("https://docs\\.google\\.com/spreadsheets/d/([A-Za-z0-9_-]{15,200})(?:/edit)?(?:\\?[^#\\s]*)?(?:#[^\\s]*)?");
    private TrackerTarget(){}
    static boolean isId(String value) { return value != null && ID.matcher(value).matches(); }
    /** Managed view ID is reserved by the additive setup; never accept a caller-supplied URL or fragment. */
    public static String managedRosterUrl(String approvedId) {
        if(approvedId==null||!ID.matcher(approvedId).matches())throw new IllegalArgumentException("Approved tracker required");
        return "https://docs.google.com/spreadsheets/d/"+approvedId+"/edit#gid=2055";
    }
    public static String managedEquipmentUrl(String approvedId) {
        if(approvedId==null||!ID.matcher(approvedId).matches())throw new IllegalArgumentException("Approved tracker required");
        return "https://docs.google.com/spreadsheets/d/"+approvedId+"/edit#gid=2058";
    }
    public static String parse(String input) {
        if(input==null)throw new IllegalArgumentException("Enter the designated tracker URL or ID");
        String s=input.trim();
        if(ID.matcher(s).matches())return s;
        Matcher m=URL.matcher(s);if(m.matches())return m.group(1);
        throw new IllegalArgumentException("Enter a Google Sheets tracker URL or ID");
    }
}
