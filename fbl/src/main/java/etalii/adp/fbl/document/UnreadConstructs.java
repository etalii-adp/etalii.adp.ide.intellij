package etalii.adp.fbl.document;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.stream.Collectors;

import etalii.adp.fbl.family.json.JsonMember;
import etalii.adp.fbl.family.json.JsonValue;

/**
 * The constructs of the grammar family that this library does not read yet (FBL 0.17 §15.1): each is named in a
 * warning, and the text it governs is kept byte for byte. Of the body, they make the file read-only; of a rule, its
 * entries cannot be changed.
 */
final class UnreadConstructs {

    private UnreadConstructs() {
    }

    /** The body's constructs this library does not read: the reason the file is read-only, or null when there are none. */
    static String inBody(JsonValue body, String pointer, List<Problem> problems) {
        List<String> found = new ArrayList<>();
        for (String name : List.of("prefixes", "ordinals", "order")) {
            JsonValue value = body.get(name);
            if (value == null || (name.equals("order") && value.isString() && value.text().equals("document"))) {
                continue;
            }
            found.add(name);
            problems.add(warning(pointer + "/" + FblDocumentLoader.escape(name), "body." + name, "0.15", "so this file is read-only"));
        }
        return found.isEmpty() ? null
                : "This file is read-only: this library does not read the body's " + names(found) + " (FBL 0.15), so it cannot tell which text "
                        + (found.size() == 1 ? "that governs" : "they govern") + " (FBL 0.17 §15.1).";
    }

    /** The rule's constructs this library does not read: the reason none of its entries can be changed, or null when there are none. */
    static String inRule(JsonValue rule, String type, String pointer, List<Problem> problems) {
        List<Construct> found = new ArrayList<>();
        walk(rule, null, pointer, found);
        if (found.isEmpty()) {
            return null;
        }
        for (Construct construct : found) {
            problems.add(warning(construct.pointer(), construct.name(), construct.version(), "so no " + type + " is changed in this file"));
        }
        return "No " + type + " can be changed in this file: this library does not read its "
                + names(new ArrayList<>(found.stream().map(Construct::name).collect(Collectors.toCollection(LinkedHashSet::new)))) + " (FBL 0.17 §15.1).";
    }

    /**
     * The refusals of FBL 0.15 and 0.16 §14.1 that need no reading of the constructs they concern: a slot's {@code expand}
     * without the body's {@code prefixes}, an {@code ordinal} the body's {@code ordinals} do not name, a key of
     * {@code insert.continues.same} the rule does not bind, and a remove's {@code whole} without {@code parts}.
     */
    static void refusals(JsonValue binding, JsonValue body, String pointer, List<Problem> problems) {
        boolean prefixes = body.get("prefixes") != null;
        JsonValue ordinals = body.get("ordinals");
        for (String kind : List.of("elements", "relations")) {
            JsonValue rules = binding.get(kind);
            if (rules == null || !rules.isArray()) {
                continue;
            }
            int index = 0;
            for (JsonMember member : rules.members()) {
                String at = pointer + "/" + kind + "/" + index++;
                JsonValue rule = member.value();
                if (!rule.isObject()) {
                    continue;
                }
                JsonValue attributes = rule.get("attributes");
                if (attributes != null && attributes.isObject()) {
                    for (JsonMember attribute : attributes.members()) {
                        String place = at + "/attributes/" + FblDocumentLoader.escape(attribute.name());
                        JsonValue slot = attribute.value();
                        if (!slot.isObject()) {
                            continue;
                        }
                        if (slot.isTrue("expand") && !prefixes) {
                            problems.add(new Problem(place + "/expand", ProblemSeverity.ERROR, "A slot with expand reads through the body's prefixes, and this body has none (FBL 0.15 14.1)."));
                        }
                        String ordinal = slot.string("ordinal");
                        if (ordinal != null && (ordinals == null || !ordinals.isObject() || ordinals.get(ordinal) == null)) {
                            problems.add(new Problem(place + "/ordinal", ProblemSeverity.ERROR, "The ordinal '" + ordinal + "' is none of the body's ordinals (FBL 0.15 14.1)."));
                        }
                    }
                }
                JsonValue insert = rule.get("insert");
                JsonValue continues = insert != null && insert.isObject() ? insert.get("continues") : null;
                JsonValue same = continues != null && continues.isObject() ? continues.get("same") : null;
                if (same != null && same.isObject()) {
                    for (JsonMember key : same.members()) {
                        if (attributes == null || !attributes.isObject() || attributes.get(key.name()) == null) {
                            problems.add(new Problem(at + "/insert/continues/same/" + FblDocumentLoader.escape(key.name()), ProblemSeverity.ERROR,
                                    "'" + key.name() + "' is no attribute the rule binds, so continues cannot compare it (FBL 0.16 14.1)."));
                        }
                    }
                }
                JsonValue remove = rule.get("remove");
                if (remove != null && remove.isObject() && remove.get("whole") != null && remove.get("parts") == null) {
                    problems.add(new Problem(at + "/remove/whole", ProblemSeverity.ERROR, "A remove's whole stands only beside parts (FBL 0.16 14.1)."));
                }
            }
        }
    }

    private static void walk(JsonValue json, String parent, String pointer, List<Construct> found) {
        if (json.isArray()) {
            int index = 0;
            for (JsonMember item : json.members()) {
                walk(item.value(), parent, pointer + "/" + index++, found);
            }
            return;
        }
        if (!json.isObject()) {
            return;
        }
        boolean slot = json.get("node") != null;
        for (JsonMember property : json.members()) {
            String name = property.name();
            String at = pointer + "/" + FblDocumentLoader.escape(name);
            Construct construct = null;
            if ("insert".equals(parent) && name.equals("continues")) {
                construct = new Construct("insert.continues", at, "0.16");
            } else if ("remove".equals(parent) && (name.equals("parts") || name.equals("whole"))) {
                construct = new Construct("remove." + name, at, "0.16");
            } else if ("escape".equals(parent) && (name.equals("sequences") || name.equals("unicode") || name.equals("writes"))) {
                construct = new Construct("escape." + name, at, "0.15");
            } else if (slot && (name.equals("expand") || name.equals("ordinal") || name.equals("name"))) {
                construct = new Construct(name, at, "0.15");
            }
            if (construct != null) {
                found.add(construct);
            } else {
                walk(property.value(), name, at, found);
            }
        }
    }

    private record Construct(String name, String pointer, String version) {
    }

    private static Problem warning(String pointer, String construct, String version, String consequence) {
        return new Problem(pointer, ProblemSeverity.WARNING, "This library does not read '" + construct + "' (FBL " + version + "); the text it governs is kept byte for byte, "
                + consequence + " (FBL 0.17 §15.1).", Constructs.UNSUPPORTED);
    }

    private static String names(List<String> names) {
        return names.stream().map(name -> "'" + name + "'").collect(Collectors.joining(" and "));
    }
}
