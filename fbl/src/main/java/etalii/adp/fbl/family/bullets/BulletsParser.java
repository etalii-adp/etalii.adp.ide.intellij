package etalii.adp.fbl.family.bullets;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import etalii.adp.fbl.family.lines.LinesFamily;
import etalii.adp.fbl.family.lines.Statement;
import etalii.adp.fbl.text.BodyText;
import etalii.adp.fbl.text.Span;
import etalii.adp.fbl.text.TextLine;

/**
 * The reading of a body of the {@code bullets} family into its kinds of line (FBL 0.7 §4.8): list items nested by
 * their indentation, headings, statements, and the fences and thematic breaks that are none of these. A port of the
 * other hosts' {@code BulletsParser}, which mirrors {@code bullets_of} in etalii.adp's
 * {@code .github/scripts/validate-examples.py}.
 */
final class BulletsParser {

    /** A heading of a bullets body (FBL 0.7 §4.8): its 0-based line, its level and its text. */
    record Heading(int line, int level, String text) {
    }

    /** An open fence: its character, its length, and the item whose continuation holds it, or null. */
    private record Fence(char character, int length, Bullet owner) {
    }

    private static final Pattern THEMATIC_BREAK = Pattern.compile("^[ \\t]*(?:(?:-[ \\t]*){3,}|(?:\\*[ \\t]*){3,}|(?:_[ \\t]*){3,})$");
    private static final Pattern FENCE_OPENING = Pattern.compile("^(`{3,}|~{3,})");
    private static final Pattern HEADING_MARK = Pattern.compile("^(#{1,6})(?:[ \\t]|$)");
    private static final Pattern CLOSING_HASHES = Pattern.compile("(?:^|[ \\t]+)#+$");

    private final BodyText text;
    /** Every item and statement, in document order. */
    private final List<Statement> entries = new ArrayList<>();
    private final List<Heading> headings = new ArrayList<>();
    /** The content of every line that is not blank: every byte of the body is in one, or is whitespace. */
    private final List<Span> leaves = new ArrayList<>();

    BulletsParser(BodyText text) {
        this.text = text;
    }

    List<Statement> entries() {
        return entries;
    }

    List<Heading> headings() {
        return headings;
    }

    List<Span> leaves() {
        return leaves;
    }

    void parse() {
        byte[] bytes = text.bytes();
        List<TextLine> lines = text.lines();
        List<Bullet> open = new ArrayList<>();
        Fence fence = null;
        for (int index = 0; index < lines.size(); index++) {
            TextLine line = lines.get(index);
            int start = index == 0 ? Math.max(line.start(), text.bomLength()) : line.start();
            int first = start;
            while (first < line.contentEnd() && (bytes[first] == ' ' || bytes[first] == '\t')) {
                first++;
            }
            if (first < line.contentEnd()) {
                leaves.add(new Span(first, line.contentEnd()));
            }
            String rest = text.text(first, line.contentEnd());
            // Rule 1: the lines after the one that opens a fence, up to the one that closes it.
            if (fence != null) {
                Fence inside = fence;
                if (closes(rest, inside.character(), inside.length())) {
                    fence = null;
                }
                if (inside.owner() != null) {
                    inside.owner().addLine(index);
                }
                continue;
            }
            // Rule 2: a blank line closes nothing.
            if (first == line.contentEnd()) {
                if (!open.isEmpty()) {
                    open.get(open.size() - 1).addBlank(index);
                }
                continue;
            }
            // Rule 3: any other line closes every open item whose marker stands at its indentation or deeper.
            int indentation = Columns.of(text.text(start, first));
            while (!open.isEmpty() && open.get(open.size() - 1).markerColumn() >= indentation) {
                open.remove(open.size() - 1);
            }
            String whole = text.text(start, line.contentEnd());
            char lead = rest.charAt(0);
            // Rule 4: an item line.
            if ((lead == '-' || lead == '*' || lead == '+') && (rest.length() == 1 || isBlank(rest.charAt(1))) && !THEMATIC_BREAK.matcher(whole).find()) {
                Bullet item = item(index, start, first, indentation, rest, open.isEmpty() ? null : open.get(open.size() - 1));
                entries.add(item);
                open.add(item);
                continue;
            }
            Matcher opens = FENCE_OPENING.matcher(rest);
            boolean opensFence = opens.find();
            // Rule 5: a continuation line of the deepest open item, which owns a fence opening on it.
            if (!open.isEmpty()) {
                Bullet deepest = open.get(open.size() - 1);
                deepest.addLine(index);
                if (opensFence) {
                    fence = new Fence(opens.group(1).charAt(0), opens.group(1).length(), deepest);
                }
                continue;
            }
            // Rules 6 to 9, with no item open: a heading, an unbound fence, a thematic break, a statement.
            Matcher heading = indentation <= 3 ? HEADING_MARK.matcher(rest) : null;
            if (heading != null && heading.find()) {
                String title = trimBlanks(CLOSING_HASHES.matcher(trimBlanks(rest.substring(heading.group(1).length()))).replaceFirst(""));
                headings.add(new Heading(index, heading.group(1).length(), title));
            } else if (opensFence) {
                fence = new Fence(opens.group(1).charAt(0), opens.group(1).length(), null);
            } else if (!THEMATIC_BREAK.matcher(whole).find()) {
                entries.add(statement(index, start, first, rest));
            }
        }
        for (int i = entries.size() - 1; i >= 0; i--) {
            if (entries.get(i) instanceof Bullet bullet) {
                bullet.close(text);
            }
        }
    }

    private Bullet item(int index, int start, int first, int indentation, String rest, Bullet parent) {
        TextLine line = text.lines().get(index);
        String after = rest.substring(1);
        String itemText = trimStart(after);
        String whitespace = after.substring(0, after.length() - itemText.length());
        int textStart = first + 1 + whitespace.getBytes(UTF_8).length;
        Bullet item = new Bullet(
                index,
                itemText,
                LinesFamily.byteOffsets(itemText, textStart),
                new Span(first, line.contentEnd()),
                first - start,
                indentation,
                !itemText.isEmpty() ? indentation + 1 + Columns.of(whitespace) : indentation + 2,
                rest.charAt(0),
                text.text(start, first));
        item.setLineSpan(new Span(start, line.end()));
        item.setFirstLineSpan(new Span(textStart, line.contentEnd()));
        if (parent != null) {
            parent.nest(item);
        }
        return item;
    }

    private Statement statement(int index, int start, int first, String rest) {
        TextLine line = text.lines().get(index);
        String trimmed = trimEnd(rest);
        Statement statement = new Statement(index, rest, LinesFamily.byteOffsets(rest, first), new Span(first, first + trimmed.getBytes(UTF_8).length), first - start);
        statement.setLineSpan(new Span(start, line.end()));
        return statement;
    }

    private static boolean isBlank(char character) {
        return character == ' ' || character == '\t';
    }

    private static String trimStart(String value) {
        int start = 0;
        while (start < value.length() && isBlank(value.charAt(start))) {
            start++;
        }
        return value.substring(start);
    }

    private static String trimEnd(String value) {
        int end = value.length();
        while (end > 0 && isBlank(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(0, end);
    }

    private static String trimBlanks(String value) {
        return trimEnd(trimStart(value));
    }

    /** Whether a line's text after its indentation closes a fence of {@code length} or more of {@code character}, with nothing but whitespace after the run. */
    private static boolean closes(String rest, char character, int length) {
        int run = 0;
        while (run < rest.length() && rest.charAt(run) == character) {
            run++;
        }
        if (run < length) {
            return false;
        }
        for (int i = run; i < rest.length(); i++) {
            if (!isBlank(rest.charAt(i))) {
                return false;
            }
        }
        return true;
    }
}
