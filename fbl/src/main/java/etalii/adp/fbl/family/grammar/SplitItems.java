package etalii.adp.fbl.family.grammar;

import java.util.ArrayList;
import java.util.List;

import etalii.adp.fbl.text.Span;

/**
 * A value cut into items at its slot's {@code split} (FBL 0.13 §4.9): cut at each occurrence, each piece trimmed of
 * Unicode white space, an empty piece no item; each item with the span of its bytes.
 */
final class SplitItems {

    private SplitItems() {
    }

    /** One item: its text and its span. */
    record Piece(String text, Span span) {
    }

    /** The items of {@code value}, written from byte {@code start}, cut at {@code split}. */
    static List<Piece> cut(String value, int start, String split) {
        List<Piece> items = new ArrayList<>();
        int from = 0;
        while (from <= value.length()) {
            int at = value.indexOf(split, from);
            int end = at < 0 ? value.length() : at;
            int[] piece = trimmed(value, from, end);
            if (piece != null) {
                int offset = start + Utf8.length(value, 0, piece[0]);
                items.add(new Piece(value.substring(piece[0], piece[1]), new Span(offset, offset + Utf8.length(value, piece[0], piece[1]))));
            }
            if (at < 0) {
                break;
            }
            from = at + split.length();
        }
        return items;
    }

    private static int[] trimmed(String value, int from, int to) {
        while (from < to && isWhite(value.codePointAt(from))) {
            from += Character.charCount(value.codePointAt(from));
        }
        while (to > from && isWhite(value.codePointBefore(to))) {
            to -= Character.charCount(value.codePointBefore(to));
        }
        return from < to ? new int[] {from, to} : null;
    }

    /** Unicode white space, as .NET's {@code Rune.IsWhiteSpace} has it: the separators and the control characters that are white space. */
    static boolean isWhite(int codePoint) {
        return Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint) || codePoint == 0x85;
    }
}
