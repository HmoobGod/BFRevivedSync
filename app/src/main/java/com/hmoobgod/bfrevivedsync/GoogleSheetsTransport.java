package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

/** Android REST transport, only for the owner's explicitly selected tracker and owned tab.
 * Obtain access tokens from supported Google authorization, never a password or pasted token.
 * Call off the UI thread; caller must prevent concurrent writers to the same sheet. */
public final class GoogleSheetsTransport implements SheetsWriter.Transport,R80BulkIndex.Backend {
    private static final SheetsRateLimit.Window QUOTA = new SheetsRateLimit.Window(
        android.os.SystemClock::elapsedRealtime, System::currentTimeMillis);
    private static final R79BulkUpload.Pacer PACER = new R79BulkUpload.Pacer(android.os.SystemClock::elapsedRealtime,Thread::sleep);
    static void checkQuota() throws SheetsRateLimit { QUOTA.check(); }
    public interface AuthorizedToken { String accessToken() throws IOException; }
    private final String base, spreadsheet, driveFile;
    // Single process, one scope/tracker. Detached before use so failed operations
    // cannot leave a stale index eligible for future publication.
    private static R80BulkIndex cachedIndex;
    private static String cachedTracker;
    private boolean revisionUnavailable;
    private int gets,posts;
    private long getNanos,postNanos,maxNanos;
    private String indexMode="not used";
    static synchronized void clearBulkIndex(){cachedIndex=null;cachedTracker=null;}
    private synchronized R80BulkIndex takeIndex(String scope,long version){
        synchronized(GoogleSheetsTransport.class){
            R80BulkIndex index=cachedIndex;
            boolean match=index!=null&&spreadsheet.equals(cachedTracker)&&scope.equals(index.scope)&&version>0&&index.version()==version;
            clearBulkIndex();
            return match?index:null;
        }
    }
    private void rememberIndex(R80BulkIndex index){
        synchronized(GoogleSheetsTransport.class){cachedIndex=index;cachedTracker=spreadsheet;}
    }
    String metrics(){
        return "History: "+indexMode+". Requests: "+gets+" GET / "+posts+" POST. GET "+(getNanos/1000000)+" ms; POST "+(postNanos/1000000)+" ms; slowest "+(maxNanos/1000000)+" ms.";
    }
    private final AuthorizedToken auth;
    public GoogleSheetsTransport(String approvedTrackerId, AuthorizedToken auth){
        if(approvedTrackerId==null||!approvedTrackerId.matches("[A-Za-z0-9_-]{15,200}"))throw new IllegalArgumentException("Invalid approved tracker ID");
        this.auth=Objects.requireNonNull(auth);
        spreadsheet="https://sheets.googleapis.com/v4/spreadsheets/"+approvedTrackerId;
        driveFile="https://www.googleapis.com/drive/v3/files/"+approvedTrackerId+"?fields=id%2Cversion%2Ctrashed";
        base=rangeUrl("A:L");
    }
    private String rangeUrl(String cells){
        try{return spreadsheet+"/values/"+URLEncoder.encode("'"+SheetsSnapshot.TAB+"'!"+cells,"UTF-8").replace("+","%20");}
        catch(UnsupportedEncodingException e){throw new AssertionError(e);}
    }
    /** Bounded read-only connection check. */
    public List<String> readHeader()throws IOException{
        List<List<String>> rows=readRange("A1:L1");
        return rows.size()==1?rows.get(0):Collections.emptyList();
    }
    @Override public List<List<String>> readOwnedTab()throws IOException{
        List<List<String>> rows=readRange("A:L");
        for(List<String> row:rows)if(row.size()!=SheetsSnapshot.HEADER.size())throw new IOException("Unexpected owned tab row shape");
        return rows;
    }
    @Override public List<List<String>> readForSnapshots(Set<String> ids)throws IOException{
        return PagedSheetRead.scan(gridRows(),ids,(start,end)->readRange("A"+start+":L"+end));
    }
    @Override public void visitOwnedRows(PagedSheetRead.Visitor visitor)throws IOException{
        PagedSheetRead.visit(gridRows(),(start,end)->readRange("A"+start+":L"+end),visitor);
    }
    private long revision()throws IOException{
        if(revisionUnavailable)return -1;
        try{
            JSONObject file=request("GET",driveFile,null);
            if(file.optBoolean("trashed",true)||!driveFile.startsWith("https://www.googleapis.com/drive/v3/files/"+file.optString("id","")+"?"))throw new IOException("Tracker revision identity mismatch");
            long version=Long.parseLong(file.optString("version",""));
            if(version<=0)throw new IOException("Tracker revision unavailable");
            return version;
        }catch(SheetsRateLimit limited){throw limited;}
        catch(IOException|JSONException|NumberFormatException unavailable){revisionUnavailable=true;return -1;}
    }
    @Override public R80BulkIndex readBulkIndex(String scope)throws IOException{
        long before=revision();
        R80BulkIndex cached=takeIndex(scope,before);
        if(cached!=null){
            try{
                if(cached.matchesTail(readRange("A"+cached.lastRow()+":L"))&&revision()==before){
                    // New operation starts with a fresh write counter.
                    cached.resetWrites();
                    indexMode="revision-checked compact index";
                    return cached;
                }
            }catch(SheetsRateLimit limited){throw limited;}
            catch(IOException stale){/* authoritative scan below */}
            before=revision();
        }
        R80BulkIndex index=new R80BulkIndex(scope);
        indexMode="full history scan";
        PagedSheetRead.visit(gridRows(),R80BulkIndex.PAGE,(start,end)->readRange("A"+start+":L"+end),index::observe);
        long after=revision();
        if(before>0&&after>0&&before!=after)throw new IOException("Tracker changed during history scan");
        index.version(before>0&&before==after?after:-1);
        indexMode+=" ("+index.lastRow()+" rows, "+index.fieldCount()+" latest fields)";
        return index;
    }
    @Override public void beginIndexedWrites(R80BulkIndex index)throws IOException{
        if(index.version()>0&&revision()!=index.version())throw new IOException("Tracker changed before publication");
    }
    @Override public void appendIndexed(R80BulkIndex index,List<List<String>> rows)throws IOException{
        R80BulkIndex.appendConfirmed(index,rows,new R80BulkIndex.AppendIO(){
            public String append(List<List<String>> batch)throws IOException{
                JSONObject updates=GoogleSheetsTransport.this.append(batch).optJSONObject("updates");
                if(updates==null)return null;
                String range=SheetsWriter.readbackCells(updates.optString("updatedRange"),batch.size());
                if(range==null||updates.optInt("updatedRows",-1)!=batch.size())return null;
                return range;
            }
            public List<List<String>> read(String cells)throws IOException{return readRange(cells);}
        });
    }
    @Override public void finishBulkIndex(R80BulkIndex index)throws IOException{
        // Cache is an optimization only. Once publication was independently
        // confirmed, a failed optional cache refresh must not claim write failure.
        if(index.version()<=0)return;
        if(index.writes()==0){rememberIndex(index);return;}
        try{
            long after=revision();
            if(R80BulkIndex.accountsFor(index.version(),after,index.writes())&&
                index.matchesTail(readRange("A"+index.lastRow()+":L"))&&revision()==after){
                index.version(after);rememberIndex(index);
            }
        }catch(IOException ignored){clearBulkIndex();}
    }
    private int gridRows()throws IOException{
        try{
            JSONObject meta=request("GET",spreadsheet+"?fields=sheets%28properties%28title%2CgridProperties%28rowCount%2CcolumnCount%29%29%29",null);
            JSONArray sheets=meta.getJSONArray("sheets");int count=-1;
            for(int i=0;i<sheets.length();i++){
                JSONObject p=sheets.getJSONObject(i).getJSONObject("properties");
                if(!SheetsSnapshot.TAB.equals(p.getString("title")))continue;
                if(count!=-1)throw new IOException("Duplicate managed tab");
                JSONObject grid=p.getJSONObject("gridProperties");
                if(grid.getInt("columnCount")<12)throw new IOException("Managed grid too narrow");
                count=grid.getInt("rowCount");
            }
            return count;
        }catch(JSONException e){throw new IOException("Invalid Sheets grid metadata",e);}
    }
    private List<List<String>> readRange(String cells)throws IOException{
        try{
            JSONArray values=request("GET",rangeUrl(cells)+"?valueRenderOption=UNFORMATTED_VALUE&fields=values",null).optJSONArray("values");
            List<List<String>> result=new ArrayList<>();if(values==null)return result;
            for(int i=0;i<values.length();i++){
                JSONArray row=values.getJSONArray(i);List<String> items=new ArrayList<>();
                for(int j=0;j<row.length();j++){Object v=row.get(j);if(!(v instanceof String))throw new IOException("Unexpected non-text cell in owned tab");items.add((String)v);}
                result.add(items);
            }return result;
        }catch(JSONException e){throw new IOException("Invalid Sheets response",e);}
    }
    @Override public void appendRaw(List<List<String>> rows)throws IOException { clearBulkIndex();append(rows); }

    @Override public boolean appendRawAndVerifyRange(List<List<String>> rows)throws IOException {
        clearBulkIndex();
        JSONObject updates=append(rows).optJSONObject("updates");
        if(updates==null||updates.optInt("updatedRows",-1)!=rows.size())return false;
        String cells=SheetsWriter.readbackCells(updates.optString("updatedRange"),rows.size());
        if(cells==null)return false;
        return rows.equals(readRange(cells));
    }

    private JSONObject append(List<List<String>> rows)throws IOException {
        try{
            JSONArray values=new JSONArray();for(List<String> row:rows){if(row.size()!=SheetsSnapshot.HEADER.size())throw new IOException("Invalid export row");JSONArray cells=new JSONArray();for(String s:row)cells.put(s);values.put(cells);}
            JSONObject body=new JSONObject();body.put("majorDimension","ROWS");body.put("values",values);
            return request("POST",base+":append?valueInputOption=RAW&insertDataOption=INSERT_ROWS",body.toString().getBytes(StandardCharsets.UTF_8));
        }catch(JSONException e){throw new IOException("Invalid export payload",e);}
    }
    private JSONObject request(String method,String url,byte[] body)throws IOException,JSONException {
        final long started=System.nanoTime();
        final boolean writing="POST".equals(method);
        if(writing)posts++;else gets++;
        checkQuota();
        PACER.await();
        checkQuota();
        if(body!=null&&body.length>EvidenceStore.LIMIT)throw new IOException("Sheets payload too large");
        String token=auth.accessToken();if(token==null||token.isEmpty()||token.indexOf('\r')>=0||token.indexOf('\n')>=0)throw new IOException("Google authorization required");
        HttpsURLConnection c=(HttpsURLConnection)new URL(url).openConnection();
        try{
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(15000);c.setReadTimeout(120000);c.setRequestMethod(method);
            c.setRequestProperty("Authorization","Bearer "+token);c.setRequestProperty("Accept","application/json");
            c.setRequestProperty("Accept-Encoding","gzip");c.setRequestProperty("User-Agent","BFRevivedSync (gzip)");
            if(body!=null){c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json; charset=utf-8");c.setFixedLengthStreamingMode(body.length);try(OutputStream out=c.getOutputStream()){out.write(body);}}
            int code=c.getResponseCode();
            if(code==429)throw QUOTA.record(c.getHeaderField("Retry-After"));
            if(code<200||code>=300)throw new IOException("Sheets request failed (HTTP "+code+")");
            try(InputStream raw=c.getInputStream();InputStream in="gzip".equalsIgnoreCase(c.getContentEncoding())?new java.util.zip.GZIPInputStream(raw):raw;ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(out.size()+n>EvidenceStore.LIMIT)throw new PagedSheetRead.TooLarge();out.write(buf,0,n);}return new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));
            }
        }finally{
            c.disconnect();
            long elapsed=System.nanoTime()-started;
            if(writing)postNanos+=elapsed;else getNanos+=elapsed;
            maxNanos=Math.max(maxNanos,elapsed);
        }
    }
}
