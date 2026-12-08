package etalii.adp.fbl.document;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;

/**
 * The checks of FBL §14.1 step 6 that need the tool type's attribute types, which the host knows and the library does not:
 * each takes a predicate that, given a rule's type and an attribute's name, says what the tool type declares.
 */
public final class AttributeTypeChecks {

    private AttributeTypeChecks() {
    }

    /**
     * FBL 0.11, 0.12 and 0.13 §14.1 step 6: a slot with {@code split}, {@code gather} or {@code items} stands only on an
     * attribute that {@code many} says is {@code many}. Each refusal is a problem at the slot's {@code split},
     * {@code gather} or {@code items}; none when every such attribute is {@code many}.
     */
    public static List<Problem> checkManyAttributes(FblBinding binding, BiPredicate<String, String> many) {
        List<Problem> problems = new ArrayList<>();
        for (Placed placed : rules(binding)) {
            for (Map.Entry<String, AttributeBinding> attribute : placed.rule().attributes().entrySet()) {
                String name = attribute.getKey();
                GrammarSlot grammar = attribute.getValue().grammar();
                if (grammar == null || many.test(placed.rule().type(), name)) {
                    continue;
                }
                String place = placed.at() + "/attributes/" + FblDocumentLoader.escape(name);
                String type = placed.rule().type();
                if (grammar.split() != null) {
                    problems.add(new Problem(place + "/split", ProblemSeverity.ERROR,
                            "The attribute " + name + " of a " + type + " is single-valued, so the items its split cuts have nothing to hold them (FBL 0.13 14.1)."));
                }
                if (!grammar.gather().isEmpty()) {
                    problems.add(new Problem(place + "/gather", ProblemSeverity.ERROR,
                            "The attribute " + name + " of a " + type + " is single-valued, so the values its gather reads have nothing to hold them (FBL 0.11 14.1)."));
                }
                if (grammar.items() != null) {
                    problems.add(new Problem(place + "/items", ProblemSeverity.ERROR,
                            "The attribute " + name + " of a " + type + " is single-valued, so the structured values its items read have nothing to hold them (FBL 0.12 14.1)."));
                }
            }
        }
        return problems;
    }

    /**
     * FBL 0.18 §14.1 step 6: a slot with {@code holds} stands only on an attribute that {@code flag} says is a single-valued
     * {@code bool}. Each refusal is a problem at the slot's {@code holds}; none when every such attribute is one.
     */
    public static List<Problem> checkFlagAttributes(FblBinding binding, BiPredicate<String, String> flag) {
        List<Problem> problems = new ArrayList<>();
        for (Placed placed : rules(binding)) {
            for (Map.Entry<String, AttributeBinding> attribute : placed.rule().attributes().entrySet()) {
                String name = attribute.getKey();
                GrammarSlot grammar = attribute.getValue().grammar();
                if (grammar == null || grammar.holds() == null || flag.test(placed.rule().type(), name)) {
                    continue;
                }
                problems.add(new Problem(placed.at() + "/attributes/" + FblDocumentLoader.escape(name) + "/holds", ProblemSeverity.ERROR,
                        "The attribute " + name + " of a " + placed.rule().type() + " is no single-valued bool, so the flag its holds reads has nothing to hold it (FBL 0.18 14.1)."));
            }
        }
        return problems;
    }

    private record Placed(Rule rule, String at) {
    }

    private static List<Placed> rules(FblBinding binding) {
        String pointer = "/bindings/" + FblDocumentLoader.escape(binding.name());
        List<Placed> rules = new ArrayList<>();
        for (int i = 0; i < binding.elements().size(); i++) {
            rules.add(new Placed(binding.elements().get(i), pointer + "/elements/" + i));
        }
        for (int i = 0; i < binding.relations().size(); i++) {
            rules.add(new Placed(binding.relations().get(i), pointer + "/relations/" + i));
        }
        return rules;
    }
}
