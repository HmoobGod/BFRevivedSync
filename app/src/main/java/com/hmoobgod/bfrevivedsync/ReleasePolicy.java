package com.hmoobgod.bfrevivedsync;
/** Metadata-only check; never downloads or installs an APK. */
public final class ReleasePolicy {
    public static final String API="https://api.github.com/repos/HmoobGod/BFRevivedSync/releases/latest";
    public static final String PAGE="https://github.com/HmoobGod/BFRevivedSync/releases";
    public static final String ASSET="BF-Revived-Sync.apk";
    private ReleasePolicy(){}
    public static int version(String tag){
        if(tag==null||!tag.matches("android-v[1-9][0-9]{0,9}"))return -1;
        try{int v=Integer.parseInt(tag.substring(9));return v<=2100000000?v:-1;}catch(NumberFormatException e){return -1;}
    }
    public static boolean eligible(int current,String tag,boolean draft,boolean prerelease,String page,String asset,String digest,long size){
        return !draft&&!prerelease&&version(tag)>current&&current>0&&page!=null&&page.equals(PAGE+"/tag/"+tag)&&ASSET.equals(asset)&&digest!=null&&digest.matches("sha256:[0-9a-f]{64}")&&size>0&&size<=100L*1024*1024;
    }
}
