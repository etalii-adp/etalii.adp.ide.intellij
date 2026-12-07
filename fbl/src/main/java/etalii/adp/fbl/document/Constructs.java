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

    /** The FBL version whose constructs this library reads, all of them: FBL 0.1, with the insert constant of 0.8. */
    public static final String SUPPORTED = "0.1";

    /** The code of the warning for a construct this library does not read. */
    public static final String UNSUPPORTED = "fbl.unsupported-construct";

    /** The code of the warning for a binding that declares a newer FBL than {@link #SUPPORTED}. */
    public static final String NEWER_VERSION = "fbl.newer-version";

    /** The format families this library reads (FBL §4). */
    public static final Set<String> FAMILIES = Set.of("yaml", "json", "xml", "lines", "blocks");

    /** A construct: the version that added it and the section of FBL that defines it. */
    public record Construct(String fbl, String section) {
    }

    private static final Map<String, Construct> PROPERTIES = new LinkedHashMap<>();

    static {
        add("fallback", "0.5", "5.2");
        add("quoted", "0.5", "5.2");
        add("read", "0.5", "5.2");
        add("continuation", "0.7", "5.2");
        add("sections", "0.7", "4.8");
        add("recover", "0.9", "4.9");
        add("match", "0.9", "5.2");
        add("refusals", "0.10", "5.2");
        add("secondary", "0.10", "5.2");
        add("nested", "0.11", "4.9");
        add("unclosed", "0.11", "4.9");
        add("escape", "0.11", "5.2");
        add("gather", "0.11", "5.2");
        add("pad", "0.11", "6.2");
        add("items", "0.12", "5.2");
        add("split", "0.13", "5.2");
        add("or", "0.15", "5.2");
        add("expand", "0.15", "5.2");
        add("prefixes", "0.15", "4.9");
        add("ordinals", "0.15", "4.9");
        add("sequences", "0.15", "5.2");
        add("requote", "0.15", "5.2");
        add("holds", "0.18", "5.2");
        add("layoutPoint", "0.20", "8.3");
        add("stream", "0.22", "4.3");
        add("document", "0.23", "17.2");
        add("newKeys", "0.24", "6.2");
        add("keepStyle", "0.25", "6.3");
        add("listing", "0.26", "10.2");
        add("leadingComments", "0.28", "6.2");
    }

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
        Map<String, String> found = new LinkedHashMap<>();
        walk(binding, pointer, found);
        for (Map.Entry<String, String> use : found.entrySet()) {
            Construct construct = PROPERTIES.get(use.getKey());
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

    private static void walk(JsonValue value, String pointer, Map<String, String> found) {
        int index = 0;
        for (JsonMember member : value.members()) {
            String here = pointer + "/" + (value.isObject() ? FblDocumentLoader.escape(member.name()) : String.valueOf(index++));
            if (value.isObject() && PROPERTIES.containsKey(member.name())) {
                found.putIfAbsent(member.name(), here);
            }
            walk(member.value(), here, found);
        }
    }

    private static void add(String property, String fbl, String section) {
        PROPERTIES.put(property, new Construct(fbl, section));
    }
}
