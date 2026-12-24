package io.github.fuoins.reactionsorter.hook;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

import io.github.fuoins.reactionsorter.core.ChatResolver;
import io.github.fuoins.reactionsorter.settings.ModulePrefs;
import io.github.fuoins.reactionsorter.ui.RankingPanel;
import io.github.fuoins.reactionsorter.util.LogX;

/**
 * Adds a "回应排行" item to the chat's three-dot (overflow) menu, in the same place where
 * Telegram puts its own search entry.
 *
 * <p>Telegram builds that menu with {@code ActionBarMenuSubItem} rows. Two presentation
 * mechanisms exist and both are supported through <b>framework</b> methods only (those can
 * never be renamed by R8, unlike the host's own classes):
 *
 * <ul>
 *   <li><b>Legacy popup (older clients):</b> the rows live in an {@code ActionBarPopupWindow}
 *       (a {@link PopupWindow} subclass) shown with {@code PopupWindow.showAsDropDown /
 *       showAtLocation}.</li>
 *   <li><b>Floating overlay (Telegram 13.x, Nagram XF):</b> the same popup layout is put into a
 *       {@code SimpleActionBarMenuOverlay} (a FrameLayout laid over the screen) by
 *       {@code ViewGroup.addView(View, int, LayoutParams)} instead of a PopupWindow. That
 *       overload is the funnel every {@code addView} variant goes through.</li>
 * </ul>
 *
 * <p>In both cases the menu is recognised purely by structure, never by class or resource name:
 * <ul>
 *   <li>a vertical group holding at least three clickable rows, each with a labelled TextView;</li>
 *   <li>anchored near the top of the screen (the action bar, not the input field / bottom bar);</li>
 *   <li>the current Activity resolves to a real chat screen ({@link ChatResolver});</li>
 *   <li>it is the chat overflow menu (has a search row or many rows) and not a formatting menu
 *       or some small in-chat pill menu.</li>
 * </ul>
 *
 * <p>The injected row copies the padding, text size, colours and selector drawable from an
 * existing official row, so it looks native without depending on any host resource id or
 * obfuscated class name. Every step is wrapped so a mismatch can never break the host menu.
 *
 * <p>Closing the menu after a tap differs per mechanism and is passed in as a {@code Runnable}:
 * popup → {@code dismiss()}; overlay → send KEYCODE_BACK to the overlay, which closes it the
 * same way a back press does.
 */
public final class MenuEntry {

    private static final String TAG = "reaction_sorter_menu_item";
    private static final int MIN_ITEMS = 3;
    /** Views examined when looking for the row container inside a popup / overlay content. */
    private static final int FULL_SCAN_BUDGET = 400;
    /** Cheaper budget used as a pre-filter before the view is attached. */
    private static final int PRE_SCAN_BUDGET = 160;

    /** Words that identify the text-formatting popup, which must never receive our item. */
    private static final String[] FORMAT_WORDS = {
            "bold", "italic", "mono", "strike", "underline", "spoiler", "quote",
            "regular", "加粗", "斜体", "等宽", "删除线", "下划线", "剧透", "引用", "常规", "格式"
    };

    private static volatile WeakReference<Activity> cachedActivity;
    private static volatile long cachedAt;
    private static volatile boolean cachedInChat;

    private MenuEntry() {}

    public static void install(final ClassLoader loader, HookEngine engine) {
        if (engine == null) return;

        // ---- legacy path: the overflow menu is a PopupWindow ----------------------------
        HookEngine.Listener popupHook = new HookEngine.Listener() {
            @Override
            public void before(HookEngine.Event event) {
                // Never let an unexpected host layout escape as an exception: that would
                // abort the original showAsDropDown call and break the whole menu.
                try {
                    if (event.thisObject instanceof PopupWindow) {
                        injectPopup((PopupWindow) event.thisObject, loader,
                                event.methodName(), event.args);
                    }
                } catch (Throwable t) {
                    LogX.d("menu inject (popup) skipped: " + t);
                }
            }
        };
        // Three framework overloads are used across Telegram versions / menu positions.
        hookPopup(engine, "showAsDropDown", popupHook, View.class, int.class, int.class);
        hookPopup(engine, "showAsDropDown", popupHook, View.class, int.class, int.class, int.class);
        hookPopup(engine, "showAtLocation", popupHook, View.class, int.class, int.class, int.class);

        // ---- current path: the overflow menu is a floating overlay ----------------------
        // SimpleActionBarMenuOverlay.open(...) puts the menu layout into itself with
        // addView(content, LayoutParams) → ViewGroup.addView(View, int, LayoutParams).
        try {
            Method addView = ViewGroup.class.getDeclaredMethod("addView",
                    View.class, int.class, ViewGroup.LayoutParams.class);
            try {
                addView.setAccessible(true);
            } catch (Throwable ignored) {
                // hooking itself does not need accessibility
            }
            engine.hook(addView, new HookEngine.Listener() {
                @Override
                public void before(HookEngine.Event event) {
                    try {
                        Object first = event.args.length > 0 ? event.args[0] : null;
                        if (!(first instanceof ViewGroup)) return;
                        onMenuViewAdded((ViewGroup) first, loader);
                    } catch (Throwable t) {
                        LogX.d("menu inject (overlay) skipped: " + t);
                    }
                }
            });
        } catch (Throwable t) {
            LogX.d("cannot hook ViewGroup.addView: " + t);
        }
    }

    private static void hookPopup(HookEngine engine, String name, HookEngine.Listener hook,
                                  Class<?>... params) {
        try {
            Method m = PopupWindow.class.getDeclaredMethod(name, params);
            try {
                m.setAccessible(true);
            } catch (Throwable ignored) {
                // hooking itself does not need accessibility
            }
            engine.hook(m, hook);
        } catch (Throwable t) {
            LogX.d("cannot hook PopupWindow." + name + "/" + params.length + ": " + t);
        }
    }

    // --------------------------------------------------------------- entry points ---

    /** Legacy PopupWindow path. */
    private static void injectPopup(PopupWindow popup, ClassLoader loader,
                                    String method, Object[] args) {
        if (!ModulePrefs.isEnabled() || !ModulePrefs.menuEntryEnabled()) return;
        View content = popup.getContentView();
        if (content == null) return;

        Activity activity = activityOf(content.getContext());
        if (activity == null || activity.isFinishing()) return;

        // Cheap structural filters first; ChatResolver walks the object graph, so only run
        // it once the popup really looks like a top-anchored, labelled overflow menu.
        if (!topAnchored(activity, method, args)) return;
        injectInto(activity, content, loader, new Runnable() {
            @Override
            public void run() {
                try {
                    popup.dismiss();
                } catch (Throwable ignored) {
                    // Dismiss is best-effort; the panel is still usable.
                }
            }
        });
    }

    /**
     * Overlay path. Called from the {@code ViewGroup.addView} hook before the overlay content
     * is attached to the window. Geometry is only meaningful after the first layout pass, so
     * the real work is deferred to the pre-draw callback of the newly added content.
     */
    private static void onMenuViewAdded(final ViewGroup content, final ClassLoader loader) {
        if (!ModulePrefs.isEnabled() || !ModulePrefs.menuEntryEnabled()) return;
        // Pre-filter: the subtree must already contain a menu-like group of labelled rows.
        // (Rows are filled by layoutLazyItems() before the overlay opens.)
        if (findMenuContainer(content, PRE_SCAN_BUDGET) == null) return;

        final ViewTreeObserver vto = content.getViewTreeObserver();
        vto.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                try {
                    content.getViewTreeObserver().removeOnPreDrawListener(this);
                } catch (Throwable ignored) {
                    // observer may already be gone
                }
                try {
                    injectOverlay(content, loader);
                } catch (Throwable t) {
                    LogX.d("menu inject (overlay) skipped: " + t);
                }
                return true;
            }
        });
    }

    /** Overlay path, runs right before the menu's first frame (view is attached and laid out). */
    private static void injectOverlay(final ViewGroup content, ClassLoader loader) {
        if (!ModulePrefs.isEnabled() || !ModulePrefs.menuEntryEnabled()) return;
        Activity activity = activityOf(content.getContext());
        if (activity == null || activity.isFinishing()) return;
        // Top-anchored menus only: the chat's three-dot menu drops from the action bar.
        if (!topAnchoredContainer(content, activity)) return;
        injectInto(activity, content, loader, new Runnable() {
            @Override
            public void run() {
                // Closing SimpleActionBarMenuOverlay: its dispatchKeyEvent() treats an
                // ACTION_UP of KEYCODE_BACK as "close" (exactly what a back press does).
                ViewParent parent = content.getParent();
                if (parent instanceof View) {
                    try {
                        ((View) parent).dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK));
                    } catch (Throwable ignored) {
                        // best effort; the overlay closes on the next outside tap anyway
                    }
                }
            }
        });
    }

    private static void injectInto(Activity activity, View content, ClassLoader loader,
                                   Runnable dismiss) {
        ViewGroup container = findMenuContainer(content, FULL_SCAN_BUDGET);
        if (container == null || container.findViewWithTag(TAG) != null) return;
        List<View> items = menuItems(container);
        if (items.size() < MIN_ITEMS) return;
        List<String> labels = labels(items);
        if (isFormattingMenu(labels)) return;
        if (!looksLikeOverflowMenu(labels)) return;
        if (!inChat(activity, loader)) return;

        View sample = items.get(0);
        TextView sampleText = firstTextView(sample);
        View row = buildRow(activity, dismiss, loader, sample, sampleText);
        int index = insertIndex(container, items, labels);
        container.addView(row, Math.min(index, container.getChildCount()));
        content.requestLayout();
        content.invalidate();
        LogX.i("injected ranking item into overflow menu (" + items.size() + " existing rows)");
    }

    /** The chat overflow menu always carries a search row or a long list of actions; small
     *  in-chat pill/attach menus do not. */
    private static boolean looksLikeOverflowMenu(List<String> labels) {
        for (String label : labels) {
            String lower = label.toLowerCase(Locale.ROOT);
            if (lower.contains("搜索") || lower.contains("search")) return true;
        }
        return labels.size() >= 6;
    }

    private static View buildRow(final Activity activity, final Runnable dismiss,
                                 final ClassLoader loader, View sample, TextView sampleText) {
        FrameLayout row = new FrameLayout(activity);
        row.setTag(TAG);

        // Reuse the official selector (ripple / pressed state) when available.
        try {
            Drawable bg = sample.getBackground();
            if (bg != null) {
                Drawable copy = bg.getConstantState() != null
                        ? bg.getConstantState().newDrawable().mutate()
                        : bg.mutate();
                row.setBackground(copy);
            }
        } catch (Throwable ignored) {
            // A non-cloneable drawable is fine; the row still works without a highlight.
        }

        int height = dp(activity, 48);
        ViewGroup.LayoutParams sampleLp = sample.getLayoutParams();
        if (sampleLp != null && sampleLp.height > 0) height = sampleLp.height;
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, height));

        TextView label = new TextView(activity);
        label.setText("回应排行");
        boolean rtl = TextUtils.getLayoutDirectionFromLocale(Locale.getDefault())
                == View.LAYOUT_DIRECTION_RTL;
        if (sampleText != null) {
            label.setTextSize(TypedValue.COMPLEX_UNIT_PX, sampleText.getTextSize());
            label.setTextColor(sampleText.getTextColors());
            label.setTypeface(sampleText.getTypeface());
            label.setPadding(sampleText.getPaddingLeft(), sampleText.getPaddingTop(),
                    sampleText.getPaddingRight(), sampleText.getPaddingBottom());
        } else {
            label.setTextSize(16f);
            label.setPadding(dp(activity, 16), 0, dp(activity, 16), 0);
        }
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setGravity(Gravity.CENTER_VERTICAL | (rtl ? Gravity.RIGHT : Gravity.LEFT));
        row.addView(label, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_VERTICAL));

        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (dismiss != null) {
                    try {
                        dismiss.run();
                    } catch (Throwable ignored) {
                        // Dismiss is best-effort; the panel is still usable.
                    }
                }
                RankingPanel.open(activity, loader);
            }
        });
        return row;
    }

    /** Put our row right after the official "Search" entry when we can find it. */
    private static int insertIndex(ViewGroup container, List<View> items, List<String> labels) {
        for (int i = 0; i < labels.size(); i++) {
            String l = labels.get(i).toLowerCase(Locale.ROOT);
            if (l.contains("搜索") || l.contains("search")) {
                return container.indexOfChild(items.get(i)) + 1;
            }
        }
        return container.indexOfChild(items.get(items.size() - 1)) + 1;
    }

    private static boolean isFormattingMenu(List<String> labels) {
        int hits = 0;
        for (String label : labels) {
            String lower = label.toLowerCase(Locale.ROOT);
            for (String word : FORMAT_WORDS) {
                if (lower.contains(word)) {
                    hits++;
                    break;
                }
            }
        }
        return hits >= 2;
    }

    /** The overflow menu is anchored to the action bar at the top; input-field popups are not. */
    private static boolean topAnchored(Activity activity, String method, Object[] args) {
        try {
            int y = -1;
            if ("showAsDropDown".equals(method) && args.length >= 1 && args[0] instanceof View) {
                int[] loc = new int[2];
                ((View) args[0]).getLocationOnScreen(loc);
                y = loc[1];
            } else if ("showAtLocation".equals(method) && args.length >= 4
                    && args[3] instanceof Integer) {
                y = (Integer) args[3];
            }
            if (y <= 0) return true; // unknown layout, do not filter it out
            int limit = (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.34f);
            return y <= limit;
        } catch (Throwable t) {
            return true;
        }
    }

    /**
     * Overlay variant of {@link #topAnchored}: checks where the menu content ended up on
     * screen. Called after layout, so the position is real; an unlaid-out view (0, 0) is
     * treated as "unknown → accept".
     */
    private static boolean topAnchoredContainer(View container, Activity activity) {
        try {
            int[] loc = new int[2];
            container.getLocationOnScreen(loc);
            if (loc[1] <= 0 || container.getWidth() <= 0) return true;
            int limit = (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.34f);
            return loc[1] <= limit;
        } catch (Throwable t) {
            return true;
        }
    }

    private static boolean inChat(Activity activity, ClassLoader loader) {
        long now = System.currentTimeMillis();
        Activity last = cachedActivity == null ? null : cachedActivity.get();
        // A positive answer is reused longer; a negative one is retried soon, because the
        // user may have just entered a chat when the menu is opened.
        long ttl = cachedInChat ? 5_000L : 1_500L;
        if (last == activity && now - cachedAt < ttl) return cachedInChat;
        boolean ok;
        try {
            ok = ChatResolver.resolve(activity, loader) != null;
        } catch (Throwable t) {
            ok = false;
        }
        cachedActivity = new WeakReference<>(activity);
        cachedAt = now;
        cachedInChat = ok;
        return ok;
    }

    /** Breadth-first search for the vertical group that holds the most labelled, clickable rows. */
    private static ViewGroup findMenuContainer(View root, int budget) {
        Deque<View> queue = new ArrayDeque<>();
        queue.add(root);
        ViewGroup best = null;
        int bestScore = 0;
        while (!queue.isEmpty() && budget-- > 0) {
            View view = queue.poll();
            if (!(view instanceof ViewGroup)) continue;
            ViewGroup group = (ViewGroup) view;
            int score = 0;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (!child.isClickable()) continue;
                TextView tv = firstTextView(child);
                if (tv != null && tv.getText() != null && tv.getText().length() > 0) score++;
            }
            if (score > bestScore) {
                bestScore = score;
                best = group;
            }
            for (int i = 0; i < group.getChildCount(); i++) queue.add(group.getChildAt(i));
        }
        return bestScore >= MIN_ITEMS ? best : null;
    }

    private static List<View> menuItems(ViewGroup container) {
        List<View> out = new ArrayList<>();
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if (!child.isClickable()) continue;
            TextView tv = firstTextView(child);
            if (tv != null && tv.getText() != null && tv.getText().length() > 0) out.add(child);
        }
        return out;
    }

    private static List<String> labels(List<View> items) {
        List<String> out = new ArrayList<>();
        for (View item : items) {
            TextView tv = firstTextView(item);
            out.add(tv == null || tv.getText() == null ? "" : tv.getText().toString());
        }
        return out;
    }

    private static TextView firstTextView(View view) {
        if (view instanceof TextView) return (TextView) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView tv = firstTextView(group.getChildAt(i));
                if (tv != null) return tv;
            }
        }
        return null;
    }

    private static Activity activityOf(Context context) {
        Context current = context;
        for (int i = 0; i < 8 && current != null; i++) {
            if (current instanceof Activity) return (Activity) current;
            if (!(current instanceof ContextWrapper)) break;
            current = ((ContextWrapper) current).getBaseContext();
        }
        return null;
    }

    private static int dp(Context context, int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }
}