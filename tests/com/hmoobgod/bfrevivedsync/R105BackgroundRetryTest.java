package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.*;
import javax.net.ssl.SSLHandshakeException;

final class R105BackgroundRetryTest {
    static int checks;
    static void check(boolean ok,String label){checks++;if(!ok)throw new AssertionError(label);}
    public static void main(String[] args)throws Exception{
        for(int code:new int[]{502,503,504}){
            SheetsTransientFailure failure=new SheetsTransientFailure(code);
            check(SheetsTransientFailure.retryable(failure),"typed HTTP unavailable");
            check(failure.status==code && failure.getMessage().equals("Sheets request failed (HTTP "+code+")"),"fixed safe status");
        }
        for(IOException failure:new IOException[]{new SocketTimeoutException(),new ConnectException(),new NoRouteToHostException(),new SocketException(),new UnknownHostException()}){
            check(SheetsTransientFailure.retryable(failure),"network transport retry");
        }
        for(int code:new int[]{400,401,403,404,409,429,500,501,505}){
            check(!SheetsTransientFailure.unavailable(code),"non-allowlisted HTTP");
            check(!SheetsTransientFailure.retryable(new IOException("Sheets request failed (HTTP "+code+")")),"no message-based retry");
            boolean refused=false;
            try{new SheetsTransientFailure(code);}catch(IllegalArgumentException expected){refused=true;}
            check(refused,"non-allowlisted status cannot be typed transient");
        }
        for(IOException failure:new IOException[]{new SSLHandshakeException("certificate"),new InterruptedIOException(),new IOException("Background publication stopped before the next request"),new IOException("revision changed"),new IOException("literal readback mismatch"),new IOException("Sheets request failed (HTTP 503)"),new IOException("conflict",new SocketException())}){
            check(!SheetsTransientFailure.retryable(failure),"fail closed");
        }
        System.out.println(checks+" R105 background transport retry assertions passed");
    }
}
