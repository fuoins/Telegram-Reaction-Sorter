package io.github.fuoins.reactionsorter.hook;

import android.app.Activity;

import java.lang.reflect.Method;

import io.github.fuoins.reactionsorter.core.ChatResolver;
import io.github.fuoins.reactionsorter.settings.ModulePrefs;
import io.github.fuoins.reactionsorter.ui.FloatingEntry;
import io.github.fuoins.reactionsorter.ui.RankingPanel;
import io.github.fuoins.reactionsorter.util.LogX;
import io.github.fuoins.reactionsorter.util.Reflect;

/**
 * Installs the framework-level hooks the module needs inside the host process. The hooks are
 * engine-agnostic: {@code LegacyHookEngine} (API 82) and {@code ModernHookEngine} (libxposed
 * API 102) both feed the same listeners.
 */
public final class HostHook {

    private HostHook() {}

    public static void install(final ClassLoader loader, HookEngine engine) {
        if (engine == null) return;
        HookEngine.activate(engine);

        // Primary entry: add a row to the chat's three-dot overflow menu. This hooks
        // framework classes only (android.widget.PopupWindow / android.view.ViewGroup),
        // which are never obfuscated.
        MenuEntry.install(loader, engine);

        // Activity.onResume is framework code too. Telegram switches chats as fragments
        // inside one Activity, so the chat is resolved lazily on tap / on menu show.
        try {
            Method onResume = Activity.class.getDeclaredMethod("onResume");
            try {
                onResume.setAccessible(true);
            } catch (Throwable ignored) {
                // hooking does not require accessibility; only reflective invocation does
            }
            engine.hook(onResume, new HookEngine.Listener() {
                @Override
                public void after(HookEngine.Event event) {
                    try {
                        if (!(event.thisObject instanceof Activity)) return;
                        if (!ModulePrefs.isEnabled()) return;
                        Activity activity = (Activity) event.thisObject;
                        // Skip web/voip/permission activities that do not belong to Telegram's UI.
                        if (!Reflect.shouldDescend(activity.getClass())) return;
                        ChatResolver.invalidate(activity);
                        RankingPanel.close();
                        FloatingEntry.attach(activity, loader);
                    } catch (Throwable t) {
                        LogX.e("onResume hook failed", t);
                    }
                }
            });
        } catch (Throwable t) {
            LogX.e("cannot hook Activity.onResume", t);
        }
    }
}