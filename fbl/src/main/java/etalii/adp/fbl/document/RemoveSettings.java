package etalii.adp.fbl.document;

import java.util.List;

/**
 * What removing a rule's entry takes with it (FBL §6.2). {@code removeEmptyLevels} (FBL 0.4) implies
 * {@code removeContainerWhenEmpty}: every level of the container's selector that a key names and the
 * removal empties goes too. {@code keepLeadingComments} is {@code leadingComments: "keep"} (FBL 0.28): the comment lines directly
 * above an entry stay when it is removed. Of the grammar family (FBL 0.16 §6.2), {@code parts} are the lists the entry is
 * written in, innermost first, and {@code whole} what goes when no list of them holds another item, or null.
 */
public record RemoveSettings(List<String> cascade, boolean removeContainerWhenEmpty, boolean removeEmptyLevels, boolean keepLeadingComments, List<Part> parts,
        String whole) {

    public RemoveSettings {
        cascade = List.copyOf(cascade);
        parts = parts == null ? List.of() : List.copyOf(parts);
    }

    public RemoveSettings(List<String> cascade, boolean removeContainerWhenEmpty, boolean removeEmptyLevels, boolean keepLeadingComments) {
        this(cascade, removeContainerWhenEmpty, removeEmptyLevels, keepLeadingComments, null, null);
    }

    /** A list an entry is written in (FBL 0.16 §6.2): what of the entry stands in it, a relative selector, and the text between two of its items. */
    public record Part(String item, String separator) {
    }

    public RemoveSettings(List<String> cascade, boolean removeContainerWhenEmpty) {
        this(cascade, removeContainerWhenEmpty, false, false);
    }
}
