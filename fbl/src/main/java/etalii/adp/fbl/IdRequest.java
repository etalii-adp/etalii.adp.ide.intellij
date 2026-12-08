package etalii.adp.fbl;

import java.util.Map;

/**
 * What a DISL id strategy is asked when a rule stores no id (FBL §5.3, DISL §11.5). {@code source} and {@code target} are null
 * for an element.
 *
 * @param parentId       the id of the element that contains this one (FBL §5.5), or null at the top level; known before this
 *                       element's id is asked for, since an element is read after the one that contains it
 * @param parentSlot     the containment slot of the parent the element stands in (FBL §5.5), or null
 * @param positionInSlot the element's zero-based place among the elements of the same parent and slot, in document order
 */
public record IdRequest(String rule, String type, Map<String, Object> attributes, String source, String target, int line, String parentId,
        String parentSlot, int positionInSlot) {
}
