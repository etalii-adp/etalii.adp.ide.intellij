package etalii.adp.fbl.document;

import java.util.List;

/**
 * What removing a rule's entry takes with it (FBL §6.2). {@code removeEmptyLevels} (FBL 0.4) implies
 * {@code removeContainerWhenEmpty}: every level of the container's selector that a key names and the
 * removal empties goes too. {@code keepLeadingComments} is {@code leadingComments: "keep"} (FBL 0.28): the comment lines directly
 * above an entry stay when it is removed.
 */
public record RemoveSettings(List<String> cascade, boolean removeContainerWhenEmpty, boolean removeEmptyLevels, boolean keepLeadingComments) {

    public RemoveSettings {
        cascade = List.copyOf(cascade);
    }

    public RemoveSettings(List<String> cascade, boolean removeContainerWhenEmpty) {
        this(cascade, removeContainerWhenEmpty, false, false);
    }
}
