package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.util.*;

/** Fictional ledger. Emit exact Java pointer and metadata for Python suffix parity. */
public final class R193LedgerAnchorTest {
    static int checks;
    static final String TRACKER="fictional-tracker-193";
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);checks++;}
    static Map<String,Object> anchor(R80BulkIndex index)throws IOException {
        index.projectionProof(R88Projection.digest(index.projection()));
        Map<String,List<List<String>>> legacy=AiInventorySnapshot.verifiedTables(index);
        Map<String,List<List<String>>> tables=AiInventorySnapshot.foregroundTables(index);
        check(tables.size()==8,"eight tables");
        for(String name:AiStagePlan.NAMES)if(!name.equals("Metadata"))check(legacy.get(name).equals(tables.get(name)),"other table unchanged");
        List<List<String>> m=tables.get("Metadata");
        check(m.size()==legacy.get("Metadata").size()+3,"six extra cells");
        check(m.contains(Arrays.asList("ledger_row_count",Integer.toString(index.lastRow())))&&m.contains(Arrays.asList("ledger_history_sha256",index.historyDigestHex())),"exact endpoint");
        check(!legacy.get("Metadata").contains(Arrays.asList("ledger_anchor_schema","bf-ordered-history-v1")),"legacy recovery shape unchanged");
        String generation="fixture-"+index.version();List<AiStagePlan.Grid> grids=new ArrayList<>();
        grids.add(new AiStagePlan.Grid(99,1,1,"pointer"));grids.add(new AiStagePlan.Grid(1,200000,12,"manual"));
        Map<String,Integer> targets=new TreeMap<>();int id=20000;
        for(String name:AiStagePlan.NAMES){List<List<String>> rows=tables.get(name);targets.put(name,id);grids.add(new AiStagePlan.Grid(id++,rows.size(),rows.get(0).size(),"stage:"+generation));}
        AiStagePlan plan=AiStagePlan.foreground(tables,grids,targets,99,"",generation,AiStageJson.digest(index.encodeCheckpoint(TRACKER)),index.version(),index.version());
        List<Object> rawGrids=new ArrayList<>();for(AiStagePlan.Grid g:grids)rawGrids.add(Arrays.asList(g.id,g.rows,g.cols,g.owner));
        Map<String,Object> out=new TreeMap<>();out.put("pointer",plan.pointer.rows.get(0).get(0));out.put("metadata",m);out.put("grids",rawGrids);out.put("revision",index.version());return out;
    }
    public static void main(String[] args)throws Exception {
        List<List<String>> base=R190ChangeIndexTest.capture(100,"150",2);
        List<List<String>> suffix=R190ChangeIndexTest.capture(101,"151",3);
        List<List<String>> all=new ArrayList<>(base);all.addAll(suffix);
        R80BulkIndex a=R190ChangeIndexTest.index(base,10),b=R190ChangeIndexTest.index(all,11);
        Map<String,Object> report=new TreeMap<>();report.put("prior",anchor(a));report.put("end",anchor(b));report.put("suffix",suffix);report.put("tracker",TRACKER);
        check(a.lastRow()+suffix.size()==b.lastRow(),"physical rows include header");
        if(args.length>0)try(OutputStream out=new FileOutputStream(args[0])){out.write(AiStageJson.encode(report));}
        System.out.println("R193 "+checks+" Java assertions PASS; "+a.lastRow()+" prefix rows; "+suffix.size()+" suffix rows; 6 additional metadata cells per generation.");
    }
}
