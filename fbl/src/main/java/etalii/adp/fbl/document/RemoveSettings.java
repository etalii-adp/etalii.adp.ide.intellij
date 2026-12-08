package etalii.adp.fbl.document;

import java.util.List;

/**
 * What removing a rule's entry takes with it (FBL §6.2). {@code removeEmptyLevels} (FBL 0.4) implies
 * {@code removeContainerWhenEmpty}: every level of the container's selector that a key names and the
 * removal empties goes too.
 */
public record RemoveSettings(List<String> cascade, boolean removeContainerWhenEmpty, boolean removeEmptyLevels) {

    public RemoveSettings {
        cascade = List.copyOf(cascade);
    }

    public RemoveSettings(List<String> cascade, boolean removeContainerWhenEmpty) {
        this(cascade, removeContainerWhenEmpty, false);
    }
}
