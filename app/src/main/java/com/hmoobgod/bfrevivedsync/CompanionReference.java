package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;

/** Local reference only. No writes to observations, no network, no third-party code execution. */
public final class CompanionReference {
    public static final String VERSION="5.6.110", PIN="2d790319c8c165ca5abe183f18cefa7d467787407a272e996e90a47f2e5e9dab";
    public static final long SIZE=185588014L;
    public interface Decoder { CompanionReference decode(byte[] version,byte[] units,byte[] items)throws IOException; }
    private final Map<String,Map<String,Entry>> byId=new HashMap<>();
    private final Map<String,Map<String,List<Entry>>> byName=new HashMap<>();
    private int count;
    public CompanionReference(){for(String c:Arrays.asList("UNITS","SPHERES","ITEMS")){byId.put(c,new HashMap<>());byName.put(c,new HashMap<>());}}
    static boolean safe(String s){return s!=null&&s.length()<=256&&!s.isEmpty()&&s.equals(s.trim())&&!s.matches("(?is).*(?:https?:|www\\.|/my-summoner|[\\p{Cntrl}]).*");}
    static final class Entry {
        final String id,name,kind,rarity;
        Entry(String id,String name,String kind,String rarity){this.id=id;this.name=name;this.kind=kind;this.rarity=rarity;}
        String display(){return name+" (#"+id+", catalog rarity "+rarity+(kind.isEmpty()?"":", "+kind)+")";}
    }
    void add(String cat,String id,String name,String kind,String rarity)throws IOException{
        if(name!=null)name=name.replaceAll("^[\\p{Z}\\s]+|[\\p{Z}\\s]+$", "");
        if(!byId.containsKey(cat)||id==null||!id.matches("[1-9][0-9]{0,9}")||!safe(name)||kind==null||(!kind.isEmpty()&&!safe(kind))||rarity==null||!rarity.matches("[0-8]")||count>=10000)throw new IOException("reference shape");
        Entry e=new Entry(id,name,kind,rarity);
        if(byId.get(cat).putIfAbsent(id,e)!=null)throw new IOException("duplicate catalog ID");
        byName.get(cat).computeIfAbsent(name,k->new ArrayList<>()).add(e);count++;
    }
    /** Exact single-name lookup, used only as a provisional catalog candidate. */
    public String unitIdForExactName(String name){
        if(!safe(name))return null;List<Entry> entries=byName.get("UNITS").getOrDefault(name,Collections.emptyList());
        return entries.size()==1?entries.get(0).id:null;
    }
    String unitIdForTemplate(String name,String rarity,String element){
        if(!safe(name)||rarity==null||element==null)return null;
        String id=null;for(Entry e:byName.get("UNITS").getOrDefault(name,Collections.emptyList()))if(rarity.equals(e.rarity)&&element.equalsIgnoreCase(e.kind)){if(id!=null)return null;id=e.id;}return id;
    }
    public String unitNameForId(String id){Entry e=byId.get("UNITS").get(id);return e==null?null:e.name;}
    public int size(){return count;}
    public int size(String cat){return byId.get(cat).size();}
    static String hex(byte[] bytes){StringBuilder s=new StringBuilder();for(byte b:bytes)s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();}
    interface AbilityDecoder { CompanionReference decode(byte[] v,byte[] u,byte[] i,byte[] details)throws IOException; }
    static CompanionReference loadWithAbilities(InputStream input,File cacheDir,AbilityDecoder decoder)throws IOException{
        return loadPinned(input,cacheDir,null,SIZE,PIN,decoder);
    }
    public static CompanionReference load(InputStream input,File cacheDir,Decoder decoder)throws IOException{
        return loadPinned(input,cacheDir,decoder,SIZE,PIN);
    }
    static CompanionReference loadPinned(InputStream input,File cacheDir,Decoder decoder,long size,String pin)throws IOException{
        return loadPinned(input,cacheDir,decoder,size,pin,null);
    }
    private static CompanionReference loadPinned(InputStream input,File cacheDir,Decoder decoder,long size,String pin,AbilityDecoder ability)throws IOException{
        File temp=File.createTempFile("companion-reference-",".apk",cacheDir);
        try{
            MessageDigest digest=MessageDigest.getInstance("SHA-256");long total=0;
            try(OutputStream out=new FileOutputStream(temp)){
                byte[] buf=new byte[65536];int n;
                while((n=input.read(buf))!=-1){if(n==0)throw new IOException("empty read");total+=n;if(total>size)throw new IOException("APK size mismatch");digest.update(buf,0,n);out.write(buf,0,n);}
            }
            if(total!=size||!pin.equals(hex(digest.digest())))throw new IOException("APK hash mismatch");
            try(ZipFile zip=new ZipFile(temp)){
                if(ability!=null)return ability.decode(member(zip,"version"),member(zip,"units"),member(zip,"items"),member(zip,"details"));
                return decoder.decode(member(zip,"version"),member(zip,"units"),member(zip,"items"));
            }
        }catch(NoSuchAlgorithmException e){throw new IOException("SHA256 unavailable",e);}
        finally{if(!temp.delete())temp.deleteOnExit();}
    }
    private static byte[] member(ZipFile zip,String name)throws IOException{
        int limit="details".equals(name)?3_723_076:2_000_000;
        String path="assets/www/data/"+name+".json";ZipEntry found=null;Enumeration<? extends ZipEntry> entries=zip.entries();
        while(entries.hasMoreElements()){ZipEntry e=entries.nextElement();if(path.equals(e.getName())){if(found!=null)throw new IOException("duplicate member");found=e;}}
        if(found==null||found.isDirectory()||found.getSize()<1||found.getSize()>limit)throw new IOException("catalog member bounds");
        try(InputStream in=zip.getInputStream(found);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(n==0||out.size()+n>limit)throw new IOException("catalog member limit");out.write(b,0,n);}
            byte[] data=out.toByteArray();CRC32 crc=new CRC32();crc.update(data);if(data.length!=found.getSize()||crc.getValue()!=found.getCrc())throw new IOException("catalog member CRC");return data;
        }
    }
    private static final class Observed {
        final String cat,rec;final Map<String,Set<String>> fields=new HashMap<>();
        Observed(String c,String r){cat=c;rec=r;}
        Set<String> values(String k){return fields.getOrDefault(k,Collections.emptySet());}
        String one(String k){Set<String> s=values(k);return s.size()==1?s.iterator().next():null;}
    }
    public static final class Match {
        public final String status,record,category,reference;
        Match(Observed o,String status,Entry e){this.status=status;record=o.rec;category=o.cat;reference=e==null?"":e.display();}
    }
    /** Takes existing immutable observation rows. No changes to rows or snapshot identifiers. */
    public List<Match> matches(List<List<String>> rows){
        Map<List<String>,Observed> groups=new LinkedHashMap<>();
        for(List<String> r:rows){
            if(r==null||r.size()!=12||!byId.containsKey(r.get(2))||!"UNVERIFIED".equals(r.get(1))||!"PROVISIONAL_PARTIAL".equals(r.get(4))||!"MY_SUMMONER_RENDERED_PROVISIONAL".equals(r.get(10))||!"PROVISIONAL_FIELD".equals(r.get(11))||!r.get(5).matches("observation-[1-9][0-9]{0,8}"))continue;
            String cat=r.get(2),field=r.get(7),value=r.get(8);
            if(!Arrays.asList("name","catalog_unit_id","catalog_item_id","catalog_match_source").contains(field)||!safe(value))continue;
            List<String> key=Arrays.asList(r.get(0),r.get(1),cat,r.get(5));
            Observed o=groups.computeIfAbsent(key,k->new Observed(cat,r.get(5)));o.fields.computeIfAbsent(field,k->new HashSet<>()).add(value);
        }
        List<Match> out=new ArrayList<>();for(Observed o:groups.values()){
            String idKey="UNITS".equals(o.cat)?"catalog_unit_id":"catalog_item_id";
            if(o.values(idKey).isEmpty()&&o.values("name").isEmpty())continue;
            if(o.values(idKey).size()>1||o.values("name").size()>1||o.values("catalog_match_source").size()>1){out.add(new Match(o,"CONFLICT",null));continue;}
            String id=o.one(idKey),name=o.one("name"),source=o.one("catalog_match_source");
            if(id!=null){Entry e=byId.get(o.cat).get(id);if(e==null){out.add(new Match(o,"UNMATCHED",null));continue;}
                if(name!=null&&!name.equals(e.name)){out.add(new Match(o,"CONFLICT",null));continue;}
                boolean link="UNITS".equals(o.cat)||"VISIBLE_PUBLIC_ITEM_LINK".equals(source);
                out.add(new Match(o,link?"CATALOG_ID_CANDIDATE":"CATALOG_LABEL_ID_CANDIDATE",e));
            }else if(name!=null&&!"UNITS".equals(o.cat)){
                List<Entry> candidates=byName.get(o.cat).getOrDefault(name,Collections.emptyList());
                out.add(new Match(o,candidates.size()==1?"UNIQUE_NAME_CANDIDATE":candidates.isEmpty()?"UNMATCHED":"AMBIGUOUS_NAME",candidates.size()==1?candidates.get(0):null));
            }else out.add(new Match(o,"UNMATCHED",null));
        }return Collections.unmodifiableList(out);
    }
    public String preview(List<List<String>> rows){
        List<Match> matches=matches(rows);int linked=0,shown=0;StringBuilder b=new StringBuilder();
        for(Match m:matches){if(!m.reference.isEmpty())linked++;if(shown++<20)b.append("\n").append(m.record).append(": ").append(m.status).append(m.reference.isEmpty()?"":" — "+m.reference);}
        return "\n\nPrivate Companion "+VERSION+" reference (not owned data; no export): "+linked+" / "+matches.size()+" eligible observations matched."+b+(matches.size()>20?"\nMore matches omitted from preview.":"");
    }
}
