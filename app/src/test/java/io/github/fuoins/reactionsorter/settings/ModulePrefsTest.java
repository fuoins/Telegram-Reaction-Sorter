package io.github.fuoins.reactionsorter.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

import io.github.fuoins.reactionsorter.core.ReactionRanker;

public class ModulePrefsTest {

    @After
    public void tearDown() {
        // Restore the "no source installed" state used by the settings app.
        ModulePrefs.installSource(null);
        ModulePrefs.markDirty();
    }

    @Test
    public void defaultsApplyWithoutSource() {
        ModulePrefs.installSource(null);
        ModulePrefs.markDirty();
        assertTrue(ModulePrefs.isEnabled());
        assertTrue(ModulePrefs.menuEntryEnabled());
        assertFalse(ModulePrefs.showFloatingEntry());
        assertTrue(ModulePrefs.onlineScanEnabled());
        assertTrue(ModulePrefs.autoFullScan());
        assertEquals(ModulePrefs.DEFAULT_SCAN_LIMIT, ModulePrefs.scanLimit());
        assertEquals(ModulePrefs.DEFAULT_ONLINE_CONCURRENCY, ModulePrefs.onlineConcurrency());
        assertEquals(ModulePrefs.DEFAULT_SORT_MODE, ModulePrefs.sortMode());
    }

    @Test
    public void readsValuesFromInstalledSource() {
        ModulePrefs.installSource(new ModulePrefs.PrefsSource() {
            @Override
            public void refresh() {
            }

            @Override
            public boolean getBoolean(String key, boolean defaultValue) {
                if (ModulePrefs.KEY_ENABLED.equals(key)) return false;
                if (ModulePrefs.KEY_ONLINE_SCAN.equals(key)) return false;
                return defaultValue;
            }

            @Override
            public String getString(String key, String defaultValue) {
                if (ModulePrefs.KEY_SCAN_LIMIT.equals(key)) return "500";
                if (ModulePrefs.KEY_ONLINE_CONCURRENCY.equals(key)) return "2";
                if (ModulePrefs.KEY_SORT_MODE.equals(key)) return ReactionRanker.SortMode.REACTIONS_ASC.name();
                return defaultValue;
            }
        });
        ModulePrefs.markDirty();
        assertFalse(ModulePrefs.isEnabled());
        assertTrue(ModulePrefs.menuEntryEnabled()); // untouched key returns the default passed in
        assertFalse(ModulePrefs.onlineScanEnabled());
        assertEquals(500, ModulePrefs.scanLimit());
        assertEquals(2, ModulePrefs.onlineConcurrency());
        assertEquals(ReactionRanker.SortMode.REACTIONS_ASC, ModulePrefs.sortMode());
    }
}
