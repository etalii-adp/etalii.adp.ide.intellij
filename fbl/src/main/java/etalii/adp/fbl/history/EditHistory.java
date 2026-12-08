package etalii.adp.fbl.history;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import etalii.adp.fbl.Edit;
import etalii.adp.fbl.Splice;

/**
 * The history of one body (FBL §7.1): each edit with the splices that undo it and the digests of
 * the body before and after it. A snapshot edit keeps the whole body before it as well; its undo
 * gives the same bytes as the inverse splices.
 */
final class EditHistory {

    private final Deque<HistoryEntry> undo = new ArrayDeque<>();
    private final Deque<HistoryEntry> redo = new ArrayDeque<>();

    boolean canUndo() {
        return !undo.isEmpty();
    }

    boolean canRedo() {
        return !redo.isEmpty();
    }

    void record(byte[] before, byte[] after, Edit edit) {
        undo.push(new HistoryEntry(
                edit,
                Edit.inverse(before, edit.splices()),
                digest(before),
                digest(after),
                edit.snapshot() ? before : null));
        redo.clear();
    }

    HistoryEntry peekUndo() {
        return undo.element();
    }

    HistoryEntry peekRedo() {
        return redo.element();
    }

    void undone() {
        redo.push(undo.pop());
    }

    void redone() {
        undo.push(redo.pop());
    }

    /**
     * Carries every entry over an edit that is no step of the history (FBL 0.7 §7.1): {@code through}, already applied,
     * which made the file {@code current}. Each entry's splices are moved by the bytes the edit added or removed before
     * them, and its digests are those of the files the entries now lead through. When the edit overlaps an entry's
     * splices, the history is cleared: that entry cannot be undone without undoing the edit.
     */
    void carryOver(byte[] current, List<Splice> through) {
        List<HistoryEntry> undone = new ArrayList<>();
        byte[] state = current;
        List<Splice> outside = through;
        for (HistoryEntry entry : undo) {
            List<Splice> inverse = moved(entry.inverse(), outside);
            List<Splice> earlier = inverse == null ? null : moved(outside, entry.inverse());
            if (earlier == null) {
                clear();
                return;
            }
            byte[] before = Edit.apply(state, inverse);
            undone.add(new HistoryEntry(new Edit(Edit.inverse(state, inverse)), inverse, digest(before), digest(state), null));
            outside = earlier;
            state = before;
        }
        List<HistoryEntry> redone = new ArrayList<>();
        state = current;
        outside = through;
        for (HistoryEntry entry : redo) {
            List<Splice> splices = moved(entry.edit().splices(), outside);
            List<Splice> later = splices == null ? null : moved(outside, entry.edit().splices());
            if (later == null) {
                clear();
                return;
            }
            byte[] after = Edit.apply(state, splices);
            redone.add(new HistoryEntry(new Edit(splices), Edit.inverse(state, splices), digest(state), digest(after), null));
            outside = later;
            state = after;
        }
        undo.clear();
        undo.addAll(undone);
        redo.clear();
        redo.addAll(redone);
    }

    /**
     * {@code splices} with their offsets moved over {@code through}, both in the offsets of one file: by the bytes every
     * splice of {@code through} that ends before one (or inserts where it starts) adds or removes. Null when the two overlap.
     */
    private static List<Splice> moved(List<Splice> splices, List<Splice> through) {
        List<Splice> moved = new ArrayList<>(splices.size());
        for (Splice splice : splices) {
            int shift = 0;
            for (Splice other : through) {
                if (other.start() < splice.end() && splice.start() < other.end()) {
                    return null;
                }
                if (other.end() <= splice.start()) {
                    shift += other.text().getBytes(StandardCharsets.UTF_8).length - (other.end() - other.start());
                }
            }
            moved.add(new Splice(splice.operation(), splice.start() + shift, splice.end() + shift, splice.text()));
        }
        return moved;
    }

    void clear() {
        undo.clear();
        redo.clear();
    }

    /** The SHA-256 digest of {@code bytes}. */
    static byte[] digest(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (NoSuchAlgorithmException e) {
            // Every Java platform is required to provide SHA-256.
            throw new IllegalStateException(e);
        }
    }
}
