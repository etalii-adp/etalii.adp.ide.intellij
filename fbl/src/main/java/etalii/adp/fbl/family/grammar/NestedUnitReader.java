package etalii.adp.fbl.family.grammar;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

import etalii.lark.InteractiveParser;
import etalii.lark.Lark;
import etalii.lark.ParserState;
import etalii.lark.TextSlice;
import etalii.lark.Token;
import etalii.lark.UnexpectedInput;

/**
 * A unit read in part inside its blocks (FBL 0.11 §4.9, {@code recover.nested}, rules 4 to 9): where reading stops
 * inside a block, the text is skipped to the next token of {@code sync} at the block's depth, or to the close that ends
 * it, and reading goes on from the parser as it stood after the block's last complete statement; a block the body
 * ends inside is closed where the body ends.
 */
final class NestedUnitReader {

    private record Boundary(ParserState state, int position, int open) {
    }

    private record Lexed(Token token, Integer stop) {
    }

    private final Lark reader;
    private final GrammarScanner scanner;
    private final String text;
    private final String unit;
    private final Set<String> sync;
    private final String open;
    private final String close;
    private final List<GrammarBuild.Skip> skips = new ArrayList<>();
    private final List<Integer> unclosed = new ArrayList<>();

    NestedUnitReader(Lark reader, GrammarScanner scanner, String text, String unit, Set<String> sync, String open, String close) {
        this.reader = reader;
        this.scanner = scanner;
        this.text = text;
        this.unit = unit;
        this.sync = sync;
        this.open = open;
        this.close = close;
    }

    /** The text skipped inside blocks. */
    List<GrammarBuild.Skip> skips() {
        return skips;
    }

    /** Where each block the body ends inside opens. */
    List<Integer> unclosed() {
        return unclosed;
    }

    GrammarBuild.UnitRead read(int position) {
        InteractiveParser parser = reader.parseInteractive(new TextSlice(text, position), unit);
        List<Boundary> blocks = new ArrayList<>();
        Integer first = null;
        int end = position;
        int shifted = 0;
        Iterator<Token> tokens = parser.lexerThread.lex(parser.parserState);
        while (true) {
            InteractiveParser before = ParserSnapshot.of(parser);
            int stop;
            Lexed next = next(tokens);
            if (next == null) {
                break;
            }
            if (next.token() == null) {
                stop = next.stop() != null ? next.stop() : text.length();
            } else if (shift(parser, next.token())) {
                Token token = next.token();
                if (first == null) {
                    first = token.startPos;
                }
                shifted++;
                end = token.endPos != null ? token.endPos : end;
                mark(blocks, parser, token, end);
                continue;
            } else {
                stop = next.token().startPos != null ? next.token().startPos : text.length();
                parser = before;
            }
            if (blocks.isEmpty()) {
                if (shifted > 0) {
                    Object tree = GrammarBuild.accepted(ParserSnapshot.of(parser));
                    if (tree != null) {
                        return new GrammarBuild.UnitRead(tree, first != null ? first : position, null, end);
                    }
                }
                return new GrammarBuild.UnitRead(null, Math.min(first != null ? first : stop, stop), stop, end);
            }
            Boundary top = blocks.get(blocks.size() - 1);
            int to = skipEnd(stop, top.position());
            skips.add(new GrammarBuild.Skip(top.position(), stop, to, false));
            blocks.set(blocks.size() - 1, new Boundary(top.state(), to, top.open()));
            parser = resume(top.state(), to);
            tokens = parser.lexerThread.lex(parser.parserState);
        }
        if (blocks.isEmpty()) {
            if (shifted == 0) {
                return new GrammarBuild.UnitRead(null, position, null, position);
            }
            Object whole = GrammarBuild.accepted(ParserSnapshot.of(parser));
            return whole != null ? new GrammarBuild.UnitRead(whole, first != null ? first : position, null, end)
                    : new GrammarBuild.UnitRead(null, first != null ? first : position, text.length(), end);
        }
        parser = closeAll(parser, blocks, end);
        Object closed = GrammarBuild.accepted(parser);
        return closed != null ? new GrammarBuild.UnitRead(closed, first != null ? first : position, null, end)
                : new GrammarBuild.UnitRead(null, first != null ? first : position, text.length(), end);
    }

    private static Lexed next(Iterator<Token> tokens) {
        try {
            return tokens.hasNext() ? new Lexed(tokens.next(), null) : null;
        } catch (UnexpectedInput e) {
            return new Lexed(null, e.posInStream);
        }
    }

    private static boolean shift(InteractiveParser parser, Token token) {
        if (token == null) {
            return false;
        }
        try {
            parser.feedToken(token);
            return true;
        } catch (UnexpectedInput e) {
            return false;
        }
    }

    private void mark(List<Boundary> blocks, InteractiveParser parser, Token token, int end) {
        if (token.type.equals(open)) {
            blocks.add(new Boundary(ParserSnapshot.of(parser.parserState), end, token.startPos != null ? token.startPos : end));
        } else if (token.type.equals(close) && !blocks.isEmpty()) {
            blocks.remove(blocks.size() - 1);
        } else if (!blocks.isEmpty() && sync.contains(token.type)) {
            Boundary top = blocks.get(blocks.size() - 1);
            blocks.set(blocks.size() - 1, new Boundary(ParserSnapshot.of(parser.parserState), end, top.open()));
        }
    }

    private int skipEnd(int stop, int boundary) {
        Integer found = scanner.endOfSkip(text, stop, sync, open, close);
        int to = found != null ? found : text.length();
        if (to > boundary) {
            return to;
        }
        GrammarScanner.Found token = scanner.tokenAt(text, stop);
        return token != null ? stop + token.length() : Math.min(stop + 1, text.length());
    }

    private InteractiveParser resume(ParserState state, int at) {
        InteractiveParser parser = reader.parseInteractive(new TextSlice(text, at), unit);
        ParserState boundary = ParserSnapshot.of(state);
        parser.parserState.stateStack.clear();
        parser.parserState.stateStack.addAll(boundary.stateStack);
        parser.parserState.valueStack.clear();
        parser.parserState.valueStack.addAll(boundary.valueStack);
        return parser;
    }

    private InteractiveParser closeAll(InteractiveParser parser, List<Boundary> blocks, int end) {
        for (int i = blocks.size() - 1; i >= 0; i--) {
            Boundary block = blocks.get(i);
            unclosed.add(block.open());
            if (close(parser, end)) {
                continue;
            }
            skips.add(new GrammarBuild.Skip(block.position(), text.length(), text.length(), false));
            parser = resume(block.state(), text.length());
            close(parser, end);
        }
        return parser;
    }

    private boolean close(InteractiveParser parser, int at) {
        Set<String> accepts = parser.accepts();
        if (accepts.contains(close)) {
            return shift(parser, synthetic(close, at));
        }
        String needed = null;
        for (String terminal : sync) {
            if (accepts.contains(terminal)) {
                needed = terminal;
                break;
            }
        }
        if (needed == null) {
            return false;
        }
        InteractiveParser trial = ParserSnapshot.of(parser);
        if (!shift(trial, synthetic(needed, at)) || !trial.accepts().contains(close)) {
            return false;
        }
        return shift(parser, synthetic(needed, at)) && shift(parser, synthetic(close, at));
    }

    private static Token synthetic(String type, int at) {
        return new Token(type, "", at, null, null, null, null, at);
    }
}
