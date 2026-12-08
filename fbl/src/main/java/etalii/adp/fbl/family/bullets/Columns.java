package etalii.adp.fbl.family.bullets;

import java.util.ArrayList;
import java.util.List;

/** Columns as the {@code bullets} family counts them (FBL 0.7 §4.8): from 0, a tab four columns wherever it stands. */
final class Columns {

    private static final int TAB_WIDTH = 4;

    /** One line of a text and the line ending after it, empty for the last line of a text without a final one. */
    record Line(String line, String ending) {
    }

    private Columns() {
    }

    private static int width(char character) {
        return character == '\t' ? TAB_WIDTH : 1;
    }

    /** The columns of a run of spaces and tabs. */
    static int of(String whitespace) {
        int columns = 0;
        for (int i = 0; i < whitespace.length(); i++) {
            columns += width(whitespace.charAt(i));
        }
        return columns;
    }

    /**
     * {@code line} with the whitespace before {@code column} taken off: a line indented less loses all of it, and a
     * tab the column cuts into is replaced by the spaces that remain of it.
     */
    static String without(String line, int column) {
        int at = 0;
        int index = 0;
        while (index < line.length() && (line.charAt(index) == ' ' || line.charAt(index) == '\t') && at < column) {
            int step = width(line.charAt(index));
            if (at + step > column) {
                return " ".repeat(at + step - column) + line.substring(index + 1);
            }
            at += step;
            index++;
        }
        return line.substring(index);
    }

    /** {@code line} shifted by {@code shift} columns: right by writing spaces before it, left by {@link #without}. */
    static String shifted(String line, int shift) {
        return shift >= 0 ? " ".repeat(shift) + line : without(line, -shift);
    }

    /** The lines of {@code text}, each with its ending. */
    static List<Line> linesOf(String text) {
        List<Line> lines = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c != '\r' && c != '\n') {
                continue;
            }
            String ending = c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n' ? "\r\n" : String.valueOf(c);
            lines.add(new Line(text.substring(start, i), ending));
            i += ending.length() - 1;
            start = i + 1;
        }
        if (start < text.length()) {
            lines.add(new Line(text.substring(start), ""));
        }
        return lines;
    }

    /** Text written as lines, each after a line ending: {@code value}'s lines, each indented with spaces to {@code column}, an empty line written empty. */
    static String indented(String value, int column, String newline) {
        StringBuilder output = new StringBuilder();
        for (String line : value.split("\n", -1)) {
            output.append(newline);
            if (!line.isEmpty()) {
                output.append(" ".repeat(column)).append(line);
            }
        }
        return output.toString();
    }
}
