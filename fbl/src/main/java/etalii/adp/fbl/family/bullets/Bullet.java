package etalii.adp.fbl.family.bullets;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import etalii.adp.fbl.family.lines.Statement;
import etalii.adp.fbl.rule.Entry;
import etalii.adp.fbl.text.BodyText;
import etalii.adp.fbl.text.Span;
import etalii.adp.fbl.text.TextLine;

/**
 * A list item of the {@code bullets} family (FBL 0.7 §4.8). As a {@link Statement} its content is the item's text,
 * which a rule with {@code within} matches; its own span runs from its marker to the end of its last line, and its
 * line span adds the indentation before the marker and the last line's ending.
 */
final class Bullet extends Statement {

    /** The 0-based lines of the continuation: from its first line to its last before the first nested item, blank lines between them included. */
    private final List<Integer> continuation = new ArrayList<>();
    /** Which of the continuation's lines are blank, read as empty lines. */
    private final Set<Integer> blankLines = new HashSet<>();
    /** Blank lines seen since the last continuation line: part of the continuation only when a line follows them there. */
    private List<Integer> blanks = new ArrayList<>();
    private boolean nested;
    private final int markerColumn;
    private final int contentColumn;
    private final char marker;
    private final String indentText;

    /**
     * @param markerColumn the column of the marker, a tab counting four columns
     * @param contentColumn the column where the item's text begins, or the marker's column plus two when it has none
     * @param marker the marker: {@code -}, {@code *} or {@code +}
     * @param indentText the whitespace before the marker, as written
     */
    Bullet(int firstLine, String content, int[] offsets, Span own, int indent, int markerColumn, int contentColumn, char marker, String indentText) {
        super(firstLine, content, offsets, own, indent);
        this.markerColumn = markerColumn;
        this.contentColumn = contentColumn;
        this.marker = marker;
        this.indentText = indentText;
    }

    int markerColumn() {
        return markerColumn;
    }

    int contentColumn() {
        return contentColumn;
    }

    char marker() {
        return marker;
    }

    String indentText() {
        return indentText;
    }

    List<Integer> continuation() {
        return continuation;
    }

    /** A line that is no item and stands while this item is the deepest open one. */
    void addLine(int line) {
        if (!nested) {
            continuation.addAll(blanks);
            continuation.add(line);
            blanks = new ArrayList<>();
        }
        setLastLine(line);
    }

    /** A blank line while this item is the deepest open one. */
    void addBlank(int line) {
        if (nested || continuation.isEmpty()) {
            return;
        }
        blanks.add(line);
        blankLines.add(line);
    }

    void nest(Bullet item) {
        nested = true;
        item.setParent(this);
        children().add(item);
    }

    /** Ends the spans at the item's last line, once every line is read; nested items are closed first. */
    void close(BodyText text) {
        for (Entry child : children()) {
            if (child instanceof Bullet bullet) {
                setLastLine(Math.max(lastLine(), bullet.lastLine()));
            }
        }
        TextLine last = text.lines().get(lastLine());
        setOwn(new Span(own().start(), last.contentEnd()));
        setLineSpan(new Span(lineSpan().start(), last.end()));
    }

    /**
     * The span the continuation's value is written in (FBL 0.7 §6.3): from the end of the item line, before its
     * ending, to the end of the continuation's last line, before its ending; null without continuation.
     */
    Span continuationSpan(BodyText text) {
        if (continuation.isEmpty()) {
            return null;
        }
        return new Span(text.lines().get(firstLine()).contentEnd(), text.lines().get(continuation.get(continuation.size() - 1)).contentEnd());
    }

    /**
     * The continuation as text (FBL 0.7 §4.8): its lines joined by LF, each without the whitespace before the content
     * column, a blank line read as an empty one.
     */
    String continuationText(BodyText text) {
        List<String> lines = new ArrayList<>();
        for (int line : continuation) {
            TextLine at = text.lines().get(line);
            lines.add(blankLines.contains(line) ? "" : Columns.without(text.text(at.start(), at.contentEnd()), contentColumn));
        }
        return String.join("\n", lines);
    }
}
