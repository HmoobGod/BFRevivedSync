#!/usr/bin/env bash
# Source only from desktop regression scripts after creating their private temp dir.
# Android production and instrumentation must use the actual SDK parser.
mkdir -p "$tmp/stubs/android/util"
# Compile-only stand-ins for the existing legacy pointer parser dependency. They throw
# on invocation; this desktop suite does not validate Android parsing or AtomicFile.
cat > "$tmp/stubs/android/util/JsonToken.java" <<'STUB'
package android.util; public enum JsonToken { END_DOCUMENT, STRING, NUMBER }
STUB
cat > "$tmp/stubs/android/util/JsonReader.java" <<'STUB'
package android.util; import java.io.*; public final class JsonReader implements Closeable { public JsonReader(Reader r){throw new UnsupportedOperationException("compile-only stub");} public void beginObject(){throw new UnsupportedOperationException();} public void endObject(){throw new UnsupportedOperationException();} public void beginArray(){throw new UnsupportedOperationException();} public void endArray(){throw new UnsupportedOperationException();} public boolean hasNext(){throw new UnsupportedOperationException();} public String nextName(){throw new UnsupportedOperationException();} public String nextString(){throw new UnsupportedOperationException();} public void skipValue(){throw new UnsupportedOperationException();} public JsonToken peek(){throw new UnsupportedOperationException();} public void close(){throw new UnsupportedOperationException();} }
STUB
