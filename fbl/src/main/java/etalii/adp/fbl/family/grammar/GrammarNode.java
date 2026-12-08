package etalii.adp.fbl.family.grammar;

import java.util.ArrayList;
import java.util.List;

import etalii.adp.fbl.rule.Entry;
import etalii.adp.fbl.text.Span;

/**
 * A node of the tree a grammar gives a body (FBL 0.9 §4.9): a rule's or alias's node, or a token, named by the rule,
 * alias or terminal; its own span is the bytes it covers. An empty part, a {@code [x]} that matched nothing, is kept
 * among the node's parts, so that a CEL expression sees it as null, but it is no child.
 */
public final class GrammarNode extends Entry {

    private final boolean token;
    private final boolean hasSpan;
    private final boolean empty;
    private final int order;
    private final List<GrammarNode> parts = new ArrayList<>();

    GrammarNode(String name, Span own, int indent, boolean token, boolean hasSpan, boolean empty, int order) {
        super(own, name, indent);
        this.token = token;
        this.hasSpan = hasSpan;
        this.empty = empty;
        this.order = order;
    }

    /** Whether the node is a token of a terminal. */
    public boolean isToken() {
        return token;
    }

    /** Whether the node covers text; a rule's node that matched nothing has no span of its own. */
    public boolean hasSpan() {
        return hasSpan;
    }

    /** Whether the node is an empty part. */
    public boolean isEmpty() {
        return empty;
    }

    /** The node's place in document order: the order the reading made it in. */
    public int order() {
        return order;
    }

    /** Every part of the node, empty parts included, in order. */
    public List<GrammarNode> parts() {
        return parts;
    }

    /** The node's children: its parts that are not empty, in order. */
    List<GrammarNode> nodes() {
        List<GrammarNode> nodes = new ArrayList<>(children().size());
        for (Entry child : children()) {
            nodes.add((GrammarNode) child);
        }
        return nodes;
    }
}
