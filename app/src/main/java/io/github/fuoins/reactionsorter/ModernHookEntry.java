package io.github.fuoins.reactionsorter;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam;
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam;
import io.github.fuoins.reactionsorter.core.Scope;
import io.github.fuoins.reactionsorter.hook.HostHook;
import io.github.fuoins.reactionsorter.hook.ModernHookEngine;
import io.github.fuoins.reactionsorter.settings.ModernPrefsSource;
import io.github.fuoins.reactionsorter.settings.ModulePrefs;
import io.github.fuoins.reactionsorter.util.LogX;
import io.github.fuoins.reactionsorter.util.ModernLogSink;

/**
 * Modern Xposed entry point (libxposed API 102). Declared in
 * {@code META-INF/xposed/java_init.list}; used by current frameworks (LSPosed 2.x / Vector),
 * which pick it because {@code META-INF/xposed/module.prop} declares
 * {@code targetApiVersion=102}.
 *
 * <p>It does exactly what {@link HookEntry} does on legacy frameworks, but through the
 * libxposed API only: {@link ModernHookEngine} (hook chain), {@link ModernLogSink}
 * ({@code XposedInterface.log}) and {@link ModernPrefsSource}
 * ({@code XposedInterface.getRemotePreferences}). None of those touch
 * {@code de.robv.android.xposed}, which API 102 modules are forbidden to use.
 */
public final class ModernHookEntry extends XposedModule {

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        LogX.installSink(new ModernLogSink(this));
        try {
            LogX.i("module loaded in " + param.getProcessName() + " (libxposed API "
                    + getApiVersion() + " on " + getFrameworkName() + ")");
        } catch (Throwable ignored) {
            // logging must never break module loading
        }
    }

    @Override
    public void onPackageReady(PackageReadyParam param) {
        LogX.installSink(new ModernLogSink(this));
        if (!param.isFirstPackage()) return;
        String packageName = param.getPackageName();
        if (!Scope.isSupported(packageName)) return;
        LogX.i("attached to " + packageName + " (libxposed API 102 entry)");
        try {
            // Remote preferences: read by the hooked process (this module instance), written
            // by the module app through the libxposed service (see ModuleApp / RemotePrefsSync).
            ModulePrefs.installSource(new ModernPrefsSource(this, null));
            HostHook.install(param.getClassLoader(), new ModernHookEngine(this));
        } catch (Throwable t) {
            LogX.e("hook installation failed for " + packageName, t);
        }
    }
}