package etalii.adp.fbl.links;

import java.security.SecureRandom;

/**
 * New ids by DISL's and DESL's {@code nanoid} strategy (DISL 0.12, DESL 0.5): random characters of an alphabet, every
 * character equally likely. A document id (FBL 0.23 §17.2) is one.
 */
public final class Ids {

    /** The alphabet {@code base36}: the digits and the lower-case letters. */
    public static final String BASE36 = "0123456789abcdefghijklmnopqrstuvwxyz";

    /** nanoid's own 64 characters (DESL 0.5 §5.3.6): what a {@code nanoid} rule that names no alphabet draws from. */
    public static final String NANOID = "useandom-26T198340PX75pxJACKVERYMINDBUSHWOLF_GQZbfghjklqvwyzrict";

    private static final SecureRandom RANDOM = new SecureRandom();

    private Ids() {
    }

    /** The alphabet a {@code nanoid} rule names: {@code base36}, {@code nanoid}, {@code alphanumeric}, or the characters it lists; {@code base36} when it names none. */
    public static String alphabetOf(String name) {
        if (name == null || name.equals("base36")) {
            return BASE36;
        }
        if (name.equals("nanoid")) {
            return NANOID;
        }
        if (name.equals("alphanumeric")) {
            return "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
        }
        return name;
    }

    /** A new id of eight {@code base36} characters. */
    public static String nanoid() {
        return nanoid(BASE36, 8);
    }

    /** A new id of {@code length} characters of {@code alphabet}, each drawn uniformly: a random byte that would favour the first characters is drawn again. */
    public static String nanoid(String alphabet, int length) {
        int[] characters = alphabet.codePoints().toArray();
        if (characters.length == 0 || characters.length > 256) {
            throw new IllegalArgumentException("An alphabet has 1 to 256 characters.");
        }
        int usable = 256 - (256 % characters.length);
        StringBuilder id = new StringBuilder();
        int count = 0;
        byte[] bytes = new byte[32];
        while (count < length) {
            RANDOM.nextBytes(bytes);
            for (byte b : bytes) {
                int value = b & 0xff;
                if (value < usable && count < length) {
                    id.appendCodePoint(characters[value % characters.length]);
                    count++;
                }
            }
        }
        return id.toString();
    }
}
