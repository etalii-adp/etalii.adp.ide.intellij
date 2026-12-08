package etalii.adp.fbl.document;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a slot of the grammar family adds to a slot (FBL 0.9 §4.9, §5.2): its {@code {node}} selector, and the options
 * that read and write a node's text.
 *
 * @param node the {@code node} selector, relative to the entry; null for a slot of another kind
 * @param match a regular expression the node's whole text matches, its named group {@code value} the value; or null
 * @param escape how quotes are escaped in the value (FBL 0.11 §5.2); or null
 * @param holds the text that makes a flag true where a reached node has it as its value (FBL 0.18 §5.2); or null
 * @param split the text a node's value is cut into items at (FBL 0.13 §4.9); or null
 * @param separator the text a list's items are joined with when written (FBL 0.12 §6.3); or null for {@code ", "}
 * @param items per item attribute, its own {@code {node}} slot, relative to each node the slot reaches (FBL 0.12 §5.2); or null
 * @param gather further {@code {node}} slots whose nodes are items of the same list (FBL 0.11 §5.2)
 * @param or further slots read, in order, where this one is absent (FBL 0.15 §4.9)
 */
public record GrammarSlot(String node, String match, SlotEscape escape, String holds, String split, String separator, Map<String, Slot> items,
        List<Slot> gather, List<Slot> or) {

    public GrammarSlot {
        items = items == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(items));
        gather = gather == null ? List.of() : List.copyOf(gather);
        or = or == null ? List.of() : List.copyOf(or);
    }

    /** Whether this says anything a slot of another family than grammar would not. */
    public boolean isEmpty() {
        return node == null && match == null && escape == null && holds == null && split == null && separator == null && items == null && gather.isEmpty()
                && or.isEmpty();
    }
}
