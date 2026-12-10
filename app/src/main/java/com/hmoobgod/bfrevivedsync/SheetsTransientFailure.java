package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

/** A retryable transport failure is NOT proof a write was rejected.
 * Only a later journal reconciliation can establish the remote outcome. */
final class SheetsTransientFailure extends IOException {
    final int status;
    final boolean hasRetryAfter;
    static boolean unavailable(int status) { return status==502 || status==503 || status==504; }
    SheetsTransientFailure(int status) {
        this(status, false);
    }
    SheetsTransientFailure(int status, boolean hasRetryAfter) {
        super("Sheets request failed (HTTP "+status+")");
        if(!unavailable(status))throw new IllegalArgumentException("Not a transient HTTP status");
        this.status=status;
        this.hasRetryAfter=hasRetryAfter;
    }
    static boolean retryable(IOException failure) {
        // Do not walk arbitrary cause chains or parse messages: proof conflicts,
        // authentication, TLS errors and cancellation remain fail-closed.
        return failure instanceof SheetsTransientFailure || failure instanceof SocketTimeoutException
            || failure instanceof SocketException || failure instanceof UnknownHostException;
    }
}
