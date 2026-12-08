package etalii.adp.fbl.rule;

import java.util.List;

import etalii.adp.fbl.text.Span;

/**
 * What reading one slot of one entry gave.
 *
 * @param value the value read, or null
 * @param span where the value is written, or null when it has no place of its own
 * @param reason why the value is not writable, or null
 * @param node the family's own node for the slot (a yaml member, an xml attribute, a lines group), for writing; or null
 * @param words for a group read as words: every word of the group, so references inside it can be rewritten one by one; else null
 * @param quote the quote the value is written in on the wire, when the span includes one; else null
 * @param wire the value as written, before maps or conversion, for keeping a map's wire value; or null
 * @param writtenScalar whether the slot holds a true scalar of a yaml or json tree, so that {@code wire} is its written text
 *     (FBL §4.1.5); a flow collection has the kind of a scalar and is not one
 * @param style the style name of a written scalar (FBL 0.5 §2.4), which says whether it is quoted; or null
 * @param items for a word slot of an attribute with {@code many} (FBL 0.7 §4.6): every word of the group it holds, in order;
 *     null for any other slot
 * @param wireFoldsCase (FBL 0.7 §5.2, map) whether {@code wire} matched its map's key ignoring the case of ASCII letters, as in a rule
 *     with {@code caseInsensitive}, so that a write keeps the case as written
 * @param by (FBL 0.15 §4.9) the further slot of an attribute's {@code or} the value was read by, as an attribute binding of
 *     its own, which writes it; null when the attribute's own slot read it
 */
public record SlotRead(Object value, Span span, boolean present, boolean writable, String reason, Object node, List<Word> words, String quote, String wire,
        boolean writtenScalar, String style, List<WordItem> items, boolean wireFoldsCase, etalii.adp.fbl.document.AttributeBinding by) {

    public SlotRead(Object value, Span span, boolean present, boolean writable, String reason, Object node, List<Word> words, String quote, String wire,
            boolean writtenScalar, String style, List<WordItem> items, boolean wireFoldsCase) {
        this(value, span, present, writable, reason, node, words, quote, wire, writtenScalar, style, items, wireFoldsCase, null);
    }

    public SlotRead(Object value, Span span, boolean present, boolean writable, String reason, Object node, List<Word> words, String quote, String wire,
            boolean writtenScalar, String style, List<WordItem> items) {
        this(value, span, present, writable, reason, node, words, quote, wire, writtenScalar, style, items, false);
    }

    public SlotRead(Object value, Span span, boolean present, boolean writable, String reason, Object node, List<Word> words, String quote, String wire,
            boolean writtenScalar, String style) {
        this(value, span, present, writable, reason, node, words, quote, wire, writtenScalar, style, null);
    }

    public static final SlotRead ABSENT = new SlotRead(null, null, false, true);

    public SlotRead(Object value, Span span, boolean present, boolean writable) {
        this(value, span, present, writable, null);
    }

    public SlotRead(Object value, Span span, boolean present, boolean writable, String reason) {
        this(value, span, present, writable, reason, null, null, null, null, false, null);
    }

    public static SlotRead readOnlyAbsent(String reason) {
        return new SlotRead(null, null, false, false, reason);
    }

    public SlotRead withWritable(boolean value) {
        return new SlotRead(this.value, span, present, value, reason, node, words, quote, wire, writtenScalar, style, items, wireFoldsCase, by);
    }

    public SlotRead withReason(String value) {
        return new SlotRead(this.value, span, present, writable, value, node, words, quote, wire, writtenScalar, style, items, wireFoldsCase, by);
    }

    public SlotRead withNode(Object value) {
        return new SlotRead(this.value, span, present, writable, reason, value, words, quote, wire, writtenScalar, style, items, wireFoldsCase, by);
    }

    public SlotRead withWords(List<Word> value) {
        return new SlotRead(this.value, span, present, writable, reason, node, value, quote, wire, writtenScalar, style, items, wireFoldsCase, by);
    }

    public SlotRead withQuote(String value) {
        return new SlotRead(this.value, span, present, writable, reason, node, words, value, wire, writtenScalar, style, items, wireFoldsCase, by);
    }

    public SlotRead withWritten(boolean scalar, String styleName) {
        return new SlotRead(this.value, span, present, writable, reason, node, words, quote, wire, scalar, styleName, items, wireFoldsCase, by);
    }

    /** The value as its author wrote it (FBL 0.5 §4.1.5): a written scalar's text, else the value as text. */
    public String written() {
        return writtenScalar && wire != null ? wire : etalii.adp.fbl.plan.NewText.plain(value, null);
    }

    public SlotRead withWire(String value) {
        return new SlotRead(this.value, span, present, writable, reason, node, words, quote, value, writtenScalar, style, items, wireFoldsCase, by);
    }

    public SlotRead withItems(List<WordItem> value) {
        return new SlotRead(this.value, span, present, writable, reason, node, words, quote, wire, writtenScalar, style, value, wireFoldsCase, by);
    }

    public SlotRead withBy(etalii.adp.fbl.document.AttributeBinding value) {
        return new SlotRead(this.value, span, present, writable, reason, node, words, quote, wire, writtenScalar, style, items, wireFoldsCase, value);
    }

    public SlotRead withWireFoldsCase(boolean value) {
        return new SlotRead(this.value, span, present, writable, reason, node, words, quote, wire, writtenScalar, style, items, value, by);
    }
}
