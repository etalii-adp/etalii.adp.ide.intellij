package etalii.adp.fbl.document;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * How a rule's new entry is written (FBL §6.2). What the rule does not state is null or empty.
 *
 * @param place "after-last", "end", "start", "last-child", "next-sibling", "end-of-document" or "before"
 * @param constant the keys and values every new entry is given as they are (FBL 0.8 §6.2), in the constant's member
 *     order: a {@link String}, a {@link Long}, a {@link Double}, a {@link Boolean} or null, or {@link #NOT_A_SCALAR}
 *     for a member that is none of them, which loading refuses; null when the insert has no constant
 * @param refusals the sentences of the insert's refusals (FBL 0.10, 0.14)
 * @param keysAfterFirst {@code newKeys: "after-first"} (FBL 0.24 §6.2): a key a set writes into an existing entry goes on the line
 *     right after the entry's first key, rather than at its place in {@code keys}
 * @param continues {@code continues} (FBL 0.16 §6.2): the statement a new entry continues rather than standing on its own; or null
 */
public record InsertSettings(String place, String placeBefore, String container, CreateContainer create, List<String> keys, String emit, String skeleton,
        String when, Map<String, Object> constant, Refusals refusals, boolean keysAfterFirst, Continues continues) {

    /** A constant's member whose value is an object or an array. */
    public static final Object NOT_A_SCALAR = new Object();

    public InsertSettings {
        keys = List.copyOf(keys);
        constant = constant == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(constant));
        refusals = refusals == null ? Refusals.NONE : refusals;
    }

    public InsertSettings(String place, String placeBefore, String container, CreateContainer create, List<String> keys, String emit, String skeleton,
            String when, Map<String, Object> constant, Refusals refusals, boolean keysAfterFirst) {
        this(place, placeBefore, container, create, keys, emit, skeleton, when, constant, refusals, keysAfterFirst, null);
    }

    /**
     * An insert's {@code continues} (FBL 0.16 §6.2): the statements a new entry may continue, the slots, relative to one,
     * whose values must be the ones the add gives their attributes, the text that ends the statement's last part and is
     * replaced by {@code separator}, and the text of the new part.
     */
    public record Continues(String at, Map<String, Slot> same, String separator, String emit) {

        public Continues {
            same = same == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(same));
        }
    }

    public InsertSettings(String place, String placeBefore, String container, CreateContainer create, List<String> keys, String emit, String skeleton,
            String when, Map<String, Object> constant) {
        this(place, placeBefore, container, create, keys, emit, skeleton, when, constant, Refusals.NONE, false, null);
    }
}
