package etalii.adp.fbl.document;

/**
 * xml: how a missing child element holding the value is written; yaml (FBL 0.4): {@code atEnd}, each missing level
 * of the mapping {@code child} reaches created at the end of its entry, the key as its first key.
 *
 * @param before the sibling the new child is written before, or null
 */
public record CreateChild(String emit, String place, String before, boolean atEnd) {

    public CreateChild(String emit, String place, String before) {
        this(emit, place, before, false);
    }
}
