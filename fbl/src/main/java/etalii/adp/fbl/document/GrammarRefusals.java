package etalii.adp.fbl.document;

import java.util.List;

import etalii.adp.fbl.family.json.JsonMember;
import etalii.adp.fbl.family.json.JsonValue;

/** The refusals of the grammar family's constructs of FBL 0.15 and 0.16 (§14.1) that need no reading of them. */
final class GrammarRefusals {

    private GrammarRefusals() {
    }

    /**
     * The refusals of FBL 0.15 and 0.16 §14.1 that need no reading of the constructs they concern: a slot's {@code expand}
     * without the body's {@code prefixes}, an {@code ordinal} the body's {@code ordinals} do not name, a key of
     * {@code insert.continues.same} the rule does not bind, and a remove's {@code whole} without {@code parts}.
     */
    static void check(JsonValue binding, JsonValue body, String pointer, List<Problem> problems) {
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
                        if (slot.get("expand") != null && slot.get("expand").kind() != JsonValue.Kind.FALSE && !prefixes) {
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
}
