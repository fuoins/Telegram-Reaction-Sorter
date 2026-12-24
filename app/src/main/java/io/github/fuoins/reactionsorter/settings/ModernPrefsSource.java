package io.github.fuoins.reactionsorter.settings;

import android.content.SharedPreferences;

import io.github.libxposed.api.XposedInterface;

/**
 * Reads the module's preferences through libxposed API 102:
 * {@code XposedInterface.getRemotePreferences(group)} returns the framework daemon's copy of
 * the group, which is what the module app writes via the libxposed service
 * (see {@link ModuleApp} / {@link RemotePrefsSync}).
 *
 * <p>If the framework does not support remote preferences (the call throws), every getter
 * falls back to its default instead of failing.
 */
public final class ModernPrefsSource implements ModulePrefs.PrefsSource {

    private final XposedInterface xposed;
    private volatile SharedPreferences prefs;

    public ModernPrefsSource(XposedInterface xposed, SharedPreferences initial) {
        this.xposed = xposed;
        this.prefs = initial;
    }

    private static SharedPreferences open(XposedInterface xposed) {
        try {
            return xposed.getRemotePreferences(ModulePrefs.PREFS_NAME);
        } catch (Throwable t) {
            return null;
        }
    }

    @Override
    public void refresh() {
        SharedPreferences fresh = open(xposed);
        if (fresh != null) prefs = fresh;
    }

    @Override
    public boolean getBoolean(String key, boolean defaultValue) {
        try {
            SharedPreferences p = prefs;
            return p == null ? defaultValue : p.getBoolean(key, defaultValue);
        } catch (Throwable t) {
            return defaultValue;
        }
    }

    @Override
    public String getString(String key, String defaultValue) {
        try {
            SharedPreferences p = prefs;
            if (p == null) return defaultValue;
            String value = p.getString(key, defaultValue);
            return value == null ? defaultValue : value;
        } catch (Throwable t) {
            return defaultValue;
        }
    }
}
