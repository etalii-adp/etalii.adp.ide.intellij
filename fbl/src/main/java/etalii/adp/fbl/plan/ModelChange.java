package etalii.adp.fbl.plan;

import java.util.Map;

/**
 * One model change, as a DISL transaction makes it and as a conformance fixture's step names it
 * (FBL §6.4, §15.3). Planning turns it into one {@link etalii.adp.fbl.Edit} or a refusal.
 */
public sealed interface ModelChange {

    /**
     * Adds an element or relation; a relation's ends are the attributes {@code source} and {@code target}, by id.
     *
     * @param id the id of the new element, or null
     * @param attributes the values by attribute name; a value may be null
     * @param parentId the id of the element the new one is placed in, or null
     * @param slot the containment slot of the parent it fills, which chooses among rules of its type (FBL 0.5 §15.3), or null
     * @param position where it goes among its siblings (FBL §11.2), or null for where the binding's insert puts it
     */
    record Add(String type, String id, Map<String, Object> attributes, String parentId, String slot, ChangePosition position) implements ModelChange {

        public Add(String type, String id, Map<String, Object> attributes, String parentId) {
            this(type, id, attributes, parentId, null, null);
        }

        public Add(String type, String id, Map<String, Object> attributes) {
            this(type, id, attributes, null);
        }
    }

    /**
     * Adds an entry on a line of its own right after the entry {@code after}, whatever that entry's
     * type (FBL §11.2, the position {@code {after}}; etalii.adp spec 074): a statement that belongs
     * beside a header it is not a sibling of.
     */
    record AddAfter(String type, Map<String, Object> attributes, String after) implements ModelChange {
    }

    /**
     * Sets attributes of one element or relation; an empty string, an empty list or null empties an attribute.
     *
     * @param attributes the values by attribute name; a value may be null
     */
    record Set(String id, Map<String, Object> attributes) implements ModelChange {
    }

    record Remove(String id) implements ModelChange {
    }

    /**
     * Moves an element among its siblings (FBL 0.2 §6.4, §11.2), or with a family that places by position, under
     * another parent too (FBL 0.7 §5.5, §6.3).
     *
     * @param parentId the id of the parent it goes in, or null for the top level
     * @param position where it goes among the siblings as they are without it; null puts it last
     */
    record Move(String id, String parentId, ChangePosition position) implements ModelChange {
    }

    /** Changes an element's type, with the attributes the new type is given (FBL §6.4, DISL §9.5). */
    record Retype(String id, String type, Map<String, Object> attributes) implements ModelChange {
    }

    /** Places an element on the canvas: an edit of the registration, not of the body (FBL §8.3). */
    record Place(String id, double x, double y) implements ModelChange {
    }

    /** Stores the id of the element with a natural key in the registration's {@code identities} (FBL §8.6). */
    record Identify(String key, String id) implements ModelChange {
    }

    /**
     * Writes a setting into a block of the registration the binding declares (FBL 0.7 §8.1, §8.4): with a value, the
     * entry of that key gets it, or is added; with a position and no value, the entry moves; with a rename, its key
     * changes; with {@code removeEntry}, it goes.
     */
    record Setting(String block, String key, String value, SettingPosition position, String rename, boolean removeEntry) implements ModelChange {
    }

    /**
     * (FBL 0.23) Writes the document id into the body's root (FBL §17.2), where the binding's {@code document.id} names,
     * as load-time validation does for a body that holds none.
     */
    record SetDocumentId(String id) implements ModelChange {
    }

    /** Saves without a change: no splice (FBL §15.3). */
    record Save() implements ModelChange {
    }
}
