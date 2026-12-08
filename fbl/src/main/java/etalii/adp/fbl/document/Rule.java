package etalii.adp.fbl.document;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * An element rule or a relation rule (FBL §5.1, §5.4). What a rule does not state is null, false or
 * empty.
 *
 * @param within the rules or blocks an entry must lie within, or null when the rule does not say
 * @param attributes the attribute bindings in the order the binding writes them
 * @param readOnly null when the rule's entries may be written; the reason (possibly empty) when not
 * @param opensWith grammar: how a block is written around a first child (FBL 0.11 §4.9); or null
 * @param selectedView grammar: whether the rule claims only entries inside the view the reading shows (FBL 0.11 §4.9)
 * @param unread grammar: why no entry of the rule can be changed, when it uses a construct this library does not read
 *     (FBL 0.17 §15.1); or null
 */
public record Rule(
        String name,
        String type,
        boolean isRelation,
        String at,
        String line,
        List<String> within,
        boolean opens,
        boolean caseInsensitive,
        List<String> files,
        String when,
        IdBinding id,
        ParentBinding parent,
        Map<String, AttributeBinding> attributes,
        AttributeBinding source,
        AttributeBinding target,
        InsertSettings insert,
        RemoveSettings remove,
        boolean snapshotUndo,
        String readOnly,
        List<String> origins,
        Opens opensWith,
        boolean selectedView,
        String unread) {

    /** A rule's {@code opens} in the grammar family (FBL 0.11 §4.9): how a block is written around a first child. */
    public record Opens(String open, String close) {
    }

    public Rule {
        within = within == null ? null : List.copyOf(within);
        files = List.copyOf(files);
        attributes = Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
        origins = origins == null ? null : List.copyOf(origins);
    }

    /** Whether the reading of {@code origin} reads this rule (FBL 0.10 §5.1): a rule without {@code origins} is every reading's. */
    public boolean admits(String origin) {
        return origin == null || origins == null || origins.contains(origin);
    }

    /** The capture an {@code at} ends in (FBL 0.14 §6.2): the name in its last segment {@code {name}}, or null. */
    public String memberCapture() {
        if (at == null || !at.endsWith("}")) {
            return null;
        }
        int open = at.lastIndexOf("/{");
        String name = open < 0 ? "" : at.substring(open + 2, at.length() - 1);
        return name.isEmpty() || name.contains("/") || name.contains("{") ? null : name;
    }

    /** The attribute bound to {@link #memberCapture()}, which names the member an insert adds; null when there is none. */
    public String memberKeyAttribute() {
        String capture = memberCapture();
        if (capture == null) {
            return null;
        }
        for (Map.Entry<String, AttributeBinding> attribute : attributes.entrySet()) {
            if (capture.equals(attribute.getValue().capture())) {
                return attribute.getKey();
            }
        }
        return null;
    }

    private static final java.util.regex.Pattern PLACEHOLDER = java.util.regex.Pattern.compile("\\{([A-Za-z_][A-Za-z0-9_]*)\\}");

    /**
     * The order a new entry's keys or attributes are written in (FBL §6.1, §6.3): {@code insert.keys}, else the keys and
     * attributes in the order its {@code emit} names them; empty when the rule gives none.
     */
    public List<String> wireOrder() {
        if (insert == null) {
            return List.of();
        }
        if (!insert.keys().isEmpty()) {
            return insert.keys();
        }
        if (insert.emit() == null) {
            return List.of();
        }
        List<String> order = new java.util.ArrayList<>();
        java.util.regex.Matcher matcher = PLACEHOLDER.matcher(insert.emit());
        while (matcher.find()) {
            String name = matcher.group(1);
            Slot slot = name.equals("id") ? (id == null ? null : id.from()) : attributes.get(name);
            String wire = slot == null ? null : slot.key() != null ? slot.key() : slot.xmlAttribute();
            if (wire != null && !order.contains(wire)) {
                order.add(wire);
            }
        }
        return order;
    }

    /** The binding of the attribute of that name, or null. */
    public AttributeBinding attribute(String attributeName) {
        return attributes.get(attributeName);
    }
}
