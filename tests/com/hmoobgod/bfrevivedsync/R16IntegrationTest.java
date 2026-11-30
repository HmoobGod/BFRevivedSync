package com.hmoobgod.bfrevivedsync;
import java.util.*;
public final class R16IntegrationTest {
    static int n; static void check(boolean b){if(!b)throw new AssertionError("check "+n);n++;}
    public static void main(String[] args){
        String id="synthetic_tracker_12345",other="different_tracker_12345";
        List<String> scopes=Collections.singletonList(TrackerGrant.SCOPE);
        check(TrackerGrant.allowed(id,scopes,id,true));check(!TrackerGrant.allowed(id,scopes,null,true));check(!TrackerGrant.allowed(id,scopes,other,true));check(!TrackerGrant.allowed(id,scopes,id+","+other,true));check(!TrackerGrant.allowed(id,scopes," "+id,true));check(!TrackerGrant.allowed(id,Arrays.asList(TrackerGrant.SCOPE,"https://www.googleapis.com/auth/drive"),id,true));check(!TrackerGrant.allowed(id,Collections.emptyList(),id,true));check(!TrackerGrant.allowed(null,scopes,id,true));check(!TrackerGrant.allowed("https://docs.google.com/spreadsheets/d/"+id+"/edit",scopes,id,true));check(TrackerGrant.allowed(id,scopes,null,false));check(!TrackerGrant.allowed(id,scopes,other,false));
        String tag="android-v14",page=ReleasePolicy.PAGE+"/tag/"+tag,digest="sha256:"+String.join("",Collections.nCopies(64,"a"));
        check(ReleasePolicy.version(tag)==14);check(ReleasePolicy.version("android-v2147483648")==-1);check(ReleasePolicy.version("android-v014")==-1);check(ReleasePolicy.version("v14")==-1);
        check(ReleasePolicy.eligible(13,tag,false,false,page,ReleasePolicy.ASSET,digest,1000));check(!ReleasePolicy.eligible(14,tag,false,false,page,ReleasePolicy.ASSET,digest,1000));check(!ReleasePolicy.eligible(13,tag,true,false,page,ReleasePolicy.ASSET,digest,1000));check(!ReleasePolicy.eligible(13,tag,false,true,page,ReleasePolicy.ASSET,digest,1000));check(!ReleasePolicy.eligible(13,tag,false,false,"https://example.com",ReleasePolicy.ASSET,digest,1000));check(!ReleasePolicy.eligible(13,tag,false,false,page,"debug.apk",digest,1000));check(!ReleasePolicy.eligible(13,tag,false,false,page,ReleasePolicy.ASSET,"",1000));check(!ReleasePolicy.eligible(13,tag,false,false,page,ReleasePolicy.ASSET,digest,0));check(!ReleasePolicy.eligible(13,tag,false,false,page,ReleasePolicy.ASSET,digest,101L*1024*1024));
        String list="/my-summoner/list-fixture",a="/my-summoner/a",b="/my-summoner/b";List<String> paths=Arrays.asList(a,b),labels=Arrays.asList("A","B");
        GuidedUnitCollection c=new GuidedUnitCollection(list,paths,labels);check(c.nextPath().equals(a));check(c.listPath().equals(list));c.fail(a);check(c.nextPath().equals(b));Map<String,String> fields=new HashMap<>();for(String k:GuidedUnitCollection.CORE)fields.put(k,"1");check(c.accept(b,fields));check(c.nextPath().equals(a));check(c.accept(a,fields));check(c.nextPath()==null);c.invalidate();check(c.listPath()==null);check(c.nextPath()==null);GuidedUnitCollection changed=new GuidedUnitCollection(list,paths,labels);check(!changed.compare(list,paths,Arrays.asList("B","A")));check(changed.nextPath()==null);
        System.out.println(n+"/"+n+" R16 integration policy checks PASS");
    }
}
