package io.github.fuoins.reactionsorter.hook;

import java.lang.reflect.Executable;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import io.github.fuoins.reactionsorter.util.LogX;

/**
 * {@link HookEngine} backed by the classic Xposed API 82 ({@code de.robv.android.xposed}).
 * Only referenced from {@link io.github.fuoins.reactionsorter.HookEntry}; a libxposed
 * API 102 framework never loads that class.
 */
public final class LegacyHookEngine implements HookEngine {

    @Override
    public Handle hook(final Executable target, final Listener listener) {
        XC_MethodHook.Unhook unhook = XposedBridge.hookMethod(target, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                try {
                    Event event = new Event(target(param), param.thisObject, param.args);
                    listener.before(event);
                    if (event.isSkipped()) {
                        param.setResult(event.result());
                    }
                } catch (Throwable t) {
                    LogX.w("hook before failed: " + param.method.getName(), t);
                }
            }

            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                try {
                    listener.after(new Event(target(param), param.thisObject, param.args));
                } catch (Throwable t) {
                    LogX.w("hook after failed: " + param.method.getName(), t);
                }
            }

            private Executable target(MethodHookParam param) {
                return param.method instanceof Executable ? (Executable) param.method : null;
            }
        });
        return new Handle() {
            @Override
            public void unhook() {
                if (unhook != null) {
                    try {
                        unhook.unhook();
                    } catch (Throwable ignored) {
                        // best effort
                    }
                }
            }
        };
    }
}