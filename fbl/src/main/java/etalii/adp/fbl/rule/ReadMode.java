package etalii.adp.fbl.rule;

import etalii.adp.fbl.FblOptions;
import etalii.adp.fbl.document.AttributeBinding;
import etalii.adp.fbl.document.Rule;

/** What a slot of a yaml or json body reads from a scalar (FBL 0.5 §5.2). */
enum ReadMode {

    /** Neither the binding nor the caller says: the value as the family types it, as before FBL 0.5. */
    LEGACY,

    /** The written text (FBL 0.5 §4.1.5). */
    TEXT,

    /** The typed value, converted to the attribute's type. */
    TYPED;

    /**
     * The binding's {@code read} first; else text for an attribute the caller types as a string, or for a reference (a
     * {@code link}, DISL 0.12 §4.12, is a string); else typed when the caller gives a type; else {@link #LEGACY}.
     */
    static ReadMode of(Rule rule, String attribute, AttributeBinding binding, FblOptions options) {
        String read = binding.scalar().read();
        if ("text".equals(read)) {
            return TEXT;
        }
        if ("typed".equals(read)) {
            return TYPED;
        }
        String type = options.attributeType() == null ? null : options.attributeType().apply(rule.type(), attribute);
        if ("string".equals(type) || "link".equals(type) || binding.reference() != null) {
            return TEXT;
        }
        return type != null ? TYPED : LEGACY;
    }
}
