package io.github.fuoins.reactionsorter.hook;

import java.lang.reflect.Executable;
import java.lang.reflect.Method;

/**
 * Thin abstraction over the two Xposed APIs the module can run on:
 *
 * <ul>
 *   <li>{@link LegacyHookEngine} — the classic {@code de.robv.android.xposed} API (API 82),
 *       used by LSPosed 1.x and other legacy frameworks;</li>
 *   <li>{@link ModernHookEngine} — the libxposed API (API 102), used by current
 *       LSPosed / Vector. A module targeting API 102 must not touch the legacy API at all,
 *       so the legacy classes are only ever referenced from {@link LegacyHookEngine} /
 *       {@link io.github.fuoins.reactionsorter.HookEntry}, which the modern framework never
 *       loads.</li>
 * </ul>
 *
 * <p>Hooks are described as a single listener with optional {@code before} / {@code after}
 * steps. In {@code before} the listener may rewrite {@link Event#args} in place, or call
 * {@link Event#skip(Object)} to swallow the original call and return a substitute value;
 * the (possibly modified) arguments are then handed to the original method.
 */
public interface HookEngine {

    /** One installed hook. {@link #unhook()} is idempotent. */
    interface Handle {
        void unhook();
    }

    /** Arguments and target of a single hook invocation. */
    final class Event {
        public final Executable executable;
        /** The {@code this} reference, or {@code null} for static methods. */
        public final Object thisObject;
        /** Mutable argument array: changes made in {@code before} reach the original method. */
        public final Object[] args;

        private boolean skipped;
        private Object result;

        Event(Executable executable, Object thisObject, Object[] args) {
            this.executable = executable;
            this.thisObject = thisObject;
            this.args = args != null ? args : new Object[0];
        }

        public String methodName() {
            return executable == null ? "" : executable.getName();
        }

        public boolean isMethod(String name) {
            return executable instanceof Method && name.equals(executable.getName());
        }

        /**
         * Called from {@link Listener#before}: skip the original method entirely and return
         * {@code value} to the caller instead (use {@code null} for {@code void} methods,
         * {@code Boolean.FALSE} for a {@code boolean} method that reports "not handled").
         */
        public void skip(Object value) {
            this.skipped = true;
            this.result = value;
        }

        public boolean isSkipped() {
            return skipped;
        }

        public Object result() {
            return result;
        }
    }

    interface Listener {
        default void before(Event event) {}

        default void after(Event event) {}
    }

    Handle hook(Executable target, Listener listener);

    /**
     * The engine installed for the hooked process, if any. Used by UI helpers that install
     * short-lived hooks (the back-key interception of the ranking panel) without holding a
     * reference to the entry point.
     */
    static HookEngine active() {
        return EngineHolder.CURRENT;
    }

    static void activate(HookEngine engine) {
        EngineHolder.CURRENT = engine;
    }

    /** Holder class: interfaces cannot declare mutable static fields. */
    final class EngineHolder {
        static volatile HookEngine CURRENT;

        private EngineHolder() {}
    }
}