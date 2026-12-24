package io.github.fuoins.reactionsorter.settings;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Map;

import io.github.libxposed.service.XposedService;
import io.github.fuoins.reactionsorter.util.LogX;

/**
 * Bridges the module app's local SharedPreferences (source of truth, also read by the legacy
 * API 82 path) to the libxposed remote preference store, which is what API 102 frameworks
 * hand to the hooked process through {@code XposedInterface.getRemotePreferences}.
 *
 * <p>The remote store lives in the framework daemon, not in the module app's files, so a
 * write to {@link ModulePrefs#local(Context)} alone is invisible to a libxposed framework.
 * Every save therefore writes both, and if the framework service was not bound yet the save
 * is remembered and pushed as soon as {@link ModuleApp} receives the service.
 */
public final class RemotePrefsSync {

    /** Local-only bookkeeping flag; never copied to the remote store. */
    private static final String KEY_SYNC_PENDING = "_remote_sync_pending";

    private RemotePrefsSync() {}

    /** The remote store, or {@code null} when no service is bound / the framework has no remote prefs. */
    public static SharedPreferences remote(XposedService service) {
        if (service == null) return null;
        try {
            return service.getRemotePreferences(ModulePrefs.PREFS_NAME);
        } catch (Throwable t) {
            LogX.d("remote preferences unavailable: " + t);
            return null;
        }
    }

    /** Preferences to show in the settings screen: remote values when present, else the local file. */
    public static SharedPreferences forSettings(Context context) {
        SharedPreferences remote = remote(ModuleApp.service());
        if (remote != null) {
            try {
                if (!remote.getAll().isEmpty()) return remote;
            } catch (Throwable ignored) {
                // fall back to local
            }
        }
        return ModulePrefs.local(context);
    }

    /** Copies every user key from the local file into the remote store (synchronous commit). */
    public static boolean pushLocalToRemote(XposedService service, SharedPreferences local) {
        SharedPreferences remote = remote(service);
        if (remote == null || local == null) return false;
        try {
            SharedPreferences.Editor editor = remote.edit();
            int count = 0;
            for (Map.Entry<String, ?> entry : local.getAll().entrySet()) {
                String key = entry.getKey();
                if (key == null || key.startsWith("_")) continue;
                Object value = entry.getValue();
                if (value instanceof Boolean) {
                    editor.putBoolean(key, (Boolean) value);
                } else if (value instanceof String) {
                    editor.putString(key, (String) value);
                } else if (value instanceof Integer) {
                    editor.putInt(key, (Integer) value);
                } else if (value instanceof Long) {
                    editor.putLong(key, (Long) value);
                } else if (value instanceof Float) {
                    editor.putFloat(key, (Float) value);
                } else {
                    continue;
                }
                count++;
            }
            if (count == 0) return true;
            boolean ok = editor.commit();
            LogX.i("synced " + count + " preference(s) to libxposed remote store: " + ok);
            return ok;
        } catch (Throwable t) {
            LogX.w("remote preference sync failed", t);
            return false;
        }
    }

    /** Marks that the next bound service should receive the local values. */
    static void markPending(Context context) {
        try {
            ModulePrefs.local(context).edit().putBoolean(KEY_SYNC_PENDING, true).apply();
        } catch (Throwable ignored) {
            // best effort
        }
    }

    /**
     * Called from {@link ModuleApp} whenever a libxposed service binds. Pushes local values
     * when a previous save could not reach the remote store, or when the remote group is
     * still empty while the local file already holds settings (first run after switching to
     * an API 102 framework).
     */
    static void onServiceBound(Context context, XposedService service) {
        if (context == null || service == null) return;
        Context app = context.getApplicationContext();
        SharedPreferences local = ModulePrefs.local(app);
        boolean pending = local.getBoolean(KEY_SYNC_PENDING, false);
        SharedPreferences remote = remote(service);
        boolean remoteEmpty;
        try {
            remoteEmpty = remote == null || remote.getAll().isEmpty();
        } catch (Throwable t) {
            remoteEmpty = true;
        }
        boolean localHasUserKeys = false;
        try {
            for (String key : local.getAll().keySet()) {
                if (key != null && !key.startsWith("_")) {
                    localHasUserKeys = true;
                    break;
                }
            }
        } catch (Throwable ignored) {
            // treat as empty
        }
        if (!pending && !(remoteEmpty && localHasUserKeys)) return;
        if (pushLocalToRemote(service, local)) {
            local.edit().putBoolean(KEY_SYNC_PENDING, false).apply();
        }
    }
}