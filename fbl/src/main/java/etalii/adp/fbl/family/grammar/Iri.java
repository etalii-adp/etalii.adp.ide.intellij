package etalii.adp.fbl.family.grammar;

/**
 * IRI references resolved against a base as RFC 3986 §5.2 says, for the terms of {@code body.prefixes} (FBL 0.15 §4.9):
 * the scheme and the authority written in lower case, the dot segments removed.
 */
final class Iri {

    private Iri() {
    }

    /** Whether {@code iri} starts with a scheme: an ASCII letter, then letters, digits, '+', '-' or '.', then a colon. */
    static boolean isAbsolute(String iri) {
        if (iri.isEmpty() || !isAsciiLetter(iri.charAt(0))) {
            return false;
        }
        for (int i = 1; i < iri.length(); i++) {
            char c = iri.charAt(i);
            if (c == ':') {
                return true;
            }
            if (!(isAsciiLetter(c) || (c >= '0' && c <= '9') || c == '+' || c == '-' || c == '.')) {
                return false;
            }
        }
        return false;
    }

    /** {@code reference} resolved against {@code base}; null when the base is not absolute. */
    static String resolve(String base, String reference) {
        if (!isAbsolute(base)) {
            return null;
        }
        Parts b = split(base);
        Parts r = split(reference);
        if (!r.scheme().isEmpty()) {
            return compose(r.scheme(), r.authority(), removeDotSegments(r.path()), r.query(), r.fragment());
        }
        if (r.authority() != null) {
            return compose(b.scheme(), r.authority(), removeDotSegments(r.path()), r.query(), r.fragment());
        }
        String path;
        String query;
        if (r.path().isEmpty()) {
            path = b.path();
            query = r.query() != null ? r.query() : b.query();
        } else if (r.path().startsWith("/")) {
            path = removeDotSegments(r.path());
            query = r.query();
        } else {
            path = removeDotSegments(merge(b, r.path()));
            query = r.query();
        }
        return compose(b.scheme(), b.authority(), path, query, r.fragment());
    }

    private record Parts(String scheme, String authority, String path, String query, String fragment) {
    }

    private static Parts split(String reference) {
        String rest = reference;
        String fragment = null;
        int hash = rest.indexOf('#');
        if (hash >= 0) {
            fragment = rest.substring(hash + 1);
            rest = rest.substring(0, hash);
        }
        String query = null;
        int question = rest.indexOf('?');
        if (question >= 0) {
            query = rest.substring(question + 1);
            rest = rest.substring(0, question);
        }
        String scheme = "";
        int colon = rest.indexOf(':');
        if (colon >= 0 && isAbsolute(rest.substring(0, colon + 1))) {
            scheme = rest.substring(0, colon);
            rest = rest.substring(colon + 1);
        }
        String authority = null;
        if (rest.startsWith("//")) {
            String after = rest.substring(2);
            int end = after.indexOf('/');
            if (end < 0) {
                end = after.length();
            }
            authority = after.substring(0, end);
            rest = after.substring(end);
        }
        return new Parts(scheme, authority, rest, query, fragment);
    }

    private static String removeDotSegments(String path) {
        String input = path;
        StringBuilder output = new StringBuilder();
        while (!input.isEmpty()) {
            if (input.startsWith("../")) {
                input = input.substring(3);
            } else if (input.startsWith("./")) {
                input = input.substring(2);
            } else if (input.startsWith("/./")) {
                input = input.substring(2);
            } else if (input.equals("/.")) {
                input = "/";
            } else if (input.startsWith("/../") || input.equals("/..")) {
                input = input.equals("/..") ? "/" : input.substring(3);
                int at = output.lastIndexOf("/");
                output.setLength(Math.max(at, 0));
            } else if (input.equals(".") || input.equals("..")) {
                input = "";
            } else {
                int start = input.startsWith("/") ? 1 : 0;
                int slash = input.indexOf('/', start);
                int end = slash < 0 ? input.length() : slash;
                output.append(input, 0, end);
                input = input.substring(end);
            }
        }
        return output.toString();
    }

    private static String merge(Parts base, String path) {
        if (base.authority() != null && base.path().isEmpty()) {
            return "/" + path;
        }
        int at = base.path().lastIndexOf('/');
        return at >= 0 ? base.path().substring(0, at + 1) + path : path;
    }

    private static String compose(String scheme, String authority, String path, String query, String fragment) {
        StringBuilder out = new StringBuilder();
        out.append(lowerAscii(scheme)).append(':');
        if (authority != null) {
            out.append("//").append(lowerAscii(authority));
            if (path.isEmpty()) {
                out.append('/');
            }
        }
        out.append(path);
        if (query != null) {
            out.append('?').append(query);
        }
        if (fragment != null) {
            out.append('#').append(fragment);
        }
        return out.toString();
    }

    private static String lowerAscii(String text) {
        StringBuilder lower = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            lower.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return lower.toString();
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }
}
