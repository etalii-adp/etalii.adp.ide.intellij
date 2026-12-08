package etalii.adp.fbl.links;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.util.Set;
import java.util.function.IntPredicate;

/**
 * A link as FBL 0.23 §17.1 writes it, {@code $<document-id>@<document-name>[#<element-id>[.<name-prop>][=<name>]]}: to a
 * document, or to an element of it. Read by splitting at the separators first and unescaping each part after; written
 * with each part escaped only where a character would end it.
 *
 * @param documentId the target document's id
 * @param documentName the target document's file name, with its extension and without its folder
 * @param element the target element; null for a link to the document as a whole
 */
public record Link(String documentId, String documentName, ElementPart element) {

    /**
     * The part of a link after {@code #}.
     *
     * @param id the element's id
     * @param nameProp the attribute of the target element that names it; null for its type's name property
     * @param name that attribute's value as last seen; null until load-time validation fills it in
     */
    public record ElementPart(String id, String nameProp, String name) {
    }

    private static final Set<Integer> ENDS_AN_ID = Set.of((int) '$', (int) '@', (int) '#', (int) '.', (int) '=');
    private static final Set<Integer> ENDS_A_FILE_NAME = Set.of((int) '#');
    private static final Set<Integer> ENDS_A_NAME = Set.of();

    /** A link to a document as a whole. */
    public static Link toDocument(String documentId, String documentName) {
        return new Link(documentId, documentName, null);
    }

    /** A link to an element, named by {@code nameProp} (null for the type's name property) with the cached {@code name}. */
    public static Link toElement(String documentId, String documentName, String id, String nameProp, String name) {
        return new Link(documentId, documentName, new ElementPart(id, nameProp, name));
    }

    /** The name a link caches, or null. */
    public String cachedName() {
        return element == null ? null : element.name();
    }

    private static boolean isControl(int c) {
        return c < 0x20 || c == 0x7f;
    }

    private static boolean idChar(int c) {
        return !isControl(c) && "#$%.=@".indexOf(c) < 0;
    }

    private static boolean fileChar(int c) {
        return !isControl(c) && c != '#' && c != '%';
    }

    private static boolean textChar(int c) {
        return !isControl(c) && c != '%';
    }

    /** One part of a link unescaped, or null when it holds a character its part does not allow, or is empty where it must not be. */
    private static String part(String raw, IntPredicate allowed, boolean mayBeEmpty) {
        if (raw.isEmpty() && !mayBeEmpty) {
            return null;
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int at = 0;
        while (at < raw.length()) {
            int c = raw.codePointAt(at);
            if (c == '%') {
                if (at + 3 > raw.length() || !raw.substring(at + 1, at + 3).matches("[0-9a-fA-F]{2}")) {
                    return null;
                }
                bytes.write(Integer.parseInt(raw.substring(at + 1, at + 3), 16));
                at += 3;
            } else if (allowed.test(c)) {
                bytes.writeBytes(new String(Character.toChars(c)).getBytes(UTF_8));
                at += Character.charCount(c);
            } else {
                return null;
            }
        }
        try {
            return UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes.toByteArray())).toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    private static String escape(String text, Set<Integer> reserved) {
        StringBuilder escaped = new StringBuilder();
        text.codePoints().forEach(c -> {
            if (c == '%' || reserved.contains(c)) {
                for (byte b : new String(Character.toChars(c)).getBytes(UTF_8)) {
                    escaped.append('%').append(String.format("%02X", b & 0xff));
                }
            } else {
                escaped.appendCodePoint(c);
            }
        });
        return escaped.toString();
    }

    /** Reads a link, or null when {@code text} is not one ({@code link.malformed}). */
    public static Link parse(String text) {
        if (!text.startsWith("$")) {
            return null;
        }
        String rest = text.substring(1);
        int at = rest.indexOf('@');
        if (at < 0) {
            return null;
        }
        String rawId = rest.substring(0, at);
        String afterId = rest.substring(at + 1);
        int hash = afterId.indexOf('#');
        String rawName = hash < 0 ? afterId : afterId.substring(0, hash);
        String rawElement = hash < 0 ? null : afterId.substring(hash + 1);
        String documentId = part(rawId, Link::idChar, false);
        String documentName = part(rawName, Link::fileChar, false);
        if (documentId == null || documentName == null) {
            return null;
        }
        if (rawElement == null) {
            return toDocument(documentId, documentName);
        }
        int equals = rawElement.indexOf('=');
        String beforeName = equals < 0 ? rawElement : rawElement.substring(0, equals);
        String rawCached = equals < 0 ? null : rawElement.substring(equals + 1);
        int dot = beforeName.indexOf('.');
        String rawElementId = dot < 0 ? beforeName : beforeName.substring(0, dot);
        String rawProp = dot < 0 ? null : beforeName.substring(dot + 1);
        String id = part(rawElementId, Link::idChar, false);
        String nameProp = rawProp == null ? null : part(rawProp, Link::idChar, false);
        String name = rawCached == null ? null : part(rawCached, Link::textChar, true);
        if (id == null || (rawProp != null && nameProp == null) || (rawCached != null && name == null)) {
            return null;
        }
        return toElement(documentId, documentName, id, nameProp, name);
    }

    /** The link as it is written, each part escaped where a character would end it. */
    public String text() {
        StringBuilder text = new StringBuilder("$").append(escape(documentId, ENDS_AN_ID)).append('@').append(escape(documentName, ENDS_A_FILE_NAME));
        if (element != null) {
            text.append('#').append(escape(element.id(), ENDS_AN_ID));
            if (element.nameProp() != null) {
                text.append('.').append(escape(element.nameProp(), ENDS_AN_ID));
            }
            if (element.name() != null) {
                text.append('=').append(escape(element.name(), ENDS_A_NAME));
            }
        }
        return text.toString();
    }
}
