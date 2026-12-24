package io.github.fuoins.reactionsorter.settings;

import de.robv.android.xposed.XSharedPreferences;

/**
 * Reads the module's preferences through {@code XSharedPreferences} — the legacy Xposed API 82
 * mechanism (LSPosed 1.x and other classic frameworks expose the module app's own
 * {@code shared_prefs/module_prefs.xml} to hooked processes this way).
 *
 * <p>Only referenced from {@code HookEntry} / {@code LegacyLogSink}'s legacy entry point.
 */
public final class LegacyPrefsSource implements ModulePrefs.PrefsSource {

    private volatile XSharedPreferences prefs;

    public LegacyPrefsSource() {
        prefs = open();
    }

    private static XSharedPreferences open() {
        try {
            XSharedPreferences p = new XSharedPreferences(
                    ModulePrefs.MODULE_PACKAGE, ModulePrefs.PREFS_NAME);
            p.reload();
            return p;
        } catch (Throwable t) {
            return null;
        }
    }

    @Override
    public void refresh() {
        XSharedPreferences p = prefs;
        if (p == null) {
            prefs = open();
            return;
        }
        try {
            p.reload();
        } catch (Throwable ignored) {
            // keep the last snapshot
        }
    }

    @Override
    public boolean getBoolean(String key, boolean defaultValue) {
        XSharedPreferences p = prefs;
        return p == null ? defaultValue : p.getBoolean(key, defaultValue);
    }

    @Override
    public String getString(String key, String defaultValue) {
        XSharedPreferences p = prefs;
        return p == null ? defaultValue : p.getString(key, defaultValue);
    }
}
