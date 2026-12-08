package etalii.adp.fbl.rule;

import java.util.Map;

import etalii.adp.fbl.document.Rule;
import etalii.adp.fbl.plan.ChangePosition;

/**
 * What adding an element or relation needs to know (FBL §6.2).
 *
 * @param id the id of the new element, or null
 * @param values the values by attribute name; a value may be null
 * @param parent the element the new one is placed in, or null
 * @param source the element a new relation starts at, or null
 * @param target the element a new relation ends at, or null
 * @param after the entry the new one goes right after, whatever its type (FBL §11.2), or null
 * @param pendingSource the key of a new relation's source that an earlier add of the same transaction gives, which the body
 *                      does not hold yet (FBL §6.4), or null
 * @param pendingTarget the same of its target, or null
 * @param position where among its siblings it goes, for a family that places by position (FBL 0.7 §6.3), or null
 */
public record InsertRequest(Rule rule, String id, Map<String, Object> values, ReadElement parent, ReadElement source, ReadElement target, ReadElement after,
        String pendingSource, String pendingTarget, ChangePosition position) {

    public InsertRequest(Rule rule, String id, Map<String, Object> values, ReadElement parent, ReadElement source, ReadElement target, ReadElement after,
            String pendingSource, String pendingTarget) {
        this(rule, id, values, parent, source, target, after, pendingSource, pendingTarget, null);
    }

    public InsertRequest(Rule rule, String id, Map<String, Object> values, ReadElement parent, ReadElement source, ReadElement target) {
        this(rule, id, values, parent, source, target, null, null, null);
    }

    /** The key a new relation's source is written with: its element's, else the pending one; null without a source. */
    public String sourceKey() {
        return source != null ? source.key() : pendingSource;
    }

    /** The key a new relation's target is written with: its element's, else the pending one; null without a target. */
    public String targetKey() {
        return target != null ? target.key() : pendingTarget;
    }
}
