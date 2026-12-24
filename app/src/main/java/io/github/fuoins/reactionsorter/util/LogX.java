package io.github.fuoins.reactionsorter.util;

/**
 * Minimal logging helper. The destination is pluggable so the same code can log to the
 * legacy {@code XposedBridge.log} (API 82) or to the libxposed {@code XposedInterface.log}
 * (API 102) without referencing either API from shared code. If no sink was installed
 * (e.g. the settings screen), messages go to {@code android.util.Log}.
 */
public final class LogX {

    private static final String TAG = "[ReactionSorter] ";
    private static final String PLAIN_TAG = "ReactionSorter";

    /** Destination for log lines. Installed by the framework entry point. */
    public interface Sink {
        void write(String message, Throwable t);
    }

    private static volatile Sink sink;
    private static volatile boolean verbose = false;

    private LogX() {}

    public static void installSink(Sink value) {
        sink = value;
    }

    public static void setVerbose(boolean value) {
        verbose = value;
    }

    public static void i(String message) {
        write(TAG + message, null);
    }

    public static void d(String message) {
        if (verbose) {
            write(TAG + "[debug] " + message, null);
        }
    }

    public static void w(String message, Throwable t) {
        write(TAG + "[warn] " + message + " -> " + t, t);
    }

    public static void e(String message, Throwable t) {
        write(TAG + "[error] " + message + " -> " + t, t);
    }

    private static void write(String message, Throwable t) {
        Sink s = sink;
        if (s == null) {
            fallbackLog(message, t);
            return;
        }
        try {
            s.write(message, t);
        } catch (Throwable ignored) {
            // Logging must never break the host.
        }
    }

    private static void fallbackLog(String message, Throwable t) {
        try {
            if (t == null) {
                android.util.Log.i(PLAIN_TAG, message);
            } else {
                android.util.Log.e(PLAIN_TAG, message, t);
            }
        } catch (Throwable ignored) {
            // android.util.Log is stubbed in plain JVM unit tests; ignore.
        }
    }
}