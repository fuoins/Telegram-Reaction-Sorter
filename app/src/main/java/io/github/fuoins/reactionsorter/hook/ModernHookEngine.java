package io.github.fuoins.reactionsorter.hook;

import java.lang.reflect.Executable;

import io.github.libxposed.api.XposedInterface;
import io.github.fuoins.reactionsorter.util.LogX;

/**
 * {@link HookEngine} backed by the libxposed API ({@code io.github.libxposed.api}, API 102),
 * the API used by current LSPosed / Vector. Hooks run in {@code PROTECTIVE} exception mode:
 * an exception thrown by our listener is caught and logged by the framework and the host
 * call proceeds as if no hook existed, so a mismatch can never crash the host.
 */
public final class ModernHookEngine implements HookEngine {

    private final XposedInterface xposed;

    public ModernHookEngine(XposedInterface xposed) {
        this.xposed = xposed;
    }

    @Override
    public Handle hook(Executable target, final Listener listener) {
        final XposedInterface.HookHandle handle = xposed.hook(target)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(new XposedInterface.Hooker() {
                    @Override
                    public Object intercept(XposedInterface.Chain chain) throws Throwable {
                        Event event = new Event(chain.getExecutable(), chain.getThisObject(),
                                chain.getArgs().toArray());
                        try {
                            listener.before(event);
                        } catch (Throwable t) {
                            LogX.w("hook before failed: " + event.methodName(), t);
                        }
                        if (event.isSkipped()) {
                            return event.result();
                        }
                        Object result = chain.proceed(event.args);
                        try {
                            listener.after(event);
                        } catch (Throwable t) {
                            LogX.w("hook after failed: " + event.methodName(), t);
                        }
                        return result;
                    }
                });
        return new Handle() {
            @Override
            public void unhook() {
                try {
                    handle.unhook();
                } catch (Throwable ignored) {
                    // best effort
                }
            }
        };
    }
}