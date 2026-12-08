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
    private Object built;

    public GrammarBody(String text, String file, String start, Recover recover) {
        this.text = text;
        this.file = file;
        this.start = start == null ? "start" : start;
        this.recover = recover;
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
}
