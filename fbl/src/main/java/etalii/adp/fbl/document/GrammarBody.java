package etalii.adp.fbl.document;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A body's grammar (FBL 0.9 §3.2, §4.9): its text, or the name of the {@code .lark} file beside the FBL document that
 * holds it; its start rule; and how a body that does not parse is read in part. {@link #built()} is the parser, built
 * once as the binding loads.
 */
public final class GrammarBody {

    private final String text;
    private final String file;
    private final String start;
    private final Recover recover;
    private final String order;
    private final Prefixes prefixes;
    private final Map<String, Ordinal> ordinals;
    private Object built;

    public GrammarBody(String text, String file, String start, Recover recover) {
        this(text, file, start, recover, null, null, null);
    }

    /**
     * @param order {@code body.order} (FBL 0.15 §4.9): {@code closed} reads the elements in the order their entries end; null for document order
     * @param prefixes {@code body.prefixes} (FBL 0.15 §4.9); or null
     * @param ordinals {@code body.ordinals} (FBL 0.15 §4.9), by name; or null
     */
    public GrammarBody(String text, String file, String start, Recover recover, String order, Prefixes prefixes, Map<String, Ordinal> ordinals) {
        this.text = text;
        this.file = file;
        this.start = start == null ? "start" : start;
        this.recover = recover;
        this.order = order;
        this.prefixes = prefixes;
        this.ordinals = ordinals == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(ordinals));
    }

    /** Whether the body's elements are read in the order their entries end, an entry held by another first (FBL 0.15 §4.9). */
    public boolean closedOrder() {
        return "closed".equals(order);
    }

    /** {@code body.prefixes}, or null. */
    public Prefixes prefixes() {
        return prefixes;
    }

    /** {@code body.ordinals}, by name; empty without. */
    public Map<String, Ordinal> ordinals() {
        return ordinals;
    }

    /** The grammar's text, when the binding carries it; else null. */
    public String text() {
        return text;
    }

    /** The {@code .lark} file beside the FBL document that holds the grammar; else null. */
    public String file() {
        return file;
    }

    public String start() {
        return start;
    }

    public Recover recover() {
        return recover;
    }

    /** The parser built from the grammar, as the family's own type; null until built, or when it does not build. */
    public Object built() {
        return built;
    }

    public void setBuilt(Object value) {
        built = value;
    }

    /**
     * {@code body.recover} (FBL 0.9 §4.9): the rule a body is read unit by unit by, and the terminals a skip ends at.
     *
     * @param nested {@code recover.nested} (FBL 0.11 §4.9): the tokens that open and close a block, each a terminal or the
     *     text of an anonymous string terminal; or null
     * @param unclosed {@code recover.unclosed} (FBL 0.11 §4.9): per ignored terminal, the text a token of it ends with when closed
     */
    public record Recover(String unit, List<String> sync, Nested nested, Map<String, String> unclosed) {

        public Recover {
            sync = List.copyOf(sync);
            unclosed = unclosed == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(unclosed));
        }
    }

    /** The open and close tokens of {@code recover.nested}. */
    public record Nested(String open, String close) {
    }

    /**
     * {@code body.prefixes} (FBL 0.15 §4.9): the directives that declare a prefix or a base, and how a term is written.
     *
     * @param absolute a term written whole: its group {@code value} is the IRI, with its numeric escapes
     * @param prefixed a term written under a prefix: its groups {@code prefix} and {@code local}
     * @param local what a local name may hold for an IRI to be written under a prefix
     * @param terminals the terminals whose tokens are terms under a prefix, each of which a declaration must be in force for
     */
    public record Prefixes(List<Directive> declarations, List<Directive> bases, String absolute, String prefixed, String local, List<String> terminals) {

        public Prefixes {
            declarations = List.copyOf(declarations);
            bases = List.copyOf(bases);
            terminals = List.copyOf(terminals);
        }
    }

    /** A directive of {@code body.prefixes}: the entries it is, and the slots of its name (none for a base) and its IRI. */
    public record Directive(String at, Slot name, Slot iri) {
    }

    /** One of {@code body.ordinals} (FBL 0.15 §4.9): the nodes numbered, and the terminal whose equal texts are one node; or null. */
    public record Ordinal(List<String> at, String same) {

        public Ordinal {
            at = List.copyOf(at);
        }
    }
}
