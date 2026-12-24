package io.github.fuoins.reactionsorter.core;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Saves one chat's online scan state (the reaction snapshots plus the paging progress) to a
 * small private file, so leaving the chat or closing the app does not throw away what was
 * already fetched — the next "继续扫描" picks up from the pages that are still missing.
 *
 * <p>Pure Java ({@link File} only, no Android types) so the round-trip is unit-tested on a
 * plain JVM. Files live under the host app's private {@code files/reaction_sorter/} directory
 * ({@link #fileFor}); nothing is uploaded anywhere.
 */
public final class ScanStore {

    private static final int MAGIC = 0x52535231; // "RSR1"
    private static final int VERSION = 1;
    /** Defensive limits so a corrupt file can never allocate huge arrays. */
    private static final int MAX_OFFSETS = 4_000;
    private static final int MAX_BREAKDOWN = 512;

    private ScanStore() {}

    /** Immutable state of one chat's saved scan. */
    public static final class State {
        public final int anchorId;
        public final int serverTotal;
        public final Set<Integer> doneOffsets;
        public final List<MessageSnapshot> snapshots;

        public State(int anchorId, int serverTotal, Set<Integer> doneOffsets,
                     List<MessageSnapshot> snapshots) {
            this.anchorId = Math.max(0, anchorId);
            this.serverTotal = Math.max(0, serverTotal);
            Set<Integer> offsets = new HashSet<>();
            if (doneOffsets != null) {
                for (Integer offset : doneOffsets) if (offset != null) offsets.add(offset);
            }
            this.doneOffsets = offsets;
            this.snapshots = snapshots == null
                    ? Collections.<MessageSnapshot>emptyList()
                    : new ArrayList<>(snapshots);
        }
    }

    /** The private per-chat state file: {@code <filesDir>/reaction_sorter/scan_<dialogId>.bin}. */
    public static File fileFor(File filesDir, long dialogId) {
        return new File(new File(filesDir, "reaction_sorter"), "scan_" + dialogId + ".bin");
    }

    /** Writes the state atomically (tmp file + rename). Returns {@code false} on any failure. */
    public static boolean save(File file, State state) {
        if (file == null || state == null) return false;
        File dir = file.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return false;
        File tmp = new File(file.getAbsolutePath() + ".tmp");
        try (DataOutputStream out = new DataOutputStream(
                new BufferedOutputStream(new FileOutputStream(tmp)))) {
            out.writeInt(MAGIC);
            out.writeInt(VERSION);
            out.writeInt(state.anchorId);
            out.writeInt(state.serverTotal);

            List<Integer> offsets = new ArrayList<>(state.doneOffsets);
            Collections.sort(offsets);
            out.writeInt(offsets.size());
            for (int offset : offsets) out.writeInt(offset);

            out.writeInt(state.snapshots.size());
            for (MessageSnapshot m : state.snapshots) {
                out.writeInt(m.messageId);
                out.writeInt(m.date);
                out.writeLong(m.groupedId);
                out.writeUTF(cap(m.text, 200));
                out.writeInt(m.totalReactions);
                out.writeInt(m.breakdown.size());
                for (MessageSnapshot.ReactionEntry e : m.breakdown) {
                    out.writeUTF(cap(e.label, 120));
                    out.writeInt(e.count);
                }
            }
            out.flush();
        } catch (Throwable t) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return false;
        }
        if (file.exists() && !file.delete()) {
            // Rename may still replace the old file on most file systems; report accordingly.
        }
        boolean ok = tmp.renameTo(file);
        if (!ok) //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        return ok;
    }

    /** Reads a saved state, or {@code null} when the file is missing / corrupt / old format. */
    public static State load(File file) {
        if (file == null || !file.isFile()) return null;
        try (DataInputStream in = new DataInputStream(
                new BufferedInputStream(new FileInputStream(file)))) {
            if (in.readInt() != MAGIC) return null;
            if (in.readInt() != VERSION) return null;
            int anchor = in.readInt();
            int total = in.readInt();
            int offsetCount = in.readInt();
            if (offsetCount < 0 || offsetCount > MAX_OFFSETS) return null;
            Set<Integer> offsets = new HashSet<>();
            for (int i = 0; i < offsetCount; i++) offsets.add(in.readInt());

            int count = in.readInt();
            if (count < 0 || count > ReactionRepository.MAX_PER_DIALOG) return null;
            List<MessageSnapshot> snapshots = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                int id = in.readInt();
                int date = in.readInt();
                long groupedId = in.readLong();
                String text = in.readUTF();
                int totalReactions = in.readInt();
                int breakdownCount = in.readInt();
                if (breakdownCount < 0 || breakdownCount > MAX_BREAKDOWN) return null;
                List<MessageSnapshot.ReactionEntry> breakdown =
                        new ArrayList<>(breakdownCount);
                for (int j = 0; j < breakdownCount; j++) {
                    breakdown.add(new MessageSnapshot.ReactionEntry(in.readUTF(), in.readInt()));
                }
                if (id != 0) {
                    snapshots.add(new MessageSnapshot(id, date, groupedId, text,
                            totalReactions, breakdown));
                }
            }
            return new State(anchor, total, offsets, snapshots);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Removes the saved state of a chat (used by "清空已保存结果，重新扫描"). */
    public static void delete(File file) {
        try {
            if (file != null && file.exists()) //noinspection ResultOfMethodCallIgnored
                file.delete();
        } catch (Throwable ignored) {
            // best effort
        }
    }

    private static String cap(String value, int maxChars) {
        if (value == null) return "";
        return value.length() <= maxChars ? value : value.substring(0, maxChars);
    }
}