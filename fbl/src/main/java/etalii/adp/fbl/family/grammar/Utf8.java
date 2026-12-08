package etalii.adp.fbl.family.grammar;

/** UTF-8 lengths of text, as a body's spans count bytes and Java's text counts UTF-16 units. */
final class Utf8 {

    private Utf8() {
    }

    /** The UTF-8 length of {@code text}. */
    static int length(String text) {
        return length(text, 0, text.length());
    }

    /** The UTF-8 length of {@code text} from {@code from} to {@code to}, UTF-16 offsets. */
    static int length(String text, int from, int to) {
        int bytes = 0;
        for (int i = from; i < to; i++) {
            char c = text.charAt(i);
            if (c < 0x80) {
                bytes += 1;
            } else if (c < 0x800) {
                bytes += 2;
            } else if (Character.isHighSurrogate(c) && i + 1 < to && Character.isLowSurrogate(text.charAt(i + 1))) {
                bytes += 4;
                i++;
            } else {
                bytes += 3;
            }
        }
        return bytes;
    }
}
