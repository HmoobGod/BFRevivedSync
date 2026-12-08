package com.hmoobgod.bfrevivedsync;

import android.content.Context;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.util.JsonReader;
import android.util.JsonToken;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static com.hmoobgod.bfrevivedsync.AiStageJson.*;

/** Atomic no-backup journal for an exclusive synthetic publisher. Stores digests and cursors only. */
final class AiStageFileJournal implements AiStagedPublisher.Journal {
    private static final int LIMIT = 4_096;
    private final File file;

    static AiStageFileJournal privateJournal(Context context) {
        return new AiStageFileJournal(new File(context.getNoBackupFilesDir(), "ai-stage-synthetic-v1.json"));
    }

    static AiStageFileJournal foregroundJournal(Context context) {
        return new AiStageFileJournal(new File(context.getNoBackupFilesDir(), "ai-stage-foreground-journal-v1.json"));
    }

    void clear() throws IOException {
        if (file.exists() && !file.delete()) throw new IOException("Unable to retire AI stage journal");
    }

    AiStageFileJournal(File file) { this.file = file; }

    @Override public AiStagedPublisher.Progress load() throws IOException {
        if (!file.exists()) return null;
        require(file.length() <= LIMIT, "journal size");
        try (FileInputStream bytes = new FileInputStream(file);
             JsonReader in = new JsonReader(new InputStreamReader(bytes, StandardCharsets.UTF_8))) {
            in.beginObject();
            AiStagedPublisher.Progress progress = null;
            String hash = null;
            Set<String> fields = new HashSet<>();
            while (in.hasNext()) {
                String name = in.nextName();
                require(fields.add(name), "journal shape");
                switch (name) {
                    case "state": progress = readProgress(in); break;
                    case "sha256": hash = AiStagePlan.readString(in); break;
                    default: in.skipValue();
                }
            }
            in.endObject();
            require(in.peek() == JsonToken.END_DOCUMENT, "journal malformed");
            require(progress != null && digest(encode(state(progress))).equals(hash), "journal checksum");
            return progress;
        } catch (IllegalStateException e) {
            throw new IOException("journal malformed", e);
        }
    }

    @Override public void save(AiStagedPublisher.Progress progress) throws IOException {
        Map<String, Object> state = state(progress);
        Map<String, Object> envelope = new HashMap<>();
        envelope.put("state", state);
        envelope.put("sha256", digest(encode(state)));
        byte[] payload = encode(envelope);
        require(payload.length <= LIMIT && validHash(progress.plan), "journal size or fingerprint");
        File parent = file.getAbsoluteFile().getParentFile();
        File temp = File.createTempFile(".stage-", ".tmp", parent);
        try {
            try (FileOutputStream stream = new FileOutputStream(temp)) {
                stream.write(payload);
                stream.getFD().sync();
            }
            Os.rename(temp.getPath(), file.getAbsolutePath());
            FileDescriptor dir = Os.open(parent.getPath(), OsConstants.O_RDONLY, 0);
            try {
                Os.fsync(dir);
            } finally {
                Os.close(dir);
            }
        } catch (ErrnoException e) {
            throw new IOException("journal durability", e);
        } finally {
            if (temp.exists()) temp.delete();
        }
    }

    private static Map<String, Object> state(AiStagedPublisher.Progress progress) {
        Map<String, Object> state = new HashMap<>();
        state.put("plan", progress.plan);
        state.put("next", progress.next);
        state.put("revision", progress.revision);
        state.put("pending", progress.pending);
        if (progress.pendingCount > 1) state.put("pending_count", progress.pendingCount);
        return state;
    }

    private static AiStagedPublisher.Progress readProgress(JsonReader in) throws IOException {
        String plan = null;
        long next = 0, revision = 0, pendingCount = 0;
        boolean pending = false;
        Set<String> fields = new HashSet<>();
        in.beginObject();
        while (in.hasNext()) {
            String name = in.nextName();
            require(fields.add(name), "journal shape");
            switch (name) {
                case "plan": plan = AiStagePlan.readString(in); break;
                case "next": next = AiStagePlan.readInteger(in); break;
                case "revision": revision = AiStagePlan.readInteger(in); break;
                case "pending_count": pendingCount = AiStagePlan.readInteger(in); break;
                case "pending":
                    require(in.peek() == JsonToken.BOOLEAN, "journal shape");
                    pending = in.nextBoolean();
                    break;
                default: throw new IOException("journal shape");
            }
        }
        in.endObject();
        boolean grouped = fields.contains("pending_count");
        require(fields.contains("pending") && fields.contains("next") && fields.contains("revision")
            && fields.size() == (grouped ? 5 : 4) && validHash(plan) && next >= Integer.MIN_VALUE && next <= Integer.MAX_VALUE
            && (!grouped || (pending && pendingCount >= 2 && pendingCount <= AiStagePlan.BATCH_CHUNKS)),
            "journal shape");
        return new AiStagedPublisher.Progress(plan, (int) next, revision, grouped ? (int) pendingCount : pending ? 1 : 0);
    }
}
