package io.github.fuoins.reactionsorter.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.fuoins.reactionsorter.util.LogX;

/**
 * The search-field-like status box drawn <b>over the chat header</b> — the place where the
 * channel name normally sits.
 *
 * <p>This replaces the old "rewrite the ActionBar subtitle" approach: in Nagram XF the
 * header is a floating (glass) container and the subtitle slot is easy to confuse with the
 * pinned-message bar, so writing our text into any host text view showed up in the wrong
 * place. Instead the module now draws its own rounded box, mirroring what the host does when
 * chat search is active: the title area is covered and a single-line field spans from just
 * after the back button to the right edge.
 *
 * <p>The box is added to the panel's own overlay (not to the host hierarchy), so removing the
 * overlay removes it too. A light-weight tracker re-reads the title area position a few times
 * per second while the panel is open so the box follows the header when it slides/animates.
 */
public final class HeaderBox {

    /** Receives taps on the back arrow and on the "全量扫描" button. */
    public interface Listener {
        void onClose();

        void onScan();
    }

    private static final String TAG = "reaction_sorter_header_box";
    /** Height of the official header search field is 36dp; keep the same geometry. */
    private static final int FIELD_HEIGHT_DP = 38;
    private static final long TRACK_MS = 150;
    private static final int WALK_BUDGET = 1500;

    private static final Map<Class<?>, Boolean> TEXT_LIKE_CACHE = new HashMap<>();

    private final Activity activity;
    private final View anchor;
    private final HostTheme theme;
    private final FrameLayout box;
    private final TextView infoView;
    private final TextView scanView;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tracker = new Runnable() {
        @Override
        public void run() {
            if (destroyed) return;
            place();
            handler.postDelayed(this, TRACK_MS);
        }
    };

    private boolean scanning;
    private boolean destroyed;
    private int lastLeft = -1, lastTop = -1, lastWidth = -1;

    private HeaderBox(Activity activity, View anchor, HostTheme theme, final Listener listener) {
        this.activity = activity;
        this.anchor = anchor;
        this.theme = theme;

        box = new FrameLayout(activity);
        box.setTag(TAG);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(theme.dp(FIELD_HEIGHT_DP / 2));
        bg.setColor(theme.fieldBg);
        box.setBackground(bg);
        // Consume taps on the box itself so they never reach the host header underneath.
        box.setClickable(true);

        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        box.addView(row, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Left: "back" arrow — tapping it exits the panel, exactly like closing chat search.
        TextView back = new TextView(activity);
        back.setText("←");
        back.setTextSize(19f);
        back.setTextColor(theme.icon);
        back.setGravity(Gravity.CENTER);
        back.setBackground(theme.selectorBackground());
        back.setClickable(true);
        back.setContentDescription("关闭回应排行");
        back.setOnClickListener(v -> {
            if (listener != null) listener.onClose();
        });
        row.addView(back, new LinearLayout.LayoutParams(theme.dp(36),
                ViewGroup.LayoutParams.MATCH_PARENT));

        // Middle: the single status line (same short text the subtitle used to carry).
        infoView = new TextView(activity);
        infoView.setTextSize(15f);
        infoView.setTextColor(theme.primary);
        infoView.setSingleLine(true);
        infoView.setEllipsize(TextUtils.TruncateAt.END);
        infoView.setPadding(theme.dp(2), 0, theme.dp(4), 0);
        row.addView(infoView, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Right: the visible "全量扫描" button (becomes "停止扫描" while a scan runs).
        scanView = new TextView(activity);
        scanView.setTextSize(13f);
        scanView.setTextColor(theme.blue);
        scanView.setTypeface(scanView.getTypeface(), Typeface.BOLD);
        scanView.setSingleLine(true);
        scanView.setGravity(Gravity.CENTER);
        scanView.setPadding(theme.dp(10), theme.dp(6), theme.dp(12), theme.dp(6));
        scanView.setBackground(theme.selectorBackground());
        scanView.setClickable(true);
        scanView.setText("全量扫描");
        scanView.setOnClickListener(v -> {
            if (listener != null) listener.onScan();
        });
        row.addView(scanView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /**
     * Adds the box to {@code parent} (the panel overlay) and starts following the title area.
     * Returns {@code null} when the box could not be created.
     */
    public static HeaderBox attach(ViewGroup parent, Activity activity, View anchor,
                                   HostTheme theme, Listener listener) {
        try {
            HeaderBox header = new HeaderBox(activity, anchor, theme, listener);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    theme.dp(200), theme.dp(FIELD_HEIGHT_DP), Gravity.TOP | Gravity.LEFT);
            parent.addView(header.box, lp);
            header.place();
            header.handler.post(header.tracker);
            return header;
        } catch (Throwable t) {
            LogX.e("cannot attach header box", t);
            return null;
        }
    }

    /** Updates the single status line shown inside the box. */
    public void setInfo(CharSequence text) {
        if (destroyed) return;
        infoView.setText(text == null ? "" : text);
    }

    /** Switches the right-hand button between "全量扫描" and "停止扫描". */
    public void setScanning(boolean value) {
        if (destroyed) return;
        scanning = value;
        scanView.setText(value ? "停止扫描" : "全量扫描");
    }

    public boolean isScanning() {
        return scanning;
    }

    /** Stops tracking and removes the box from its parent. */
    public void destroy() {
        if (destroyed) return;
        destroyed = true;
        handler.removeCallbacks(tracker);
        try {
            ViewParent p = box.getParent();
            if (p instanceof ViewGroup) ((ViewGroup) p).removeView(box);
        } catch (Throwable ignored) {
            // best effort
        }
    }

    /** Places the box where the channel name is: after the back button, up to the right edge. */
    private void place() {
        try {
            if (activity.isFinishing()) {
                hide();
                return;
            }
            View decor = activity.getWindow().getDecorView();
            View parent = box.getParent() instanceof View ? (View) box.getParent() : null;
            if (parent == null || decor == null) return;

            int[] pLoc = new int[2];
            int[] dLoc = new int[2];
            int[] aLoc = new int[2];
            parent.getLocationOnScreen(pLoc);
            decor.getLocationOnScreen(dLoc);

            int h = theme.dp(FIELD_HEIGHT_DP);
            int anchorLeft;
            int topInDecor;
            if (anchor != null && anchor.isAttachedToWindow() && anchor.isShown()
                    && anchor.getWidth() > 0 && anchor.getHeight() > 0) {
                anchor.getLocationOnScreen(aLoc);
                anchorLeft = aLoc[0] - dLoc[0];
                topInDecor = (aLoc[1] - dLoc[1]) + (anchor.getHeight() - h) / 2;
            } else {
                // No title area recognised (unusual fork / mid-transition): park at the top.
                anchorLeft = theme.dp(52);
                topInDecor = theme.dp(8);
            }

            // LayoutParams are relative to the overlay's content box (its padding excluded).
            int left = anchorLeft + theme.dp(8) - (pLoc[0] - dLoc[0]) - parent.getPaddingLeft();
            int top = topInDecor - (pLoc[1] - dLoc[1]) - parent.getPaddingTop();
            int parentW = parent.getWidth() - parent.getPaddingLeft() - parent.getPaddingRight();
            int width = parentW - left - theme.dp(6);
            width = Math.max(theme.dp(150), width);

            if (left != lastLeft || top != lastTop || width != lastWidth) {
                lastLeft = left;
                lastTop = top;
                lastWidth = width;
                FrameLayout.LayoutParams lp = box.getLayoutParams() instanceof FrameLayout.LayoutParams
                        ? (FrameLayout.LayoutParams) box.getLayoutParams()
                        : new FrameLayout.LayoutParams(width, h, Gravity.TOP | Gravity.LEFT);
                lp.gravity = Gravity.TOP | Gravity.LEFT;
                lp.leftMargin = left;
                lp.topMargin = top;
                lp.width = width;
                lp.height = h;
                box.setLayoutParams(lp);
            }
            if (box.getVisibility() != View.VISIBLE) box.setVisibility(View.VISIBLE);
        } catch (Throwable t) {
            LogX.d("cannot place header box: " + t);
        }
    }

    private void hide() {
        if (box.getVisibility() != View.GONE) box.setVisibility(View.GONE);
    }

    // -------------------------------------------------------- title-area lookup ---

    /**
     * Finds the chat title container (Nagram XF / Telegram {@code ChatAvatarContainer}):
     * the smallest view group in the top strip that holds the topmost text (the channel name)
     * together with a second text (the subtitle). Names are never used, so obfuscation does
     * not matter; the pinned-message bar sits lower than the title and is therefore ignored.
     */
    public static View findAnchor(Activity activity) {
        try {
            View decor = activity.getWindow().getDecorView();
            int screenH = activity.getResources().getDisplayMetrics().heightPixels;
            int screenW = activity.getResources().getDisplayMetrics().widthPixels;
            int topLimit = (int) (screenH * 0.22f);

            List<View> texts = new ArrayList<>();
            Deque<View> queue = new ArrayDeque<>();
            queue.add(decor);
            int budget = WALK_BUDGET;
            int[] loc = new int[2];
            while (!queue.isEmpty() && budget-- > 0) {
                View v = queue.poll();
                if (v instanceof ViewGroup) {
                    ViewGroup g = (ViewGroup) v;
                    for (int i = 0; i < g.getChildCount(); i++) queue.add(g.getChildAt(i));
                } else if (isTextLike(v) && v.getWidth() > 0 && v.getHeight() > 0
                        && shown(v)) {
                    v.getLocationOnScreen(loc);
                    if (loc[1] >= 0 && loc[1] < topLimit) texts.add(v);
                }
            }
            if (texts.isEmpty()) return null;

            // The channel name is the topmost text of the strip (tie: the left-most one).
            View title = null;
            int bestY = Integer.MAX_VALUE;
            int bestX = Integer.MAX_VALUE;
            for (View v : texts) {
                v.getLocationOnScreen(loc);
                if (loc[1] < bestY - 2 || (Math.abs(loc[1] - bestY) <= 2 && loc[0] < bestX)) {
                    bestY = loc[1];
                    bestX = loc[0];
                    title = v;
                }
            }
            if (title == null) return null;

            View anchor = null;
            ViewParent p = title.getParent();
            int steps = 0;
            while (p instanceof ViewGroup && steps++ < 8) {
                ViewGroup g = (ViewGroup) p;
                // A full-width bar is the ActionBar / decor: stop before covering it.
                if (g.getWidth() > screenW * 0.85f) break;
                g.getLocationOnScreen(loc);
                if (loc[1] > topLimit) break;
                if (countTextLike(g, 80) >= 2) anchor = g;
                p = g.getParent();
            }
            if (anchor != null) return anchor;
            return title.getParent() instanceof View ? (View) title.getParent() : null;
        } catch (Throwable t) {
            LogX.d("title area lookup failed: " + t);
            return null;
        }
    }

    private static boolean shown(View v) {
        View cur = v;
        int guard = 0;
        while (cur != null && guard++ < 16) {
            if (cur.getVisibility() != View.VISIBLE) return false;
            ViewParent p = cur.getParent();
            cur = p instanceof View ? (View) p : null;
        }
        return true;
    }

    private static int countTextLike(ViewGroup root, int budget) {
        int n = 0;
        Deque<View> queue = new ArrayDeque<>();
        queue.add(root);
        while (!queue.isEmpty() && budget-- > 0) {
            View v = queue.poll();
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) queue.add(g.getChildAt(i));
            } else if (isTextLike(v) && v.getWidth() > 0 && shown(v)) {
                if (++n >= 2) return n;
            }
        }
        return n;
    }

    /** A text view is identified by a {@code setText(CharSequence)}-shaped method, not a name. */
    private static boolean isTextLike(View view) {
        if (view == null || view instanceof ViewGroup) return false;
        Class<?> cls = view.getClass();
        Boolean cached = TEXT_LIKE_CACHE.get(cls);
        if (cached != null) return cached;
        boolean ok = false;
        for (Method m : cls.getMethods()) {
            Class<?>[] ps = m.getParameterTypes();
            if (ps.length == 1 && ps[0] == CharSequence.class
                    && (m.getReturnType() == void.class || m.getReturnType() == boolean.class)
                    && !isFramework(m.getDeclaringClass())) {
                ok = true;
                break;
            }
        }
        TEXT_LIKE_CACHE.put(cls, ok);
        return ok;
    }

    private static boolean isFramework(Class<?> cls) {
        String n = cls.getName();
        return n.startsWith("android.") || n.startsWith("androidx.")
                || n.startsWith("java.") || n.startsWith("javax.")
                || n.startsWith("kotlin.");
    }
}