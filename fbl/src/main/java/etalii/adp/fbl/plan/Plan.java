package etalii.adp.fbl.plan;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import etalii.adp.fbl.Splice;
import etalii.adp.fbl.SpliceOperation;
import etalii.adp.fbl.rule.BodyReading;
import etalii.adp.fbl.rule.RefusedException;
import etalii.adp.fbl.text.Span;

/** The splices of one edit while it is being planned, against the body before the edit. */
public final class Plan {

    private final List<Splice> splices = new ArrayList<>();
    private final BodyReading reading;
    private boolean snapshot;
    private final Set<String> added;

    public Plan(BodyReading reading) {
        this(reading, Set.of());
    }

    /** @param added the ids the earlier adds of the same transaction give, which a relation of it may name as its end (FBL §6.4) */
    public Plan(BodyReading reading, Set<String> added) {
        this.reading = reading;
        this.added = added;
    }

    /** The ids the earlier adds of the same transaction give, which the body does not hold yet. */
    public Set<String> added() {
        return added;
    }

    public BodyReading reading() {
        return reading;
    }

    public List<Splice> splices() {
        return Collections.unmodifiableList(splices);
    }

    public boolean snapshot() {
        return snapshot;
    }

    public void setSnapshot(boolean value) {
        snapshot = value;
    }

    public void add(SpliceOperation operation, int start, int end, String text) {
        if (start == end && text.isEmpty()) {
            return;
        }
        splices.add(new Splice(operation, start, end, text));
    }

    public void add(SpliceOperation operation, Span span, String text) {
        add(operation, span.start(), span.end(), text);
    }

    /** A mark of the splices planned so far, for {@link #since} and {@link #discard}. */
    public int mark() {
        return splices.size();
    }

    /** The splices planned after {@code mark}, in planning order. */
    public List<Splice> since(int mark) {
        return List.copyOf(splices.subList(mark, splices.size()));
    }

    /** Forgets the splices planned after {@code mark}. */
    public void discard(int mark) {
        splices.subList(mark, splices.size()).clear();
    }

    /** Whether a splice already replaces bytes overlapping {@code span}. */
    public boolean touches(Span span) {
        return splices.stream().anyMatch(s -> s.start() < span.end() && span.start() < s.end());
    }

    /** Always throws {@link RefusedException}: the edit is refused with {@code reason}. */
    public static void refuse(String reason) {
        throw new RefusedException(reason);
    }

    /**
     * The splices in body order: sorted by start, those at one offset kept in the order they were
     * planned (FBL §6.5). Overlapping splices are a planning error.
     */
    public List<Splice> ordered() {
        List<Splice> ordered = new ArrayList<>(splices);
        // The sort is stable, which keeps the splices at one offset in planning order, an insertion before a removal.
        ordered.sort(Comparator.comparingInt(Splice::start).thenComparingInt(splice -> splice.start() == splice.end() ? 0 : 1));
        for (int i = 1; i < ordered.size(); i++) {
            if (ordered.get(i).start() < ordered.get(i - 1).end()) {
                throw new IllegalStateException("Two splices of one edit overlap: " + ordered.get(i - 1) + " and " + ordered.get(i) + ".");
            }
        }
        return Collections.unmodifiableList(ordered);
    }
}
