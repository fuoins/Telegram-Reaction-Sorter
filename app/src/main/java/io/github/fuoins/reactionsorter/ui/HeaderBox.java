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
 * <p>Geometry mirrors what the host does when chat search is active (Nagram XF / Telegram
 * {@code ActionBar}): the field starts right after the round back button
 * ({@code menuLeft = dp(66)} is the host's own value; we use a slightly smaller inset so the
 * box is a bit wider) and runs to the right edge. Vertically it is centred on the visible
 * header strip, which is derived from where the title / subtitle text views actually sit —
 * not from the bar's whole height, because in edge-to-edge builds that includes the status
 * bar inset and extra glass padding as well.
 *
 * <p>The box has two text lines: the main line ({@code 回应排行 · 1234 条 · 最高 67}) and a
 * smaller detail line ({@code 有回应 456 · 合计 7890 · 已扫 300/500}). The right-hand button
 * switches between "全量扫描" and "停止扫描".
 *
 * <p>The box is added to the panel's own overlay (not to the host hierarchy), so removing the
 * overlay removes it too. A light-weight tracker re-reads the title text position a few times
 * per second while the panel is open so the box follows the header when it slides/animates.
 */
public final class HeaderBox {

    /** Receives taps on the back arrow and on the "全量扫描" button. */
    public interface Listener {
        void onClose();

        void onScan();
    }

    /**
     * What the header lookup found. Kept together so placement can use the real text views
     * instead of guessing from one container rectangle.
     */
    public static final class Area {
        /** Channel name text view (topmost text inside the header strip); may be null. */
        public final View title;
        /** Subtitle text view sitting right below the title (e.g. "17 位订阅者"); may be null. */
        public final View subtitle;
        /** Title container (Nagram XF / Telegram {@code ChatAvatarContainer}); may be null. */
        public final View container;
        /** Full-width ancestor of the title (the ActionBar); may be null. */
        public final View bar;

        Area(View title, View subtitle, View container, View bar) {
            this.title = title;
            this.subtitle = subtitle;
            this.container = container;
            this.bar = bar;
        }

        /** View to hand to {@link HostTheme} (it walks up to the ActionBar from here). */
        public View themeAnchor() {
            return container != null ? container : title;
        }
    }

    private static final String TAG = "reaction_sorter_header_box";
    /** Tall enough for the two text lines; the host's own search field is 36dp. */
    private static final int FIELD_HEIGHT_DP = 50;
    /** Left inset after the round back button. Host chat search uses 66dp; a bit wider here. */
    private static final int LEFT_INSET_DP = 58;
    private static final int RIGHT_INSET_DP = 6;
    private static final long TRACK_MS = 150;
    private static final int WALK_BUDGET = 1500;

    private static final Map<Class<?>, Boolean> TEXT_LIKE_CACHE = new HashMap<>();

    private final Activity activity;
    private final Area area;
    private final HostTheme theme;
    private final FrameLayout box;
    private final TextView infoView;
    private final TextView subView;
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
    /** Label shown when no scan is running: "全量扫描" or "继续扫描" (partial result saved). */
    private CharSequence idleLabel = "全量扫描";
    private int lastLeft = -1, lastTop = -1, lastWidth = -1;

    private HeaderBox(Activity activity, Area area, HostTheme theme, final Listener listener) {
        this.activity = activity;
        this.area = area;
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
        row.addView(back, new LinearLayout.LayoutParams(theme.dp(34),
                ViewGroup.LayoutParams.MATCH_PARENT));

        // Middle: two lines — main status and a smaller detail line.
        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setGravity(Gravity.CENTER_VERTICAL);
        texts.setPadding(theme.dp(4), 0, theme.dp(4), 0);

        infoView = new TextView(activity);
        infoView.setTextSize(14f);
        infoView.setTextColor(theme.primary);
        infoView.setTypeface(infoView.getTypeface(), Typeface.BOLD);
        infoView.setSingleLine(true);
        infoView.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(infoView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        subView = new TextView(activity);
        subView.setTextSize(11f);
        subView.setTextColor(theme.secondary);
        subView.setSingleLine(true);
        subView.setEllipsize(TextUtils.TruncateAt.END);
        subView.setPadding(0, theme.dp(1), 0, 0);
        texts.addView(subView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        // Right: the visible "全量扫描" button (becomes "停止扫描" while a scan runs).
        scanView = new TextView(activity);
        scanView.setTextSize(13f);
        scanView.setTextColor(theme.blue);
        scanView.setTypeface(scanView.getTypeface(), Typeface.BOLD);
        scanView.setSingleLine(true);
        scanView.setGravity(Gravity.CENTER);
        scanView.setPadding(theme.dp(8), theme.dp(6), theme.dp(12), theme.dp(6));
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
    public static HeaderBox attach(ViewGroup parent, Activity activity, Area area,
                                   HostTheme theme, Listener listener) {
        try {
            HeaderBox header = new HeaderBox(activity, area, theme, listener);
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

    /** Updates the two status lines shown inside the box. */
    public void setLines(CharSequence main, CharSequence sub) {
        if (destroyed) return;
        infoView.setText(main == null ? "" : main);
        subView.setText(sub == null ? "" : sub);
    }

    /** Sets what the right-hand button says while no scan is running ("全量扫描" / "继续扫描"). */
    public void setScanLabel(CharSequence label) {
        if (destroyed) return;
        idleLabel = label == null || label.length() == 0 ? "全量扫描" : label;
        if (!scanning) scanView.setText(idleLabel);
    }

    /** Switches the right-hand button between the idle label and "停止扫描". */
    public void setScanning(boolean value) {
        if (destroyed) return;
        scanning = value;
        scanView.setText(value ? "停止扫描" : idleLabel);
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

    /** Places the box on the visible header strip: after the back button, up to the right edge. */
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
            int[] vLoc = new int[2];
            parent.getLocationOnScreen(pLoc);
            decor.getLocationOnScreen(dLoc);

            int screenW = decor.getWidth() > 0
                    ? decor.getWidth() : activity.getResources().getDisplayMetrics().widthPixels;
            int screenH = decor.getHeight() > 0
                    ? decor.getHeight() : activity.getResources().getDisplayMetrics().heightPixels;

            int h = theme.dp(FIELD_HEIGHT_DP);
            int centerInDecor;
            int barLeft = 0;
            int barRight = screenW;
            int barBottomInDecor = -1;

            if (usable(area.bar, dLoc, screenH)) {
                area.bar.getLocationOnScreen(vLoc);
                barLeft = vLoc[0] - dLoc[0];
                barRight = barLeft + area.bar.getWidth();
                barBottomInDecor = (vLoc[1] - dLoc[1]) + area.bar.getHeight();
            }

            boolean haveTitle = usable(area.title, dLoc, screenH);
            boolean haveSub = haveTitle && usable(area.subtitle, dLoc, screenH);
            if (haveTitle) {
                area.title.getLocationOnScreen(vLoc);
                int top = vLoc[1] - dLoc[1];
                int bottom = top + area.title.getHeight();
                if (haveSub) {
                    area.subtitle.getLocationOnScreen(vLoc);
                    int subTop = vLoc[1] - dLoc[1];
                    if (subTop >= top - 4) bottom = Math.max(bottom, subTop + area.subtitle.getHeight());
                }
                centerInDecor = (top + bottom) / 2;
                if (!haveSub && barBottomInDecor > 0) {
                    // No subtitle line to pair with: the strip's own height is the reliable
                    // reference (the bar's bottom edge ends the visible header strip).
                    int stripH = theme.dp(screenW > screenH ? 48 : 56);
                    centerInDecor = barBottomInDecor - stripH / 2;
                }
            } else if (barBottomInDecor > 0) {
                int stripH = theme.dp(screenW > screenH ? 48 : 56);
                centerInDecor = barBottomInDecor - stripH / 2;
            } else {
                // No title text recognised (unusual fork / mid-transition): park where the
                // header strip normally sits (status bar + half an action bar).
                int status = statusBarHeight();
                centerInDecor = status + theme.dp(30);
            }

            int leftInDecor = Math.max(barLeft, 0) + theme.dp(LEFT_INSET_DP);
            int rightInDecor = Math.min(barRight, screenW) - theme.dp(RIGHT_INSET_DP);
            int width = Math.max(theme.dp(150), rightInDecor - leftInDecor);
            int topInDecor = centerInDecor - h / 2;

            // LayoutParams are relative to the overlay's content box (its padding excluded).
            int left = leftInDecor - (pLoc[0] - dLoc[0]) - parent.getPaddingLeft();
            int top = topInDecor - (pLoc[1] - dLoc[1]) - parent.getPaddingTop();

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

    private boolean usable(View v, int[] decorLoc, int screenH) {
        if (v == null || !v.isAttachedToWindow() || !v.isShown()) return false;
        if (v.getWidth() <= 0 || v.getHeight() <= 0) return false;
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        int y = loc[1] - decorLoc[1];
        // Only trust views that sit in the top strip of the window.
        return y >= -theme.dp(4) && y < screenH * 0.3f;
    }

    private int statusBarHeight() {
        try {
            int id = activity.getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (id > 0) return activity.getResources().getDimensionPixelSize(id);
        } catch (Throwable ignored) {
            // fall through
        }
        return theme.dp(28);
    }

    // -------------------------------------------------------- title-area lookup ---

    /**
     * Finds the chat title strip (Nagram XF / Telegram {@code ChatAvatarContainer}):
     * the topmost text in the top strip is the channel name; its sibling text in the same
     * container is the subtitle; the first full-width ancestor is the ActionBar.
     * Names are never used, so obfuscation does not matter.
     */
    public static Area findArea(Activity activity) {
        try {
            View decor = activity.getWindow().getDecorView();
            int screenH = activity.getResources().getDisplayMetrics().heightPixels;
            int screenW = activity.getResources().getDisplayMetrics().widthPixels;
            int topLimit = (int) (screenH * 0.30f);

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
            if (texts.isEmpty()) return new Area(null, null, null, null);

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
            if (title == null) return new Area(null, null, null, null);

            View container = null;
            View bar = null;
            ViewParent p = title.getParent();
            int steps = 0;
            while (p instanceof ViewGroup && steps++ < 10) {
                ViewGroup g = (ViewGroup) p;
                if (g.getWidth() >= screenW * 0.9f) {
                    // First full-width ancestor: the ActionBar (also the horizontal reference).
                    g.getLocationOnScreen(loc);
                    if (loc[1] <= topLimit + (int) (screenH * 0.05f)) bar = g;
                    break;
                }
                if (g.getWidth() > 0 && container == null) {
                    g.getLocationOnScreen(loc);
                    if (loc[1] <= topLimit) {
                        if (countTextLike(g, 80) >= 2) container = g;
                    }
                }
                p = g.getParent();
            }
            if (container == null && title.getParent() instanceof View) {
                container = (View) title.getParent();
            }

            // Subtitle: another text inside the same container, below the title, nearest first.
            View subtitle = null;
            if (container instanceof ViewGroup) {
                int[] tLoc = new int[2];
                title.getLocationOnScreen(tLoc);
                int bestDelta = Integer.MAX_VALUE;
                for (View v : texts) {
                    if (v == title || !isInside(v, container)) continue;
                    v.getLocationOnScreen(loc);
                    int delta = loc[1] - tLoc[1];
                    if (delta > 2 && delta < bestDelta) {
                        bestDelta = delta;
                        subtitle = v;
                    }
                }
            }
            return new Area(title, subtitle, container, bar);
        } catch (Throwable t) {
            LogX.d("title area lookup failed: " + t);
            return new Area(null, null, null, null);
        }
    }

    private static boolean isInside(View v, View ancestor) {
        ViewParent p = v.getParent();
        int guard = 0;
        while (p instanceof View && guard++ < 12) {
            if (p == ancestor) return true;
            p = ((View) p).getParent();
        }
        return false;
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