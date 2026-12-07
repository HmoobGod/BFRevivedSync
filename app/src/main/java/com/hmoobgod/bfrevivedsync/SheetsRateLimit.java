package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** A Sheets HTTP 429 stops publication and any immediate verification request. */
final class SheetsRateLimit extends IOException {
    private static final long DEFAULT_PAUSE_MILLIS = 60_000;

    final long remainingSeconds;

    private SheetsRateLimit(long remainingMillis) {
        super("Google Sheets rate limit");
        remainingSeconds = remainingMillis / 1000 + (remainingMillis % 1000 == 0 ? 0 : 1);
    }

    String status() {
        if (remainingSeconds == 0) return "Google Sheets rate limited the operation. Retry manually.";
        return "Google Sheets rate limited the operation. Wait " + remainingSeconds + (remainingSeconds == 1 ? " second" : " seconds") + " before retrying.";
    }

    private static long delayMillis(String retryAfter, long wallNow) {
        if (retryAfter == null) return DEFAULT_PAUSE_MILLIS;
        String value = retryAfter.trim();
        if (value.matches("[0-9]+")) {
            try {
                long seconds = Long.parseLong(value);
                return seconds > Long.MAX_VALUE / 1000 ? Long.MAX_VALUE : seconds * 1000;
            } catch (NumberFormatException overflow) {
                return Long.MAX_VALUE;
            }
        }
        SimpleDateFormat format = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US);
        format.setLenient(false);
        format.setTimeZone(TimeZone.getTimeZone("GMT"));
        ParsePosition position = new ParsePosition(0);
        Date retryTime = format.parse(value, position);
        if (retryTime == null || position.getIndex() != value.length()) return DEFAULT_PAUSE_MILLIS;
        if (retryTime.getTime() <= wallNow) return 0;
        long delay = retryTime.getTime() - wallNow;
        return delay < 0 ? Long.MAX_VALUE : delay;
    }

    interface Clock { long millis(); }

    static final class Window {
        private final Clock elapsedMillis;
        private final Clock wallMillis;
        private long deadline;

        Window(Clock elapsedMillis, Clock wallMillis) {
            this.elapsedMillis = elapsedMillis;
            this.wallMillis = wallMillis;
        }

        synchronized SheetsRateLimit record(String retryAfter) {
            long now = elapsedMillis.millis();
            long delay = delayMillis(retryAfter, wallMillis.millis());
            deadline = Math.max(deadline, now + Math.min(delay, Long.MAX_VALUE - now));
            return new SheetsRateLimit(deadline - now);
        }

        synchronized void check() throws SheetsRateLimit {
            long remaining = deadline - elapsedMillis.millis();
            if (remaining > 0) throw new SheetsRateLimit(remaining);
        }
    }
}
