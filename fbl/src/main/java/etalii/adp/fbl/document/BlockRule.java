package etalii.adp.fbl.document;

import java.util.List;

/**
 * A block rule of a blocks body (FBL §4.7), or of a grammar body (FBL 0.11 §4.9): entries that produce no element.
 *
 * @param within the blocks this one must lie within, or null when the rule does not say
 * @param view the capture that names the view this block defines, or null
 * @param at grammar: the selector of the nodes the rule claims; or null
 * @param viewSlot grammar: the {@code {node}} or {@code {value}} slot that names the view the block defines; or null
 * @param insert grammar: how a new block of the rule is written, when an add names the rule; or null
 * @param origins grammar: the readings whose view this block can be (FBL 0.11 §9.3); null for every reading
 */
public record BlockRule(String name, String line, List<String> within, boolean caseInsensitive, String view, String at, Slot viewSlot, InsertSettings insert,
        List<String> origins) {

    public BlockRule {
        within = within == null ? null : List.copyOf(within);
        origins = origins == null ? null : List.copyOf(origins);
    }

    public BlockRule(String name, String line, List<String> within, boolean caseInsensitive, String view) {
        this(name, line, within, caseInsensitive, view, null, null, null, null);
    }
}
