package etalii.adp.fbl.family.grammar;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import etalii.adp.fbl.text.BodyText;
import etalii.adp.fbl.text.Span;
import etalii.lark.Meta;
import etalii.lark.Token;
import etalii.lark.Tree;
import etalii.lark.UnexpectedInput;

/**
 * A body read by its grammar (FBL 0.9 §4.9): the tree as nodes with byte spans, the tokens that are its leaves, the
 * comments, and, read in part, the text skipped and the blocks and comments never closed.
 */
final class GrammarParser {

    /** What a reading gives. */
    record Reading(GrammarNode root, List<GrammarNode> nodes, List<Span> tokens, List<Span> comments, List<Skipped> skipped, List<Integer> unclosed,
            List<Span> unclosedComments) {
    }

    /** Text skipped: its span, the byte where reading stopped, and whether it is a close that closes no block. */
    record Skipped(Span text, int stop, boolean unmatched) {
    }

    /** A body that does not read by its grammar, at the byte where reading stopped. */
    static final class SyntaxException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        private final int offset;

        SyntaxException(int offset, String message) {
            super(message);
            this.offset = offset;
        }

        int offset() {
            return offset;
        }
    }

    private final GrammarBuild grammar;
    private final BodyText text;
    private final String source;
    private final int[] bytes;
    private final List<GrammarNode> nodes = new ArrayList<>();

    GrammarParser(GrammarBuild grammar, BodyText text) {
        this.grammar = grammar;
        this.text = text;
        this.source = text.text(text.bomLength(), text.length());
        this.bytes = byteOffsets(source, text.bomLength());
    }

    Reading parse() {
        if (grammar.recover() != null) {
            return parseInPart();
        }
        GrammarBuild.Parsed parsed;
        try {
            parsed = grammar.parse(source, grammar.start());
        } catch (UnexpectedInput e) {
            Integer position = e.posInStream;
            int at = position != null && position >= 0 && position <= source.length() ? bytes[position] : text.length();
            throw new SyntaxException(at, firstLine(String.valueOf(e.getMessage())));
        }
        GrammarNode root = node(parsed.tree().data, parsed.tree().children, null, new Span(text.bomLength(), text.length()));
        return reading(root, parsed.tokens(), List.of(), List.of(), List.of());
    }

    private Reading parseInPart() {
        GrammarBuild.Units read = grammar.parseUnits(source);
        GrammarNode root = node(grammar.start(), read.units(), null, new Span(text.bomLength(), text.length()));
        List<Skipped> skipped = new ArrayList<>();
        for (GrammarBuild.Skip skip : read.skips()) {
            skipped.add(new Skipped(new Span(bytes[skip.start()], bytes[skip.end()]), bytes[skip.stop()], skip.unmatched()));
        }
        Map<String, String> unclosed = grammar.recover().unclosed();
        List<Span> comments = read.tokens().values().stream()
                .filter(token -> unclosed.containsKey(token.type) && !token.value.endsWith(unclosed.get(token.type)))
                .sorted(Comparator.comparingInt(token -> token.startPos))
                .map(this::span)
                .toList();
        List<Integer> blocks = read.unclosed().stream().map(at -> bytes[at]).toList();
        return reading(root, read.tokens(), skipped, blocks, comments);
    }

    private Reading reading(GrammarNode root, Map<Integer, Token> tokens, List<Skipped> skipped, List<Integer> unclosed, List<Span> unclosedComments) {
        List<Span> leaves = new ArrayList<>();
        List<Span> comments = new ArrayList<>();
        for (Token token : tokens.values().stream().sorted(Comparator.comparingInt(token -> token.startPos)).toList()) {
            Span span = span(token);
            boolean ignored = grammar.ignored().contains(token.type);
            if (ignored && token.value.chars().allMatch(Character::isWhitespace)) {
                continue;
            }
            leaves.add(span);
            if (ignored) {
                comments.add(span);
            }
        }
        for (Skipped skip : skipped) {
            leaves.add(skip.text());
        }
        return new Reading(root, nodes, leaves, comments, skipped, unclosed, unclosedComments);
    }

    private GrammarNode node(Tree tree, GrammarNode parent) {
        Meta meta = tree.meta();
        Span span = !meta.empty && meta.containerStartPos != null && meta.containerEndPos != null
                ? new Span(bytes[meta.containerStartPos], bytes[meta.containerEndPos]) : null;
        return node(tree.data, tree.children, parent, span);
    }

    private GrammarNode node(String name, List<Object> children, GrammarNode parent, Span span) {
        GrammarNode node = new GrammarNode(name, span != null ? span : here(parent), indent(span), false, span != null, false, nodes.size());
        node.setParent(parent);
        nodes.add(node);
        for (Object child : children) {
            GrammarNode part;
            if (child instanceof Tree sub) {
                part = node(sub, node);
            } else if (child instanceof Token token) {
                part = leaf(token, node);
            } else {
                part = new GrammarNode(null, here(node), 0, false, false, true, -1);
                part.setParent(node);
            }
            node.parts().add(part);
            if (!part.isEmpty()) {
                node.children().add(part);
            }
        }
        return node;
    }

    private GrammarNode leaf(Token token, GrammarNode parent) {
        Span span = span(token);
        GrammarNode leaf = new GrammarNode(token.type, span, indent(span), true, true, false, nodes.size());
        leaf.setParent(parent);
        nodes.add(leaf);
        return leaf;
    }

    private Span here(GrammarNode parent) {
        int at = parent == null ? text.bomLength()
                : !parent.children().isEmpty() ? parent.children().get(parent.children().size() - 1).own().end() : parent.own().start();
        return new Span(at, at);
    }

    private Span span(Token token) {
        int start = token.startPos != null ? token.startPos : 0;
        int end = token.endPos != null ? token.endPos : start;
        return new Span(bytes[start], bytes[end]);
    }

    private int indent(Span span) {
        return span == null ? 0 : span.start() - text.lines().get(text.lineIndexAt(span.start())).start();
    }

    private static int[] byteOffsets(String source, int bom) {
        int[] offsets = new int[source.length() + 1];
        int at = bom;
        for (int i = 0; i < source.length(); i++) {
            offsets[i] = at;
            char c = source.charAt(i);
            if (Character.isHighSurrogate(c) && i + 1 < source.length() && Character.isLowSurrogate(source.charAt(i + 1))) {
                offsets[++i] = at;
                at += 4;
                continue;
            }
            at += c < 0x80 ? 1 : c < 0x800 ? 2 : 3;
        }
        offsets[source.length()] = at;
        return offsets;
    }

    private static String firstLine(String message) {
        int end = message.length();
        int cr = message.indexOf('\r');
        int lf = message.indexOf('\n');
        if (cr >= 0) {
            end = Math.min(end, cr);
        }
        if (lf >= 0) {
            end = Math.min(end, lf);
        }
        return message.substring(0, end).strip();
    }
}
