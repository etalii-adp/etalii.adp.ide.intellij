package etalii.adp.fbl.document;

/**
 * How new text is written where the body does not show it (FBL §6.3).
 *
 * @param indent spaces per step, or 0 for a tab
 * @param keepStyle whether a replaced yaml value keeps its style when the new value can be written in it (FBL 0.25 §6.3,
 *     {@code text.keepStyle}, true by default)
 */
public record TextDefaults(String newline, int indent, boolean sequenceFlush, boolean finalNewline, String quote, boolean keepStyle) {

    /** A line feed, two spaces, a final newline and double quotes. */
    public static final TextDefaults DEFAULT = new TextDefaults("\n", 2, false, true, "double", true);

    public TextDefaults(String newline, int indent, boolean sequenceFlush, boolean finalNewline, String quote) {
        this(newline, indent, sequenceFlush, finalNewline, quote, true);
    }
}
