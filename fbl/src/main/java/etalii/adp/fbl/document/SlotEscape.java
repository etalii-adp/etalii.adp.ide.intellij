package etalii.adp.fbl.document;

/**
 * A slot's {@code escape} (FBL 0.11 §5.2), {@code {"with": "\\", "quote": "\""}}: the character that escapes, and the
 * quote it escapes, each one character; and its {@code requote} (FBL 0.15 §5.2), the quote a whole node is written in
 * anew when the value is set, or null.
 */
public record SlotEscape(char with, char quote, Character requote) {

    /** The value of {@code text}: each escaped quote or escape character as itself. */
    public String read(String text) {
        if (text.indexOf(with) < 0) {
            return text;
        }
        StringBuilder read = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == with && i + 1 < text.length() && (text.charAt(i + 1) == quote || text.charAt(i + 1) == with)) {
                i++;
            }
            read.append(text.charAt(i));
        }
        return read.toString();
    }

    /** {@code value} as written: each quote and escape character escaped. */
    public String write(String value) {
        StringBuilder written = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == with || c == quote) {
                written.append(with);
            }
            written.append(c);
        }
        return written.toString();
    }
}
