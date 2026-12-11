package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;

/** Read-only archive acquisition. The source must expose literal rows, exact
 * tracker/grid identity and positive observed Drive revision. Two independent
 * full scans (including local ZIP readback) detect same-version source edits.
 * A receipt grants no prefix admission, deletion, compaction or write authority. */
final class R161LedgerArchive {
    static final long MAX_BYTES=512L*1024*1024;
    static final int MAX_ROW_BYTES=4*1024*1024;
    static final class Observation {
        final String tracker; final int sheet,rows,cols; final long revision;
        Observation(String tracker,int sheet,int rows,int cols,long revision)throws IOException{
            require(TrackerTarget.isId(tracker)&&sheet>=0&&rows>=1&&rows<=PagedSheetRead.MAX_ROWS&&cols==12&&revision>0,"archive source identity");
            this.tracker=tracker;this.sheet=sheet;this.rows=rows;this.cols=cols;this.revision=revision;
        }
        void same(Observation other)throws IOException{
            require(other!=null&&tracker.equals(other.tracker)&&sheet==other.sheet&&rows==other.rows&&cols==other.cols&&revision==other.revision,"archive source observation moved");
        }
    }
    interface Source {
        Observation inspect()throws IOException;
        // Visitor excludes header; source must independently validate the literal header,
        // all grid bounds and gaps. No filtered/account-specific subset is allowed.
        void scan(PagedSheetRead.Visitor visitor)throws IOException;
    }
    static final class Receipt {
        final Map<String,Object> source;final String sha256;final long bytes;
        Receipt(Map<String,Object> source,String sha256,long bytes){this.source=Collections.unmodifiableMap(new TreeMap<>(source));this.sha256=sha256;this.bytes=bytes;}
    }
    private static byte[] rowBytes(List<String> row)throws IOException{
        require(row!=null&&row.size()==12,"archive literal shape");
        for(String cell:row)require(literal(cell),"archive literal cell");
        byte[] b=encode(row);require(b.length<MAX_ROW_BYTES,"archive row byte cap");return b;
    }
    private static void consume(InputStream in,byte[] expected)throws IOException{
        for(byte b:expected)require(in.read()==(b&255),"archive literal readback mismatch");
    }
    private static Map<String,Object> source(Observation o,R80BulkIndex.HistoryProof proof)throws IOException{
        require(proof.rows()<=o.rows,"archive row count");Map<String,Object> m=new TreeMap<>();
        m.put("tracker",o.tracker);m.put("sheet_id",o.sheet);m.put("revision",o.revision);m.put("rows",proof.rows());m.put("history_sha256",proof.digestHex());return m;
    }
    private static byte[] manifest(Map<String,Object> source){
        Map<String,Object> m=new TreeMap<>();m.put("schema","bf-literal-ledger-archive-v1");m.put("source",source);
        for(String key:Arrays.asList("native_ownership_verified","pending_state_verified","delete_authorized","write_authorized"))m.put(key,false);
        return encode(m);
    }
    static Receipt acquire(File target,Source remote)throws IOException{
        Observation initial=remote.inspect();require(target.createNewFile(),"archive already exists");boolean complete=false;
        try{
            R80BulkIndex.HistoryProof first=new R80BulkIndex.HistoryProof();Map<String,Object> receipt;
            try(FileOutputStream file=new FileOutputStream(target);BufferedOutputStream buf=new BufferedOutputStream(file);ZipOutputStream zip=new ZipOutputStream(buf)){
                zip.setLevel(3);zip.putNextEntry(new ZipEntry("ledger.jsonl"));
                long[] bytes={0};PagedSheetRead.Visitor append=row->{byte[] b=rowBytes(row);bytes[0]+=b.length+1L;require(bytes[0]<=MAX_BYTES,"archive byte cap");zip.write(b);zip.write('\n');};
                append.accept(SheetsSnapshot.HEADER);
                remote.scan(row->{first.observe(row);append.accept(row);});
                initial.same(remote.inspect());receipt=source(initial,first);zip.closeEntry();
                zip.putNextEntry(new ZipEntry("manifest.json"));zip.write(manifest(receipt));zip.closeEntry();zip.finish();zip.flush();buf.flush();file.getFD().sync();
            }
            require(target.length()<=MAX_BYTES,"archive file byte cap");
            initial.same(remote.inspect());R80BulkIndex.HistoryProof second=new R80BulkIndex.HistoryProof();
            try(ZipFile zip=new ZipFile(target)){
                require(zip.size()==2&&zip.getEntry("manifest.json")!=null&&zip.getEntry("ledger.jsonl")!=null,"archive entry coverage");
                try(InputStream m=zip.getInputStream(zip.getEntry("manifest.json"))){consume(m,manifest(receipt));require(m.read()==-1,"archive manifest trailing bytes");}
                try(InputStream in=new BufferedInputStream(zip.getInputStream(zip.getEntry("ledger.jsonl")))){
                    PagedSheetRead.Visitor compare=row->{consume(in,rowBytes(row));require(in.read()=='\n',"archive row terminator");};
                    compare.accept(SheetsSnapshot.HEADER);remote.scan(row->{second.observe(row);compare.accept(row);});require(in.read()==-1,"archive extra rows");
                }
            }
            initial.same(remote.inspect());require(receipt.equals(source(initial,second)),"archive source receipt mismatch");
            MessageDigest hash=sha256();try(InputStream in=new BufferedInputStream(new FileInputStream(target))){byte[] b=new byte[32768];for(int n;(n=in.read(b))!=-1;)hash.update(b,0,n);}
            Receipt result=new Receipt(receipt,R90Fast.hex(hash.digest()),target.length());complete=true;return result;
        }finally{if(!complete&&!target.delete()&&target.exists())throw new IOException("unverified archive cleanup failed");}
    }
}
