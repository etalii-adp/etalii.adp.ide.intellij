package etalii.adp.fbl.document;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The sentences a binding gives the refusals it causes (FBL 0.10 §5.2, §6.2, §6.4), by refusal: on an attribute
 * binding {@code empty} and {@code absent}; on an insert {@code when}, {@code container}, {@code key} and
 * {@code duplicate} (FBL 0.14). A refusal the binding gives no sentence for is the host's own.
 */
public record Refusals(Map<String, String> sentences) {

    public static final Refusals NONE = new Refusals(Map.of());

    public Refusals {
        sentences = Collections.unmodifiableMap(new LinkedHashMap<>(sentences));
    }

    /** The binding's sentence for {@code refusal}, or {@code otherwise}. */
    public String or(String refusal, String otherwise) {
        String sentence = sentences.get(refusal);
        return sentence != null ? sentence : otherwise;
    }

    public boolean has(String refusal) {
        return sentences.containsKey(refusal);
    }
}
