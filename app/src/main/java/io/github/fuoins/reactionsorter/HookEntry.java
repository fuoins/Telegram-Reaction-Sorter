package io.github.fuoins.reactionsorter;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import io.github.fuoins.reactionsorter.core.Scope;
import io.github.fuoins.reactionsorter.hook.HostHook;
import io.github.fuoins.reactionsorter.hook.LegacyHookEngine;
import io.github.fuoins.reactionsorter.settings.LegacyPrefsSource;
import io.github.fuoins.reactionsorter.settings.ModulePrefs;
import io.github.fuoins.reactionsorter.util.LegacyLogSink;
import io.github.fuoins.reactionsorter.util.LogX;

/**
 * Legacy Xposed entry point (API 82, {@code de.robv.android.xposed}). Declared in
 * {@code assets/xposed_init}; used by LSPosed 1.x and other classic frameworks.
 *
 * <p>Current frameworks (libxposed API 102: LSPosed 2.x / Vector) ignore
 * {@code assets/xposed_init} and start {@link ModernHookEntry} from
 * {@code META-INF/xposed/java_init.list} instead — a module targeting API 102 must not
 * touch the legacy API, so the two entries are kept completely separate: this class is the
 * only place that references {@code de.robv.android.xposed}, together with
 * {@link LegacyHookEngine} and {@link LegacyPrefsSource}.
 *
 * <p>The module installs two framework-level hooks: {@code PopupWindow.showAsDropDown /
 * showAtLocation} and {@code ViewGroup.addView} to add a "回应排行" row to the chat's
 * three-dot menu (old clients use a popup, current clients a floating overlay), and
 * {@code Activity.onResume} for lifecycle bookkeeping. While the panel is open it
 * additionally hooks the host's own ActionBar subtitle text view by method signature, so
 * the status appears under the channel name instead of in a custom title bar.
 *
 * <p>When the ranking panel opens, it reads the current in-memory window, then scans the
 * client's local {@code cache4.db} as an instant offline fallback, and finally pages through
 * the <b>whole server history</b> via the host's own {@code messages.getHistory} RPC. That
 * RPC returns message metadata (including the full {@code reactions} block) — photo/video
 * file bytes are fetched over a separate download channel only when a message is rendered,
 * so the scan reads no media content. Results are kept in memory only: nothing is written
 * to disk, no NotificationCenter updates are posted, and no chat content is uploaded. The
 * online scan is on by default (it is the only way to cover more than the local cache) and
 * can be disabled in the module settings for fully offline operation.
 */
public final class HookEntry implements IXposedHookLoadPackage, IXposedHookZygoteInit {

    @Override
    public void initZygote(StartupParam startupParam) {
        LogX.installSink(new LegacyLogSink());
        LogX.i("zygote initialised (legacy API 82 entry), module apk=" + startupParam.modulePath);
    }

    @Override
    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam lpparam) {
        if (!Scope.isSupported(lpparam.packageName)) return;
        LogX.installSink(new LegacyLogSink());
        ModulePrefs.installSource(new LegacyPrefsSource());
        LogX.i("attached to " + lpparam.packageName + " (process " + lpparam.processName
                + ", legacy API 82 entry)");
        try {
            HostHook.install(lpparam.classLoader, new LegacyHookEngine());
        } catch (Throwable t) {
            LogX.e("hook installation failed for " + lpparam.packageName, t);
        }
    }
}