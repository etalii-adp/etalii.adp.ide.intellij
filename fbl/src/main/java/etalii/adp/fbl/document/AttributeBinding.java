package etalii.adp.fbl.document;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import etalii.adp.fbl.family.json.JsonValue;

/** An attribute binding (FBL §5.2): a slot with the options that decide reading and writing. */
public final class AttributeBinding extends Slot {

    private final String empty;
    private final Map<String, String> absent;
    private final JsonValue defaultValue;
    private final Integer decimals;
    private final boolean keepTimePrecision;
    private final String style;
    private final ReferenceBinding reference;
    private final Map<String, String> map;
    private final Slot override;
    private final boolean htmlParagraphs;
    private final CreateChild create;
    private final String readOnly;
    private final ScalarReading scalar;
    private final Refusals refusals;
    private final Slot secondary;

    /**
     * @param slot the place the value is read from and written to
     * @param empty "remove", "keep" or "refuse"; null for the default
     * @param absent per family name: "insert" or "refuse"
     * @param defaultValue the binding's {@code default}, or null
     * @param decimals null for "shortest", else the number of decimals
     * @param map wire value to model value, in document order; null when the binding has none
     * @param override the slot that overrides this one where it is present, or null
     * @param create xml: how a missing child element holding the value is written, or null
     * @param readOnly null when the value may be written; the reason (possibly empty) when it may not
     */
    public AttributeBinding(Slot slot, String empty, Map<String, String> absent, JsonValue defaultValue, Integer decimals, boolean keepTimePrecision,
            String style, ReferenceBinding reference, Map<String, String> map, Slot override, boolean htmlParagraphs, CreateChild create, String readOnly) {
        this(slot, empty, absent, defaultValue, decimals, keepTimePrecision, style, reference, map, override, htmlParagraphs, create, readOnly, ScalarReading.DEFAULT);
    }

    /** @param scalar what the binding reads from a scalar of a yaml or json body (FBL 0.5 §5.2) */
    public AttributeBinding(Slot slot, String empty, Map<String, String> absent, JsonValue defaultValue, Integer decimals, boolean keepTimePrecision,
            String style, ReferenceBinding reference, Map<String, String> map, Slot override, boolean htmlParagraphs, CreateChild create, String readOnly,
            ScalarReading scalar) {
        this(slot, empty, absent, defaultValue, decimals, keepTimePrecision, style, reference, map, override, htmlParagraphs, create, readOnly, scalar, Refusals.NONE);
    }

    /** @param refusals the sentences of the binding's refusals, {@code empty} and {@code absent} (FBL 0.10 §5.2) */
    public AttributeBinding(Slot slot, String empty, Map<String, String> absent, JsonValue defaultValue, Integer decimals, boolean keepTimePrecision,
            String style, ReferenceBinding reference, Map<String, String> map, Slot override, boolean htmlParagraphs, CreateChild create, String readOnly,
            ScalarReading scalar, Refusals refusals) {
        this(slot, empty, absent, defaultValue, decimals, keepTimePrecision, style, reference, map, override, htmlParagraphs, create, readOnly, scalar, refusals, null);
    }

    /** @param secondary the slot read where this one is absent, and removed when the attribute is written (FBL 0.10 §5.2); or null */
    public AttributeBinding(Slot slot, String empty, Map<String, String> absent, JsonValue defaultValue, Integer decimals, boolean keepTimePrecision,
            String style, ReferenceBinding reference, Map<String, String> map, Slot override, boolean htmlParagraphs, CreateChild create, String readOnly,
            ScalarReading scalar, Refusals refusals, Slot secondary) {
        super(slot.key(), slot.xmlAttribute(), slot.text(), slot.child(), slot.group(), slot.parent(), slot.capture(), slot.value(), slot.word(), slot.flag(),
                slot.continuation(), slot.grammar());
        this.empty = empty;
        this.absent = Collections.unmodifiableMap(new LinkedHashMap<>(absent));
        this.defaultValue = defaultValue;
        this.decimals = decimals;
        this.keepTimePrecision = keepTimePrecision;
        this.style = style;
        this.reference = reference;
        this.map = map == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(map));
        this.override = override;
        this.htmlParagraphs = htmlParagraphs;
        this.create = create;
        this.readOnly = readOnly;
        this.scalar = scalar;
        this.refusals = refusals == null ? Refusals.NONE : refusals;
        this.secondary = secondary;
    }

    /**
     * A further slot of this binding (FBL 0.15 §4.9) as an attribute binding of its own: the place, its {@code match},
     * {@code escape}, {@code split} and {@code items} the further slot's, every other option this binding's.
     */
    public AttributeBinding further(Slot further) {
        GrammarSlot own = grammar();
        GrammarSlot by = further.grammar();
        GrammarSlot grammar = new GrammarSlot(further.node(), by == null ? null : by.match(), by == null ? null : by.escape(), own == null ? null : own.holds(),
                by == null ? null : by.split(), own == null ? null : own.separator(), by == null ? null : by.items(), null, null, by != null && by.name(),
                by == null ? null : by.ordinal(), by == null ? null : by.expand());
        Slot slot = new Slot(further.key(), further.xmlAttribute(), further.text(), further.child(), further.group(), further.parent(), further.capture(),
                further.value(), further.word(), further.flag(), further.continuation(), grammar);
        return new AttributeBinding(slot, empty, absent, defaultValue, decimals, keepTimePrecision, style, reference, map, null, htmlParagraphs, create, readOnly,
                scalar, refusals, null);
    }

    /** A binding that is only its slot, every option at its default. */
    public static AttributeBinding of(Slot slot) {
        return new AttributeBinding(slot, null, Map.of(), null, null, false, null, null, null, null, false, null, null);
    }

    public String empty() {
        return empty;
    }

    public Map<String, String> absent() {
        return absent;
    }

    public JsonValue defaultValue() {
        return defaultValue;
    }

    public Integer decimals() {
        return decimals;
    }

    public boolean keepTimePrecision() {
        return keepTimePrecision;
    }

    public String style() {
        return style;
    }

    public ReferenceBinding reference() {
        return reference;
    }

    public Map<String, String> map() {
        return map;
    }

    public Slot override() {
        return override;
    }

    public boolean htmlParagraphs() {
        return htmlParagraphs;
    }

    public CreateChild create() {
        return create;
    }

    public String readOnly() {
        return readOnly;
    }

    /** What the binding reads from a scalar of a yaml or json body (FBL 0.5 §5.2). */
    public ScalarReading scalar() {
        return scalar;
    }

    /** The sentences of the binding's refusals (FBL 0.10 §5.2). */
    public Refusals refusals() {
        return refusals;
    }

    /** The slot read where this one is absent, and removed when the attribute is written (FBL 0.10 §5.2); or null. */
    public Slot secondary() {
        return secondary;
    }

    /** The secondary as a slot of its own: read as it is written, and removed, never given a value, when the attribute is written (FBL 0.10 §5.2). */
    public static AttributeBinding secondarySlot(Slot secondary) {
        return new AttributeBinding(new Slot(secondary.key(), secondary.xmlAttribute(), secondary.text(), secondary.child(), secondary.group(), null,
                secondary.capture(), null, secondary.word(), false), "remove", Map.of(), null, null, false, null, null, null, null, false, null, null);
    }

    @Override
    public boolean equals(Object other) {
        return super.equals(other) && other instanceof AttributeBinding binding && keepTimePrecision == binding.keepTimePrecision
                && htmlParagraphs == binding.htmlParagraphs && Objects.equals(empty, binding.empty) && absent.equals(binding.absent)
                && defaultValue == binding.defaultValue && Objects.equals(decimals, binding.decimals) && Objects.equals(style, binding.style)
                && Objects.equals(reference, binding.reference) && Objects.equals(map, binding.map) && Objects.equals(override, binding.override)
                && Objects.equals(create, binding.create) && Objects.equals(readOnly, binding.readOnly) && Objects.equals(scalar, binding.scalar) && Objects.equals(refusals, binding.refusals)
                && Objects.equals(secondary, binding.secondary);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), empty, absent, decimals, keepTimePrecision, style, reference, map, override, htmlParagraphs, create, readOnly, scalar, refusals, secondary);
    }
}
