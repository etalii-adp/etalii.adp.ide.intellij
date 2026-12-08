package etalii.adp.fbl.document;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A slot's {@code escape} (FBL 0.11 §5.2), {@code {"with": "\\", "quote": "\""}}: the character that escapes, and the
 * quote it escapes, each one character; and, of FBL 0.15 §5.2, the other {@code sequences} it reads (the character after
 * {@code with}, and the character it stands for), its {@code unicode} sequences (the letter after {@code with}, and how
 * many hexadecimal digits of a code point follow it), the characters it {@code writes} by their sequence, and its
 * {@code requote}, the quote a whole node is written in anew when the value is set, or null.
 */
public record SlotEscape(char with, char quote, Character requote, Map<Character, Character> sequences, Map<Character, Integer> unicode,
        List<Character> writes) {

    public SlotEscape {
        sequences = sequences == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(sequences));
        unicode = unicode == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(unicode));
        writes = writes == null ? List.of() : List.copyOf(writes);
    }

    public SlotEscape(char with, char quote, Character requote) {
        this(with, quote, requote, null, null, null);
    }

    /**
     * The value of {@code text}: {@code with} before {@code quote} or {@code with} read as that character, before a key of
     * {@code sequences} as what it stands for, before a key of {@code unicode} and that many hexadecimal digits as that
     * code point; {@code with} before any other character kept as it is.
     */
    public String read(String text) {
        if (text.indexOf(with) < 0) {
            return text;
        }
        StringBuilder read = new StringBuilder(text.length());
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c != with || i + 1 >= text.length()) {
                read.append(c);
                i++;
                continue;
            }
            char next = text.charAt(i + 1);
            if (next == quote || next == with) {
                read.append(next);
                i += 2;
            } else if (sequences.containsKey(next)) {
                read.append(sequences.get(next).charValue());
                i += 2;
            } else if (unicode.containsKey(next)) {
                int digits = unicode.get(next);
                int point = codePoint(text, i + 2, digits);
                if (point >= 0) {
                    read.appendCodePoint(point);
                    i += 2 + digits;
                } else {
                    read.append(c);
                    i++;
                }
            } else {
                read.append(c);
                i++;
            }
        }
        return read.toString();
    }

    /** {@code value} as written: each quote and escape character escaped, and each character of {@code writes} by its sequence. */
    public String write(String value) {
        StringBuilder written = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == with || c == quote) {
                written.append(with).append(c);
                continue;
            }
            Character key = writes.contains(c) ? sequenceOf(c) : null;
            if (key != null) {
                written.append(with).append(key.charValue());
            } else {
                written.append(c);
            }
        }
        return written.toString();
    }

    private Character sequenceOf(char stands) {
        for (Map.Entry<Character, Character> sequence : sequences.entrySet()) {
            if (sequence.getValue() == stands) {
                return sequence.getKey();
            }
        }
        return null;
    }

    /** The code point written as {@code digits} hexadecimal digits at {@code start}; -1 when they are not there or name none. */
    private static int codePoint(String text, int start, int digits) {
        if (start + digits > text.length()) {
            return -1;
        }
        int point = 0;
        for (int i = start; i < start + digits; i++) {
            int digit = text.charAt(i) < 128 ? Character.digit(text.charAt(i), 16) : -1;
            if (digit < 0) {
                return -1;
            }
            point = point * 16 + digit;
            if (point > Character.MAX_CODE_POINT) {
                return -1;
            }
        }
        return point >= Character.MIN_SURROGATE && point <= Character.MAX_SURROGATE ? -1 : point;
    }
}
