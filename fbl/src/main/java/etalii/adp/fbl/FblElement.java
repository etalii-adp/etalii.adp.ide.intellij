package etalii.adp.fbl;

import java.util.Map;

import etalii.adp.fbl.text.Span;

/**
 * An element or a relation read from a body (FBL §5). {@code idIsStored} is false when the id is not
 * kept in the body: derived by the caller's DISL id strategy, or a place-based address. The
 * attributes are in the order the rule binds them, and a value may be null. {@code parentId},
 * {@code parentSlot}, {@code source} and {@code target} are null where they do not apply.
 * {@code writtenId} is the id as the entry writes it, where its rule reads the id from the entry, else null.
 */
public record FblElement(
        String id,
        boolean idIsStored,
        String type,
        String rule,
        boolean isRelation,
        Map<String, Object> attributes,
        String parentId,
        String parentSlot,
        String source,
        String target,
        Span ownSpan,
        int line,
        String writtenId) {

    public FblElement(String id, boolean idIsStored, String type, String rule, boolean isRelation, Map<String, Object> attributes, String parentId,
            String parentSlot, String source, String target, Span ownSpan, int line) {
        this(id, idIsStored, type, rule, isRelation, attributes, parentId, parentSlot, source, target, ownSpan, line, null);
    }
}
