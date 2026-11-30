package com.hmoobgod.bfrevivedsync;

import java.util.*;

/** In-memory route observations only. Never an account or copy identity or a SyncCoordinator source. */
public final class GuidedUnitCollection {
    public static final List<String> CORE=Collections.unmodifiableList(Arrays.asList("hp","atk","def","rec","cost","level"));
    private final String listPath;
    private final Map<String,String> entries;
    private final Map<String,Map<String,String>> observed=new LinkedHashMap<>();
    private final Set<String> failed=new HashSet<>();
    private boolean active=true, changed=false;
    private int comparisons=0;
    public GuidedUnitCollection(String listPath,List<String> paths,List<String> labels){
        if(!validListPath(listPath))throw new IllegalArgumentException("list path");
        this.listPath=listPath;entries=manifest(listPath,paths,labels);
    }
    static boolean validListPath(String path){return path!=null&&path.matches("/my-summoner/[A-Za-z0-9_./-]{0,512}")&&!path.contains("//")&&!Arrays.asList(path.split("/",-1)).contains(".")&&!Arrays.asList(path.split("/",-1)).contains("..");}
    private static Map<String,String> manifest(String list,List<String> paths,List<String> labels){
        if(paths==null||labels==null||paths.isEmpty()||paths.size()>2500||paths.size()!=labels.size())throw new IllegalArgumentException("manifest size");
        Map<String,String> result=new LinkedHashMap<>();int total=0;
        for(int i=0;i<paths.size();i++){
            String path=paths.get(i),label=labels.get(i);
            if(!validListPath(path)||path.equals("/my-summoner/")||path.equals(list)||label==null||label.trim().isEmpty()||label.length()>512||result.containsKey(path))throw new IllegalArgumentException("manifest entry");
            total+=label.length();if(total>250000)throw new IllegalArgumentException("manifest text");result.put(path,label);
        }return Collections.unmodifiableMap(result);
    }
    public boolean isList(String path){return listPath.equals(path);}
    public boolean isKnown(String path){return entries.containsKey(path);}
    public boolean active(){return active;}
    public boolean changed(){return changed;}
    public int size(){return entries.size();}
    public int captured(){return observed.size();}
    public int failed(){return failed.size();}
    public int comparisons(){return comparisons;}
    public boolean needs(String path){return active&&isKnown(path)&&!observed.containsKey(path);}
    public void invalidate(){changed=true;active=false;}
    public void cancel(){active=false;observed.clear();failed.clear();}
    public boolean compare(String path,List<String> paths,List<String> labels){
        if(!active)return false;
        if(!isList(path)||!entries.keySet().equals(manifest(path,paths,labels).keySet())){changed=true;active=false;return false;}
        comparisons++;return true;
    }
    public void fail(String path){if(needs(path))failed.add(path);}
    public boolean accept(String path,Map<String,String> fields){
        if(!needs(path)||fields==null||!fields.keySet().equals(new HashSet<>(CORE)))return false;
        for(String key:CORE){String v=fields.get(key);String grammar=key.equals("level")?"(?i:MAX|[0-9]{1,4})":"(?:[0-9]{1,3}(?:,[0-9]{3}){1,3}|[0-9]{1,12})";if(v==null||!v.matches(grammar))return false;}
        observed.put(path,Collections.unmodifiableMap(new LinkedHashMap<>(fields)));failed.remove(path);return true;
    }
    public String summary(){return "Guided unit collection R14\nCandidate routes: "+size()+"\nCaptured details: "+captured()+"\nUncaptured routes with errors: "+failed()+"\nMatching list comparisons: "+comparisons()+"\nCollection: "+(changed?"list changed; stopped":active?"active":"stopped")+"\nRoute identifiers are provisional. No inventory saved or uploaded.";}
    public String preview(){StringBuilder out=new StringBuilder();int i=0;for(Map.Entry<String,String> row:entries.entrySet()){
        out.append(++i).append(". ").append(row.getValue());Map<String,String> fields=observed.get(row.getKey());
        if(fields!=null)for(String k:CORE)out.append("\n  ").append(k).append(": ").append(fields.get(k));else out.append(failed.contains(row.getKey())?" — retry opening":" — not captured");out.append("\n\n");
    }return out.toString();}
}
