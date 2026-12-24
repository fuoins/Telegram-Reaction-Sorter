package io.github.fuoins.reactionsorter.core;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ScopeTest {

    @Test
    public void includesNagramXfAndOfficialTelegram() {
        assertTrue(Scope.isSupported("org.telegram.messenger"));
        assertTrue(Scope.isSupported("org.telegram.messenger.web"));
        assertTrue(Scope.isSupported("nu.gpu.nagramx"));
        assertTrue(Scope.isSupported("fork.risin42.nagramx"));
    }

    @Test
    public void rejectsUnrelatedOrNull() {
        assertFalse(Scope.isSupported(null));
        assertFalse(Scope.isSupported(""));
        assertFalse(Scope.isSupported("com.example.telegram"));
        assertFalse(Scope.isSupported("org.telegram"));
    }
}
