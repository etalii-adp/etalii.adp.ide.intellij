package etalii.adp.fbl.family.grammar;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * The selectors of the grammar family (FBL 0.9 §4.9): a path of names from the root for a rule's {@code at}, or from the
 * entry for a slot's {@code node}; {@code *} any child, {@code **} any depth, {@code name[path='v']} a node whose path
 * reaches a node with that text; in a slot, {@code .} the entry itself, {@code ..} its parent and {@code +} the next child
 * of its parent (FBL 0.15).
 */
public final class GrammarSelector {

    private GrammarSelector() {
    }

    /** The kind of a step. */
    public enum Kind {
        NAME, ANY, DESCENDANTS, SELF, UP, NEXT
    }

    /** One step of a selector, with its test when it has one. */
    public record Segment(Kind kind, String name, List<Segment> testPath, String testValue) {

        Segment(Kind kind, String name) {
            this(kind, name, null, null);
        }
    }

    /** The steps of {@code selector}, a slot's when {@code slot}; null when it is no selector of the family. */
    public static List<Segment> parse(String selector, boolean slot) {
        if (selector.equals(".")) {
            return slot ? List.of(new Segment(Kind.SELF, ".")) : null;
        }
        String body = selector.startsWith("/") ? selector.substring(1) : selector;
        if (body.isEmpty()) {
            return selector.equals("/") && !slot ? List.of() : null;
        }
        List<Segment> segments = new ArrayList<>();
        for (String text : split(body)) {
            if (text.equals("..") || text.equals("+")) {
                if (!slot || selector.startsWith("/")) {
                    return null;
                }
                segments.add(text.equals("..") ? new Segment(Kind.UP, "..") : new Segment(Kind.NEXT, "+"));
                continue;
            }
            Segment segment = parseSegment(text, true);
            if (segment == null) {
                return null;
            }
            segments.add(segment);
        }
        return segments;
    }

    /** The names a selector uses that are not among {@code names}, each once. */
    public static List<String> unknownNames(List<Segment> selector, Set<String> names) {
        Set<String> unknown = new LinkedHashSet<>();
        for (Segment segment : selector) {
            for (String name : named(segment)) {
                if (!names.contains(name)) {
                    unknown.add(name);
                }
            }
        }
        return new ArrayList<>(unknown);
    }

    /** The nodes {@code selector} reaches from {@code from}, in document order. */
    static List<GrammarNode> match(GrammarNode from, List<Segment> selector, Function<GrammarNode, String> textOf) {
        Set<GrammarNode> found = new LinkedHashSet<>();
        walk(from, selector, 0, textOf, found);
        List<GrammarNode> ordered = new ArrayList<>(found);
        ordered.sort(Comparator.comparingInt(GrammarNode::order));
        return ordered;
    }

    private static void walk(GrammarNode node, List<Segment> selector, int index, Function<GrammarNode, String> textOf, Set<GrammarNode> found) {
        if (index == selector.size()) {
            found.add(node);
            return;
        }
        Segment segment = selector.get(index);
        switch (segment.kind()) {
            case SELF -> {
                walk(node, selector, index + 1, textOf, found);
                return;
            }
            case UP -> {
                if (node.parent() instanceof GrammarNode holder) {
                    walk(holder, selector, index + 1, textOf, found);
                }
                return;
            }
            case NEXT -> {
                if (node.parent() instanceof GrammarNode holder) {
                    List<GrammarNode> siblings = holder.nodes();
                    int at = siblings.indexOf(node);
                    if (at >= 0 && at + 1 < siblings.size()) {
                        walk(siblings.get(at + 1), selector, index + 1, textOf, found);
                    }
                }
                return;
            }
            case DESCENDANTS -> {
                walk(node, selector, index + 1, textOf, found);
                for (GrammarNode child : node.nodes()) {
                    walk(child, selector, index, textOf, found);
                }
                return;
            }
            default -> {
            }
        }
        for (GrammarNode child : node.nodes()) {
            if (segment.kind() == Kind.NAME && (!segment.name().equals(child.name()) || !passes(child, segment, textOf))) {
                continue;
            }
            walk(child, selector, index + 1, textOf, found);
        }
    }

    private static boolean passes(GrammarNode node, Segment segment, Function<GrammarNode, String> textOf) {
        if (segment.testPath() == null) {
            return true;
        }
        for (GrammarNode reached : match(node, segment.testPath(), textOf)) {
            if (textOf.apply(reached).equals(segment.testValue())) {
                return true;
            }
        }
        return false;
    }

    private static List<String> named(Segment segment) {
        if (segment.kind() != Kind.NAME) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        names.add(segment.name());
        if (segment.testPath() != null) {
            for (Segment inner : segment.testPath()) {
                names.addAll(named(inner));
            }
        }
        return names;
    }

    private static Segment parseSegment(String text, boolean tests) {
        if (text.equals("*")) {
            return new Segment(Kind.ANY, "*");
        }
        if (text.equals("**")) {
            return new Segment(Kind.DESCENDANTS, "**");
        }
        int bracket = text.indexOf('[');
        String name = bracket < 0 ? text : text.substring(0, bracket);
        if (!isName(name)) {
            return null;
        }
        if (bracket < 0) {
            return new Segment(Kind.NAME, name);
        }
        if (!tests || !text.endsWith("']")) {
            return null;
        }
        String test = text.substring(bracket + 1, text.length() - 1);
        int equals = test.indexOf("='");
        if (equals <= 0) {
            return null;
        }
        String value = test.substring(equals + 2, test.length() - 1);
        if (value.indexOf('\'') >= 0) {
            return null;
        }
        List<Segment> path = new ArrayList<>();
        for (String part : test.substring(0, equals).split("/", -1)) {
            Segment inner = parseSegment(part, false);
            if (inner == null) {
                return null;
            }
            path.add(inner);
        }
        return new Segment(Kind.NAME, name, path, value);
    }

    private static List<String> split(String selector) {
        List<String> parts = new ArrayList<>();
        int start = 0;
        boolean quoted = false;
        for (int i = 0; i < selector.length(); i++) {
            char c = selector.charAt(i);
            if (c == '\'') {
                quoted = !quoted;
            } else if (c == '/' && !quoted) {
                parts.add(selector.substring(start, i));
                start = i + 1;
            }
        }
        parts.add(selector.substring(start));
        return parts;
    }

    private static boolean isName(String text) {
        if (text.isEmpty() || !(isAsciiLetter(text.charAt(0)) || text.charAt(0) == '_')) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!(isAsciiLetter(c) || (c >= '0' && c <= '9') || c == '_')) {
                return false;
            }
        }
        return true;
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }
}
