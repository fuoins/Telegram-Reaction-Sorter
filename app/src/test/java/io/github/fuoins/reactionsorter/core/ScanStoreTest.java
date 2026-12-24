package io.github.fuoins.reactionsorter.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Round-trip of the per-chat scan state that makes an interrupted scan resumable. */
public class ScanStoreTest {

    private static final long DIALOG = -1001234567890L;

    private static MessageSnapshot msg(int id, int reactions, String text) {
        List<MessageSnapshot.ReactionEntry> breakdown = new ArrayList<>();
        breakdown.add(new MessageSnapshot.ReactionEntry("👍", reactions));
        return new MessageSnapshot(id, 1_700_000_000 + id, 0L, text, reactions, breakdown);
    }

    @Test
    public void savedStateRoundTrips() throws Exception {
        File dir = Files.createTempDirectory("scanstore").toFile();
        File file = ScanStore.fileFor(dir, DIALOG);
        Set<Integer> done = new HashSet<>(Arrays.asList(0, 100, 200));
        ScanStore.State state = new ScanStore.State(777, 888, done,
                Arrays.asList(msg(5, 3, "hello"), msg(4, 2, "world")));

        assertTrue(ScanStore.save(file, state));

        ScanStore.State back = ScanStore.load(file);
        assertNotNull(back);
        assertEquals(777, back.anchorId);
        assertEquals(888, back.serverTotal);
        assertEquals(done, back.doneOffsets);
        assertEquals(2, back.snapshots.size());
        MessageSnapshot first = back.snapshots.get(0);
        assertEquals(5, first.messageId);
        assertEquals(3, first.totalReactions);
        assertEquals("hello", first.text);
        assertEquals(1, first.breakdown.size());
        assertEquals("👍", first.breakdown.get(0).label);
        assertEquals(3, first.breakdown.get(0).count);
    }

    @Test
    public void savingAgainReplacesThePreviousState() throws Exception {
        File dir = Files.createTempDirectory("scanstore").toFile();
        File file = ScanStore.fileFor(dir, DIALOG);
        assertTrue(ScanStore.save(file, new ScanStore.State(500, 888,
                new HashSet<>(Arrays.asList(0, 100, 200)), Arrays.asList(msg(1, 1, "a")))));

        assertTrue(ScanStore.save(file, new ScanStore.State(500, 888,
                new HashSet<>(Arrays.asList(0, 100, 200, 300)),
                Arrays.asList(msg(10, 7, "fresh")))));

        ScanStore.State back = ScanStore.load(file);
        assertNotNull(back);
        assertEquals(4, back.doneOffsets.size());
        assertEquals(1, back.snapshots.size());
        assertEquals(10, back.snapshots.get(0).messageId);
    }

    @Test
    public void missingOrCorruptFileLoadsAsNull() throws Exception {
        File dir = Files.createTempDirectory("scanstore").toFile();
        assertNull(ScanStore.load(ScanStore.fileFor(dir, 42)));

        File bad = new File(dir, "bad.bin");
        try (FileOutputStream out = new FileOutputStream(bad)) {
            out.write(new byte[]{1, 2, 3, 4, 5, 6, 7, 8});
        }
        assertNull(ScanStore.load(bad));
    }

    @Test
    public void deleteRemovesTheSavedFile() throws Exception {
        File dir = Files.createTempDirectory("scanstore").toFile();
        File file = ScanStore.fileFor(dir, DIALOG);
        assertTrue(ScanStore.save(file, new ScanStore.State(1, 2,
                new HashSet<>(Arrays.asList(0)), new ArrayList<>())));
        assertTrue(file.isFile());

        ScanStore.delete(file);

        assertFalse(file.exists());
        assertNull(ScanStore.load(file));
    }
}