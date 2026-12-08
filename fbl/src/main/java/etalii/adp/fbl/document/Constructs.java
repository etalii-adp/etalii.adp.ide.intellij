package etalii.adp.fbl.document;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import etalii.adp.fbl.family.json.JsonMember;
import etalii.adp.fbl.family.json.JsonValue;

/**
 * The constructs of FBL newer than this library reads, by the property that spells each, with the version that added
 * it and the section that defines it (etalii.adp spec 108, data-model.md "Construct support"). A binding that uses one
 * loads with a warning {@code fbl.unsupported-construct} naming it, as FBL §2.7 and §15.1 say a host behind the
 * specification reports what it does not read. A construct leaves this table in the change that teaches the library to
 * read it, and the library's version rises with it.
 */
public final class Constructs {

    /** The FBL version whose constructs this library reads, all of them: FBL 0.6, with the insert constant of 0.8. */
    public static final String SUPPORTED = "0.6";

    /** The code of the warning for a construct this library does not read. */
    public static final String UNSUPPORTED = "fbl.unsupported-construct";

    /** The code of the warning for a binding that declares a newer FBL than {@link #SUPPORTED}. */
    public static final String NEWER_VERSION = "fbl.newer-version";

    /** The format families this library reads (FBL §4). */
    public static final Set<String> FAMILIES = Set.of("yaml", "json", "xml", "lines", "blocks", "bullets", "grammar");

    /** A construct: the version that added it and the section of FBL that defines it. */
    public record Construct(String fbl, String section) {
    }

    // Empty since the grammar family's constructs of FBL 0.15 and 0.16 are read (etalii.adp spec 108, T044); a construct a
    // later FBL adds and this library does not read yet is added here.
    private static final Map<String, Construct> PROPERTIES = Map.of();

    private Constructs() {
    }

    /** The constructs this library does not read, by the property that spells each. */
    public static Map<String, Construct> unsupported() {
        return Map.copyOf(PROPERTIES);
    }

    /**
     * Adds a warning for every construct the binding at {@code pointer} uses that this library does not read: once per
     * property, at its first place, and once for a format family it does not read.
     */
    static void report(JsonValue binding, String pointer, List<Problem> problems) {
        report(binding, pointer, problems, PROPERTIES);
    }

    /** As {@link #report(JsonValue, String, List)}, against the table {@code unread}: the table as it stands, or one a test gives. */
    static void report(JsonValue binding, String pointer, List<Problem> problems, Map<String, Construct> unread) {
        Map<String, String> found = new LinkedHashMap<>();
        walk(binding, pointer, found, unread);
        for (Map.Entry<String, String> use : found.entrySet()) {
            Construct construct = unread.get(use.getKey());
            problems.add(new Problem(use.getValue(), ProblemSeverity.WARNING, "'" + use.getKey() + "' (FBL " + construct.fbl()
                    + ", section " + construct.section() + ") is not read by this library, which reads FBL " + SUPPORTED + ".", UNSUPPORTED));
        }
        JsonValue body = binding.isObject() ? binding.get("body") : null;
        String family = body != null && body.isObject() ? body.string("family") : null;
        if (family != null && !FAMILIES.contains(family)) {
            problems.add(new Problem(pointer + "/body/family", ProblemSeverity.WARNING, "The format family '" + family
                    + "' is not read by this library, which reads " + String.join(", ", FAMILIES.stream().sorted().toList()) + ".", UNSUPPORTED));
        }
    }

    private static void walk(JsonValue value, String pointer, Map<String, String> found, Map<String, Construct> unread) {
        int index = 0;
        for (JsonMember member : value.members()) {
            String here = pointer + "/" + (value.isObject() ? FblDocumentLoader.escape(member.name()) : String.valueOf(index++));
            if (value.isObject() && unread.containsKey(member.name())) {
                found.putIfAbsent(member.name(), here);
            }
            walk(member.value(), here, found, unread);
        }
    }
}
