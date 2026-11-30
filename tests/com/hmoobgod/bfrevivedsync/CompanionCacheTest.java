package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;

public final class CompanionCacheTest {
    private static int checks;
    private static void ok(boolean b){if(!b)throw new AssertionError("check "+(checks+1));checks++;}
    interface Action {void run()throws IOException;}
    private static void rejects(Action a)throws IOException{try{a.run();throw new AssertionError("accepted invalid cache");}catch(IOException expected){ok(true);}}
    private static String hash(byte[] b)throws Exception{return CompanionReference.hex(MessageDigest.getInstance("SHA-256").digest(b));}
    private static byte[] change(byte[] b,int n){byte[] c=b.clone();c[n]^=1;return c;}
    public static void main(String[] args)throws Exception{
        byte[] v={1},u={2,3},i={4,5,6};
        CompanionCache.Codec codec=new CompanionCache.Codec(new int[]{1,2,3},new String[]{hash(v),hash(u),hash(i)});
        byte[] data=codec.pack(v,u,i);ok(data.length==22);ok(Arrays.equals(data,codec.pack(v,u,i)));
        CompanionReference.Decoder decode=(a,b,c)->{if(!Arrays.equals(a,v)||!Arrays.equals(b,u)||!Arrays.equals(c,i))throw new IOException("fixture");return new CompanionReference();};
        ok(codec.restore(data,decode).size()==0);
        rejects(()->codec.restore(null,decode));rejects(()->codec.restore(new byte[CompanionCache.LIMIT+1],decode));
        rejects(()->codec.restore(change(data,0),decode));rejects(()->codec.restore(change(data,7),decode));rejects(()->codec.restore(change(data,8),decode));rejects(()->codec.restore(change(data,13),decode));rejects(()->codec.restore(change(data,21),decode));
        rejects(()->codec.restore(Arrays.copyOf(data,data.length-1),decode));rejects(()->codec.restore(Arrays.copyOf(data,data.length+1),decode));
        rejects(()->codec.pack(v,u,new byte[3]));rejects(()->codec.pack(v,u,new byte[2]));rejects(()->CompanionCache.pack(v,u,i));
        rejects(()->codec.restore(data,(a,b,c)->{throw new IOException("decoder rejected");}));
        ok(codec.restore(data,decode).size()==0);
        if(args.length==1){try(ZipFile zip=new ZipFile(args[0])){
            byte[][] m=new byte[3][];String[] names={"version","units","items"};
            for(int n=0;n<3;n++){try(InputStream in=zip.getInputStream(zip.getEntry("assets/www/data/"+names[n]+".json"));ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buf=new byte[8192];int k;while((k=in.read(buf))!=-1)out.write(buf,0,k);m[n]=out.toByteArray();}}
            byte[] packed=CompanionCache.pack(m[0],m[1],m[2]);ok(packed.length==1544529);
            ok(CompanionCache.restore(packed,(a,b,c)->{ok(Arrays.equals(a,m[0]));ok(Arrays.equals(b,m[1]));ok(Arrays.equals(c,m[2]));return new CompanionReference();}).size()==0);
            rejects(()->CompanionCache.restore(change(packed,100),decode));
        }}
        System.out.println("CompanionCache checks passed: "+checks);
    }
}
