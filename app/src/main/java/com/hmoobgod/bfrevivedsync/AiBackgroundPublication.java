package com.hmoobgod.bfrevivedsync;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.annotation.NonNull;
import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.Scope;
import com.google.android.gms.tasks.Tasks;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.Collections;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Opt-in recovery of an existing verified foreground upload. No WebView or interactive authorization. */
public final class AiBackgroundPublication extends Worker {
    private static final String NAME = "bf-revived-ai-upload-retry";
    private static final String APPROVED = "approved_tracker";

    public AiBackgroundPublication(@NonNull Context context, @NonNull WorkerParameters parameters) {
        super(context, parameters);
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    static boolean enabled(Context context, String tracker) {
        return !BuildConfig.CAPTURE_ONLY && TrackerBinding.APPROVED.equals(tracker) && TrackerBinding.permits(tracker)
            && tracker.equals(preferences(context).getString(APPROVED, ""));
    }

    static boolean unfinished(Context context) throws IOException {
        try {
            for (androidx.work.WorkInfo work : WorkManager.getInstance(context).getWorkInfosForUniqueWork(NAME).get(10, TimeUnit.SECONDS))
                if (!work.getState().isFinished()) return true;
            return false;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();throw new IOException("cleanup background state interrupted", stopped);
        } catch (ExecutionException | TimeoutException | RuntimeException failed) {
            throw new IOException("cleanup background state unavailable", failed);
        }
    }

    static void enable(Context context, String tracker) {
        if (!BuildConfig.CAPTURE_ONLY && TrackerBinding.APPROVED.equals(tracker) && TrackerBinding.permits(tracker)) {
            preferences(context).edit().putString(APPROVED, tracker).apply();
            schedule(context, tracker);
        }
    }

    static void disable(Context context) {
        preferences(context).edit().remove(APPROVED).apply();
        WorkManager.getInstance(context).cancelUniqueWork(NAME);
    }

    static void schedule(Context context, String tracker) {
        if (!enabled(context, tracker)) return;
        try {
            if (AiForegroundStage.pendingScope(context, tracker) == null) return;
        } catch (IOException rejected) {
            return;
        }
        WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP,
            new OneTimeWorkRequest.Builder(AiBackgroundPublication.class)
                .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(30, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build());
    }

    @NonNull @Override public Result doWork() {
        Context context = getApplicationContext();
        String tracker = preferences(context).getString(APPROVED, "");
        if (!enabled(context, tracker)) return Result.success();
        if (getRunAttemptCount() >= 4) return Result.failure();
        if (!MainActivity.tryAcquireBackgroundStorage()) return Result.retry();
        try {
            String scope = AiForegroundStage.pendingScope(context, tracker);
            if (scope == null) return Result.success();
            if (isStopped()) return Result.failure();
            AuthorizationRequest request = AuthorizationRequest.builder()
                .setRequestedScopes(Collections.singletonList(new Scope(TrackerGrant.SCOPE)))
                .setOptOutIncludingGrantedScopes(true).build();
            AuthorizationResult auth = Tasks.await(Identity.getAuthorizationClient(context).authorize(request), 20, TimeUnit.SECONDS);
            if (auth.hasResolution() || isStopped() || !enabled(context, tracker)) return Result.failure();
            String selected = auth.getTokenResponseParams() == null ? null
                : auth.getTokenResponseParams().getString("picked_file_ids");
            GoogleSheetsTransport sheets = GoogleSheetsTransport.approvedForeground(tracker, auth.getAccessToken(),
                auth.getGrantedScopes(), selected, false);
            resumeAuthorized(context, tracker, scope, sheets, () -> {
                if (isStopped() || Thread.currentThread().isInterrupted() || !enabled(context, tracker))
                    throw new AiStagedPublisher.WorkStopped();
            });
            return Result.success();
        } catch (SocketTimeoutException | TimeoutException | SheetsRateLimit | AiStagedPublisher.QuotaRejected
                | AiStagedPublisher.RevisionNotSettled transientFailure) {
            return Result.retry();
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return Result.failure();
        } catch (IOException rejected) {
            // A fresh worker must recover the pending intent/journal, not replay
            // a network request. Revoked opt-in or cancellation still stops it.
            return SheetsTransientFailure.retryable(rejected) && !isStopped()
                && !Thread.currentThread().isInterrupted() && enabled(context, tracker)
                ? Result.retry() : Result.failure();
        } catch (ExecutionException | RuntimeException rejected) {
            return Result.failure();
        } finally {
            MainActivity.releaseBackgroundStorage();
        }
    }

    static boolean resumeAuthorized(Context context, String tracker, String scope, GoogleSheetsTransport sheets,
            GoogleSheetsTransport.RequestGuard guard) throws IOException {
        sheets.guardRequests(guard);
        if (!sheets.targets(tracker) || !SheetsSnapshot.HEADER.equals(sheets.readHeader()))
            throw new IOException("Background publication destination did not match");
        sheets.verifyAiDestination();
        return new AiForegroundStage(context, sheets, tracker, scope).resume();
    }
}
