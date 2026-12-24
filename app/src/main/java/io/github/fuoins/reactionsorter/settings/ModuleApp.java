package io.github.fuoins.reactionsorter.settings;

import android.app.Application;
import android.content.Context;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;
import io.github.fuoins.reactionsorter.util.LogX;

/**
 * Application entry of the module app. Connects to the libxposed framework service (present
 * in LSPosed 2.x / Vector) so the settings screen can write to the framework's remote
 * preference store — the store that {@code XposedInterface.getRemotePreferences} reads in
 * the hooked process under API 102.
 *
 * <p>On legacy frameworks (API 82) no service ever binds; the module app then keeps using
 * only its local SharedPreferences, which legacy frameworks read directly.
 */
public final class ModuleApp extends Application implements XposedServiceHelper.OnServiceListener {

    private static volatile XposedService service;

    /** The bound libxposed service, or {@code null} when none is connected. */
    public static XposedService service() {
        return service;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            XposedServiceHelper.registerListener(this);
        } catch (Throwable t) {
            LogX.d("libxposed service helper unavailable: " + t);
        }
    }

    @Override
    public void onServiceBind(final XposedService bound) {
        service = bound;
        final Context app = getApplicationContext();
        // Binding runs on the main thread during startup; the sync itself is a binder call.
        try {
            Thread thread = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        RemotePrefsSync.onServiceBound(app, bound);
                    } catch (Throwable t) {
                        LogX.w("remote prefs sync on bind failed", t);
                    }
                }
            }, "ReactionSorterPrefsSync");
            thread.setDaemon(true);
            thread.start();
        } catch (Throwable t) {
            LogX.d("cannot start prefs sync thread: " + t);
        }
    }

    @Override
    public void onServiceDied(XposedService dead) {
        if (service == dead) service = null;
    }
}