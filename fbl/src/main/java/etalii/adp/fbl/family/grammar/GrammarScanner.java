package etalii.adp.fbl.family.grammar;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import etalii.lark.LarkPattern;
import etalii.lark.PyRegex;
import etalii.lark.TerminalDef;

/**
 * The grammar's terminals matched one place at a time, whatever the parser would accept there: how a skip finds the
 * end of the text it skips (FBL 0.9 §4.9, recover). The longest match wins, then the higher priority, then a string
 * over a pattern, as Lark's own lexer decides.
 */
final class GrammarScanner {

    private record Scanned(String name, Pattern pattern, int priority, boolean string) {
    }

    /** A token found: its terminal and its length in UTF-16 units. */
    record Found(String terminal, int length) {
    }

    private final List<Scanned> terminals = new ArrayList<>();

    GrammarScanner(List<TerminalDef> terminals, int flags) {
        for (TerminalDef terminal : terminals) {
            this.terminals.add(new Scanned(terminal.name, PyRegex.compile(terminal.pattern.toRegexp(), flags), terminal.priority,
                    terminal.pattern instanceof LarkPattern.Str));
        }
    }

    /** The end of the first token of {@code sync} from {@code from} on, a character no terminal matches skipped; null when none follows. */
    Integer endOfSync(String text, int from, Set<String> sync) {
        int position = from;
        while (position < text.length()) {
            Found token = longest(text, position);
            if (token == null) {
                position += step(text, position);
                continue;
            }
            position += token.length();
            if (sync.contains(token.terminal())) {
                return position;
            }
        }
        return null;
    }

    /**
     * The end of a skip inside a block (FBL 0.11 §4.9, rule 5): after the first token of {@code sync} at the block's own
     * depth, or right before the close that ends the block; null when neither follows.
     */
    Integer endOfSkip(String text, int from, Set<String> sync, String open, String close) {
        int position = from;
        int depth = 0;
        while (position < text.length()) {
            Found token = longest(text, position);
            if (token == null) {
                position += step(text, position);
                continue;
            }
            String name = token.terminal();
            if (name.equals(close) && depth == 0) {
                return position;
            }
            if (name.equals(open)) {
                depth++;
            } else if (name.equals(close)) {
                depth--;
            }
            position += token.length();
            if (sync.contains(name)) {
                return position;
            }
        }
        return null;
    }

    /** The token at {@code position}, or null. */
    Found tokenAt(String text, int position) {
        return position < text.length() ? longest(text, position) : null;
    }

    private static int step(String text, int position) {
        return Character.isHighSurrogate(text.charAt(position)) && position + 1 < text.length() && Character.isLowSurrogate(text.charAt(position + 1)) ? 2 : 1;
    }

    private Found longest(String text, int position) {
        Scanned best = null;
        int bestLength = 0;
        for (Scanned terminal : terminals) {
            Matcher matcher = terminal.pattern().matcher(text);
            matcher.region(position, text.length());
            matcher.useTransparentBounds(true);
            matcher.useAnchoringBounds(false);
            if (!matcher.lookingAt()) {
                continue;
            }
            int length = matcher.end() - position;
            if (length == 0) {
                continue;
            }
            if (best == null || wins(terminal, length, best, bestLength)) {
                best = terminal;
                bestLength = length;
            }
        }
        return best == null ? null : new Found(best.name(), bestLength);
    }

    private static boolean wins(Scanned terminal, int length, Scanned chosen, int chosenLength) {
        if (length != chosenLength) {
            return length > chosenLength;
        }
        if (terminal.priority() != chosen.priority()) {
            return terminal.priority() > chosen.priority();
        }
        return terminal.string() && !chosen.string();
    }
}
