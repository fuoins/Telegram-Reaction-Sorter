package io.github.fuoins.reactionsorter.util;

import android.util.Log;

import io.github.libxposed.api.XposedInterface;

/** Routes {@link LogX} to the libxposed module log (API 102, shown in LSPosed/Vector logs). */
public final class ModernLogSink implements LogX.Sink {

    private static final String TAG = "ReactionSorter";
    private final XposedInterface xposed;

    public ModernLogSink(XposedInterface xposed) {
        this.xposed = xposed;
    }

    @Override
    public void write(String message, Throwable t) {
        if (t == null) {
            xposed.log(Log.INFO, TAG, message);
        } else {
            xposed.log(Log.ERROR, TAG, message, t);
        }
    }
}
