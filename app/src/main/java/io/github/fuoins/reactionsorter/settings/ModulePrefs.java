package io.github.fuoins.reactionsorter.settings;

import android.content.Context;
import android.content.SharedPreferences;

import io.github.fuoins.reactionsorter.core.ReactionRanker;
import io.github.fuoins.reactionsorter.util.LogX;

/**
 * Preferences written by the module's own SettingsActivity and read from the hooked process.
 *
 * <p>How the hooked process reads them depends on the framework:
 * <ul>
 *   <li>legacy Xposed API (LSPosed 1.x): {@code XSharedPreferences} on the module app's own
 *       {@code shared_prefs/module_prefs.xml} — see {@link LegacyPrefsSource};</li>
 *   <li>libxposed API 102 (current LSPosed / Vector): {@code XposedInterface.getRemotePreferences},
 *       which is backed by the framework daemon rather than the module app's files — see
 *       {@link ModernPrefsSource}. The settings screen writes to that same remote group through
 *       the libxposed service connection in {@link ModuleApp} / {@link RemotePrefsSync}.</li>
 * </ul>
 * The source is installed once by the framework entry point. Without a source (e.g. inside the
 * settings app itself) every getter returns its default.
 */
public final class ModulePrefs {

    /** Pluggable backend of the preference values read in the hooked process. */
    public interface PrefsSource {
        /** Re-read the underlying store (cheap; called at most once per cache TTL). */
        void refresh();

        boolean getBoolean(String key, boolean defaultValue);

        String getString(String key, String defaultValue);
    }

    public static final String MODULE_PACKAGE = "io.github.fuoins.reactionsorter";
    public static final String PREFS_NAME = "module_prefs";

    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_SHOW_FAB = "show_fab";
    public static final String KEY_MENU_ENTRY = "menu_entry";
    public static final String KEY_SORT_MODE = "sort_mode";
    public static final String KEY_DESCENDING = "descending";
    public static final String KEY_ONLY_REACTED = "only_reacted";
    public static final String KEY_MERGE_ALBUMS = "merge_albums";
    public static final String KEY_MIN_REACTIONS = "min_reactions";
    public static final String KEY_TOP_N = "top_n";
    public static final String KEY_VERBOSE = "verbose";
    public static final String KEY_AUTO_FULL_SCAN = "auto_full_scan";
    public static final String KEY_SCAN_LIMIT = "scan_limit";
    /** Server-side full-history scan. This is the only path that reads the whole chat. */
    public static final String KEY_ONLINE_SCAN = "online_scan";
    public static final String KEY_ONLINE_CONCURRENCY = "online_concurrency";

    public static final int DEFAULT_SCAN_LIMIT = 20_000;
    public static final int DEFAULT_ONLINE_CONCURRENCY = 4;
    public static final ReactionRanker.SortMode DEFAULT_SORT_MODE =
            ReactionRanker.SortMode.REACTIONS_DESC;

    private static final long CACHE_TTL_MS = 3_000L;
    private static volatile PrefsSource source;
    private static volatile long lastRead;
    private static volatile ReactionRanker.Options cachedOptions;
    private static volatile ReactionRanker.SortMode cachedSortMode = DEFAULT_SORT_MODE;
    private static volatile boolean cachedEnabled = true;
    /** The floating button is only a compatibility fallback now; off by default. */
    private static volatile boolean cachedShowFab = false;
    private static volatile boolean cachedMenuEntry = true;
    private static volatile boolean cachedAutoFullScan = true;
    /** Scan the whole server history as soon as the panel opens. On by default: this is the
     *  whole point of the module — local cache is only a subset of the chat. */
    private static volatile boolean cachedOnlineScan = true;
    private static volatile int cachedScanLimit = DEFAULT_SCAN_LIMIT;
    private static volatile int cachedOnlineConcurrency = DEFAULT_ONLINE_CONCURRENCY;

    private ModulePrefs() {}

    private static SharedPreferences writer(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static SharedPreferences local(Context context) {
        return writer(context);
    }

    public static void installSource(PrefsSource value) {
        source = value;
        lastRead = 0L;
    }

    private static synchronized void refreshIfStale() {
        long now = System.currentTimeMillis();
        if (cachedOptions != null && now - lastRead < CACHE_TTL_MS) return;
        PrefsSource prefs = source;
        if (prefs != null) {
            try {
                prefs.refresh();
            } catch (Throwable t) {
                LogX.d("prefs refresh failed: " + t);
            }
        }
        cachedEnabled = bool(prefs, KEY_ENABLED, true);
        cachedShowFab = bool(prefs, KEY_SHOW_FAB, false);
        cachedMenuEntry = bool(prefs, KEY_MENU_ENTRY, true);
        cachedAutoFullScan = bool(prefs, KEY_AUTO_FULL_SCAN, true);
        cachedOnlineScan = bool(prefs, KEY_ONLINE_SCAN, true);
        cachedSortMode = ReactionRanker.SortMode.parse(
                string(prefs, KEY_SORT_MODE, DEFAULT_SORT_MODE.name()), DEFAULT_SORT_MODE);
        cachedScanLimit = parseNonNegative(string(prefs, KEY_SCAN_LIMIT,
                String.valueOf(DEFAULT_SCAN_LIMIT)), DEFAULT_SCAN_LIMIT);
        cachedOnlineConcurrency = parseNonNegative(string(prefs, KEY_ONLINE_CONCURRENCY,
                String.valueOf(DEFAULT_ONLINE_CONCURRENCY)), DEFAULT_ONLINE_CONCURRENCY);
        ReactionRanker.Options options = new ReactionRanker.Options();
        options.descending = bool(prefs, KEY_DESCENDING, true);
        options.onlyReacted = bool(prefs, KEY_ONLY_REACTED, true);
        options.mergeAlbums = bool(prefs, KEY_MERGE_ALBUMS, true);
        options.minReactions = parseNonNegative(string(prefs, KEY_MIN_REACTIONS, "1"), 1);
        options.topN = parseNonNegative(string(prefs, KEY_TOP_N, "0"), 0);
        cachedOptions = options;
        LogX.setVerbose(bool(prefs, KEY_VERBOSE, false));
        lastRead = now;
    }

    private static boolean bool(PrefsSource prefs, String key, boolean fallback) {
        if (prefs == null) return fallback;
        try {
            return prefs.getBoolean(key, fallback);
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static String string(PrefsSource prefs, String key, String fallback) {
        if (prefs == null) return fallback;
        try {
            String value = prefs.getString(key, fallback);
            return value == null ? fallback : value;
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static int parseNonNegative(String raw, int fallback) {
        try {
            return Math.max(0, Integer.parseInt(raw == null ? "" : raw.trim()));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public static boolean isEnabled() {
        refreshIfStale();
        return cachedEnabled;
    }

    /** Show the small floating button (compatibility fallback when menu injection fails). */
    public static boolean showFloatingEntry() {
        refreshIfStale();
        return cachedShowFab;
    }

    /** Inject the "回应排行" row into the chat's three-dot menu. */
    public static boolean menuEntryEnabled() {
        refreshIfStale();
        return cachedMenuEntry;
    }

    public static ReactionRanker.SortMode sortMode() {
        refreshIfStale();
        // Only the two reaction-based orders are offered now. A value saved by an older
        // version (date / chat order) must not leak into the new two-option UI.
        ReactionRanker.SortMode mode = cachedSortMode;
        if (mode != ReactionRanker.SortMode.REACTIONS_DESC
                && mode != ReactionRanker.SortMode.REACTIONS_ASC) {
            return DEFAULT_SORT_MODE;
        }
        return mode;
    }

    /** Scan the local message store immediately as a fast first result / offline fallback. */
    public static boolean autoFullScan() {
        refreshIfStale();
        return cachedAutoFullScan;
    }

    /**
     * Fetch reaction counts for the whole server history through messages.getHistory.
     * Metadata only — no media bytes are downloaded. On by default; user can disable it.
     */
    public static boolean onlineScanEnabled() {
        refreshIfStale();
        return cachedOnlineScan;
    }

    /** Max number of messages a single scan may examine (shared by local DB and online). */
    public static int scanLimit() {
        refreshIfStale();
        return Math.max(100, cachedScanLimit);
    }

    /** Parallel RPCs per wave, clamped by OnlineScanPlan. */
    public static int onlineConcurrency() {
        refreshIfStale();
        return cachedOnlineConcurrency;
    }

    public static ReactionRanker.Options options() {
        refreshIfStale();
        ReactionRanker.Options source = cachedOptions;
        // Hand out a copy so the panel cannot mutate the cached values. sortMode stays null
        // here: the panel sets the explicit mode chosen in the bottom bar.
        ReactionRanker.Options copy = new ReactionRanker.Options();
        copy.descending = source.descending;
        copy.onlyReacted = source.onlyReacted;
        copy.mergeAlbums = source.mergeAlbums;
        copy.minReactions = source.minReactions;
        copy.topN = source.topN;
        return copy;
    }

    /** Called by the settings screen after saving so the hooked process picks up changes promptly. */
    public static void markDirty() {
        lastRead = 0L;
    }
}
