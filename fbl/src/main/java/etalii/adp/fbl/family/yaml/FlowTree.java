package etalii.adp.fbl.family.yaml;

import java.util.List;

import etalii.adp.fbl.rule.TreeEntry;
import etalii.adp.fbl.rule.TreeValue;
import etalii.adp.fbl.rule.ValueKind;
import etalii.adp.fbl.rule.ValueStyle;
import etalii.adp.fbl.text.Span;

/**
 * The items of a YAML flow sequence as entries for the rules' selectors (FBL 0.10 §4.3): each with its span, its
 * separator the {@code ,} after it, and an item that is a mapping with its members as entries, so that a slot of an
 * item can be read. {@link FlowReader} reads the same collection into the values CEL sees.
 */
final class FlowTree {

    private final byte[] bytes;
    private final int end;
    private int position;

    /** @param end the offset just after the collection's closing bracket */
    FlowTree(byte[] bytes, int end) {
        this.bytes = bytes;
        this.end = end;
    }

    /** The items of the flow sequence whose {@code [} is at {@code start}. */
    List<TreeEntry> items(int start) {
        position = start;
        return node().entries();
    }

    private TreeValue node() {
        skip();
        int start = position;
        if (position >= end) {
            return empty(start);
        }
        return switch (bytes[position]) {
            case '[' -> sequence();
            case '{' -> mapping();
            case '"', '\'' -> quoted();
            case ',', ']', '}' -> empty(start);
            default -> plain();
        };
    }

    private TreeValue sequence() {
        int start = position++;
        TreeValue sequence = new TreeValue(ValueKind.SEQUENCE, ValueStyle.FLOW_SEQUENCE, new Span(start, start));
        List<TreeEntry> items = sequence.entries();
        while (true) {
            skip();
            if (position >= end) {
                break;
            }
            byte b = bytes[position];
            if (b == ']') {
                position++;
                break;
            }
            if (b == ',') {
                if (!items.isEmpty() && items.get(items.size() - 1).separator() < 0) {
                    items.get(items.size() - 1).setSeparator(position);
                }
                position++;
                continue;
            }
            int at = position;
            TreeValue item;
            if (b == '?') {
                item = pair(at);
            } else {
                item = node();
                int after = position;
                skip();
                if (position < end && bytes[position] == ':') {
                    // A single pair in a flow sequence ([a: b]) is a mapping of one member.
                    position = at;
                    item = pair(at);
                } else {
                    position = after;
                }
            }
            TreeEntry entry = TreeEntry.item(new Span(at, Math.max(at, item.span().end())), column(at), item);
            entry.setInFlow(true);
            items.add(entry);
        }
        sequence.setSpan(new Span(start, position));
        return sequence;
    }

    private TreeValue pair(int start) {
        TreeValue mapping = new TreeValue(ValueKind.MAPPING, ValueStyle.FLOW_MAPPING, new Span(start, start));
        member(mapping);
        List<TreeEntry> members = mapping.entries();
        mapping.setSpan(new Span(start, members.isEmpty() ? start : members.get(members.size() - 1).own().end()));
        return mapping;
    }

    private TreeValue mapping() {
        int start = position++;
        TreeValue mapping = new TreeValue(ValueKind.MAPPING, ValueStyle.FLOW_MAPPING, new Span(start, start));
        while (true) {
            skip();
            if (position >= end) {
                break;
            }
            if (bytes[position] == '}') {
                position++;
                break;
            }
            if (bytes[position] == ',') {
                position++;
                continue;
            }
            member(mapping);
        }
        mapping.setSpan(new Span(start, position));
        return mapping;
    }

    /** A flow mapping's member: {@code key: value}, a key alone, or {@code ? key}; the last of a repeated key wins. */
    private void member(TreeValue mapping) {
        skip();
        if (position < end && bytes[position] == '?') {
            position++;
            skip();
        }
        int start = position;
        TreeValue key = node();
        skip();
        TreeValue value = empty(key.span().end());
        if (position < end && bytes[position] == ':') {
            position++;
            value = node();
        }
        String name = key.typed() == null || key.typed() instanceof String ? key.text() : String.valueOf(key.typed());
        TreeEntry member = TreeEntry.member(name, key.span(), new Span(start, Math.max(key.span().end(), value.span().end())), column(start), value);
        member.setInFlow(true);
        mapping.entries().removeIf(entry -> name.equals(entry.name()));
        mapping.entries().add(member);
    }

    private TreeValue quoted() {
        int start = position;
        byte quote = bytes[position++];
        while (position < end) {
            if (quote == '"' && bytes[position] == '\\') {
                position += 2;
                continue;
            }
            if (bytes[position] == quote) {
                if (quote == '\'' && position + 1 < end && bytes[position + 1] == '\'') {
                    position += 2;
                    continue;
                }
                break;
            }
            position++;
        }
        String inner = text(start + 1, Math.min(position, end));
        position = Math.min(position + 1, end);
        String value = quote == '"' ? YamlScalars.decodeDouble(inner) : YamlScalars.decodeSingle(inner);
        return new TreeValue(ValueKind.SCALAR, quote == '"' ? ValueStyle.DOUBLE : ValueStyle.SINGLE, new Span(start, position), value, value);
    }

    private TreeValue plain() {
        int start = position;
        int last = position;
        while (position < end) {
            byte b = bytes[position];
            if (b == ',' || b == ']' || b == '}') {
                break;
            }
            if (b == ':' && (position + 1 >= end || isBlank(bytes[position + 1]) || bytes[position + 1] == ',' || bytes[position + 1] == ']'
                    || bytes[position + 1] == '}')) {
                break;
            }
            if (b == '#' && position > start && isBlank(bytes[position - 1])) {
                break;
            }
            position++;
            if (!isBlank(b)) {
                last = position;
            }
        }
        String written = YamlScalars.fold(text(start, last));
        return new TreeValue(ValueKind.SCALAR, ValueStyle.PLAIN, new Span(start, last), written, YamlScalars.typed(written));
    }

    private static TreeValue empty(int at) {
        return new TreeValue(ValueKind.SCALAR, ValueStyle.PLAIN, new Span(at, at), "", null);
    }

    private void skip() {
        while (position < end) {
            byte b = bytes[position];
            if (isBlank(b)) {
                position++;
            } else if (b == '#' && (position == 0 || isBlank(bytes[position - 1]))) {
                while (position < end && bytes[position] != '\n') {
                    position++;
                }
            } else {
                break;
            }
        }
    }

    private static boolean isBlank(byte b) {
        return b == ' ' || b == '\t' || b == '\r' || b == '\n';
    }

    /** The byte column of {@code at} on its line. */
    private int column(int at) {
        int start = at;
        while (start > 0 && bytes[start - 1] != '\n') {
            start--;
        }
        return at - start;
    }

    private String text(int from, int to) {
        return new String(bytes, from, Math.max(0, to - from), java.nio.charset.StandardCharsets.UTF_8);
    }
}
