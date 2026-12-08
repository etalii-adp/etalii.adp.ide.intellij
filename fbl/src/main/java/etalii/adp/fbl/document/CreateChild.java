package etalii.adp.fbl.document;

import java.util.List;

/**
 * xml: how a missing child element holding the value is written; yaml (FBL 0.4): {@code atEnd}, each missing level
 * of the mapping {@code child} reaches created at the end of its entry, the key as its first key; grammar (FBL 0.11
 * §5.2): the {@code emit} of an absent part, written after the first present attribute of {@code after}.
 *
 * @param before the sibling the new child is written before, or null
 * @param after grammar: the attributes the new part is written after, the first present one; null without
 * @param pad grammar: whether each attribute of {@code after} before the present one is written first, empty
 */
public record CreateChild(String emit, String place, String before, boolean atEnd, List<String> after, boolean pad) {

    public CreateChild {
        after = after == null ? null : List.copyOf(after);
    }

    public CreateChild(String emit, String place, String before, boolean atEnd) {
        this(emit, place, before, atEnd, null, false);
    }

    public CreateChild(String emit, String place, String before) {
        this(emit, place, before, false);
    }
}
