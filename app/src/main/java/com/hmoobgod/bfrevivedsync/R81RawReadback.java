package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.*;

/** Exact RAW literal verification; receipt digests contain no raw account fields. */
final class R81RawReadback {
    static final int RAW_TIMEOUT_MS=15000, ALTERNATE_TIMEOUT_MS=20000;
    static final class Range {
        final int first,last;
        Range(String cells)throws IOException{this(cells,false);}
        Range(String cells,boolean header)throws IOException{this(cells,header,false);}
        Range(String cells,boolean header,boolean history)throws IOException{
            if(header&&history)throw new IOException("Invalid raw verification range");
            if(header&&!"A1:L1".equals(cells))throw new IOException("Invalid raw header range");
            Matcher m=Pattern.compile("A([1-9][0-9]{0,6}):L([1-9][0-9]{0,6})").matcher(cells);
            if(!m.matches())throw new IOException("Invalid raw verification range");
            first=Integer.parseInt(m.group(1));last=Integer.parseInt(m.group(2));
            if(first<(header||history?1:2)||last<first||last>PagedSheetRead.MAX_ROWS||last-first+1>(history?R85HistoryRead.RAW_PAGE:R79BulkUpload.MAX_ROWS))
                throw new IOException("Invalid raw verification range");
        }
        int count(){return last-first+1;}
    }
    /** GridData is positional. An omitted blank cell is normalized to an empty
     * string, never to an absent row or a formula/number/bool. */
    static List<List<String>> normalize(Range range,int startRow,int startColumn,List<List<String>> rows)throws IOException{
        if(startRow!=range.first-1||startColumn!=0||rows==null||rows.size()>range.count())throw new IOException("Invalid raw grid position");
        List<List<String>> result=new ArrayList<>();
        for(List<String> row:rows){
            if(row==null||row.size()>12)throw new IOException("Invalid raw grid shape");
            List<String> padded=new ArrayList<>(row);
            for(String value:padded)if(value==null)throw new IOException("Unexpected nonliteral raw cell");
            while(padded.size()<12)padded.add("");
            result.add(Collections.unmodifiableList(padded));
        }
        // Google omits trailing empty rows. Do not fabricate a complete range.
        while(!result.isEmpty()){
            boolean empty=true;
            for(String cell:result.get(result.size()-1))if(!cell.isEmpty()){empty=false;break;}
            if(!empty)break;
            result.remove(result.size()-1);
        }
        return result;
    }
    static List<List<String>> alternate(List<List<String>> rows)throws IOException{
        // FORMULA rendering exposes formula source instead of computed values.
        // Reject ambiguous leading '=' values on this fallback; raw is required.
        for(List<String> row:rows)for(String value:row)if(value==null||value.startsWith("="))throw new IOException("Unexpected nonliteral raw cell");
        return rows;
    }
    static String digest(List<List<String>> rows)throws IOException{
        try{
            MessageDigest md=MessageDigest.getInstance("SHA-256");
            ByteArrayOutputStream buf=new ByteArrayOutputStream();
            DataOutputStream out=new DataOutputStream(buf);
            out.writeInt(rows.size());
            for(List<String> row:rows){
                if(row.size()!=12)throw new IOException("Invalid raw grid shape");
                for(String value:row){if(value==null)throw new IOException("Unexpected nonliteral raw cell");byte[] b=value.getBytes(StandardCharsets.UTF_8);out.writeInt(b.length);out.write(b);}
            }
            out.flush();byte[] hash=md.digest(buf.toByteArray());
            StringBuilder hex=new StringBuilder();for(byte b:hash)hex.append(String.format(Locale.ROOT,"%02x",b&255));return hex.toString();
        }catch(java.security.NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
    static final class Receipt {
        final String cells,hash;
        Receipt(String cells,String hash)throws IOException{
            new Range(cells);
            if(hash==null||!hash.matches("[0-9a-f]{64}"))throw new IOException("Invalid pending receipt");
            this.cells=cells;this.hash=hash;
        }
        static Receipt decode(String value)throws IOException{
            String[] fields=value.split("\\|",-1);
            if(fields.length!=2)throw new IOException("Invalid pending receipt");
            return new Receipt(fields[0],fields[1]);
        }
        String encode(){return cells+"|"+hash;}
        boolean matches(List<List<String>> rows)throws IOException{return rows.size()==new Range(cells).count()&&hash.equals(digest(rows));}
    }
    interface Journal {
        String load()throws IOException;
        void save(String value)throws IOException;
        void clear()throws IOException;
    }
    interface Reader {List<List<String>> read(String cells)throws IOException;}
    static boolean recover(Journal journal,Reader raw,Reader fallback)throws IOException{
        String pending=journal.load();if(pending==null)return false;
        Receipt receipt=Receipt.decode(pending);
        List<List<String>> rows;
        try{rows=raw.read(receipt.cells);}
        catch(java.net.SocketTimeoutException timeout){rows=fallback.read(receipt.cells);}
        if(!receipt.matches(rows))throw new IOException("Pending append receipt not confirmed");
        journal.clear();return true;
    }
}
