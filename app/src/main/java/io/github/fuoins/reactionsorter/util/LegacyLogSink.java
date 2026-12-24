package io.github.fuoins.reactionsorter.util;

import de.robv.android.xposed.XposedBridge;

/** Routes {@link LogX} to the legacy Xposed log (API 82). */
public final class LegacyLogSink implements LogX.Sink {

    @Override
    public void write(String message, Throwable t) {
        XposedBridge.log(message);
        if (t != null) {
            XposedBridge.log(t);
        }
    }
}
