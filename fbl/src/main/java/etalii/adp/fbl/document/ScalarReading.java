package etalii.adp.fbl.document;

import etalii.adp.fbl.family.json.JsonValue;

/**
 * What an attribute binding of a yaml or json body reads from a scalar (FBL 0.5 §5.2).
 *
 * @param read {@code "text"}, {@code "typed"}, or null when the binding does not say
 * @param hasFallback whether the binding gives a {@code fallback}
 * @param fallback the value read when the slot's value does not convert to the attribute's type; null for JSON's null
 * @param report whether a value read as its fallback is reported as {@code fbl.unconverted-value}
 * @param quoted whether a quoted scalar converts to a number or a bool from its written text ({@code "convert"})
 */
public record ScalarReading(String read, boolean hasFallback, JsonValue fallback, boolean report, boolean quoted) {

    public static final ScalarReading DEFAULT = new ScalarReading(null, false, null, true, false);
}
