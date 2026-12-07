package com.hmoobgod.bfrevivedsync;
final class R90Fast {
    private R90Fast(){}
    static boolean id(String s){return digits(s,32,false);}
    static boolean whole(String s){return digits(s,16,true);}
    private static boolean digits(String s,int max,boolean zero){
        if(s==null||s.isEmpty()||s.length()>max)return false;
        if(s.charAt(0)=='0')return zero&&s.length()==1;
        for(int i=0;i<s.length();i++)if(s.charAt(i)<'0'||s.charAt(i)>'9')return false;
        return true;
    }
    static boolean bulkId(String s){return s!=null&&s.startsWith("bulk-")&&id(s.substring(5));}
    static String hex(byte[] bytes){char[] out=new char[bytes.length*2];String alphabet="0123456789abcdef";for(int i=0;i<bytes.length;i++){int x=bytes[i]&255;out[2*i]=alphabet.charAt(x>>>4);out[2*i+1]=alphabet.charAt(x&15);}return new String(out);}
}
