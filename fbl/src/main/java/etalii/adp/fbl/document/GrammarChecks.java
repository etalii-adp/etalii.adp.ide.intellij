package etalii.adp.fbl.document;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.time.Duration;
import java.util.regex.PatternSyntaxException;

import etalii.adp.fbl.expression.BoundedRegex;
import etalii.adp.fbl.expression.RegexSubset;
import etalii.adp.fbl.family.grammar.GrammarBuild;
import etalii.adp.fbl.family.grammar.GrammarSelector;

/**
 * The load-time checks of the grammar family (FBL 0.9 §4.9, §14.1): what stands only in it, what it does not admit, and
 * the selectors its rules and slots use, against the names of the grammar once it is built.
 */
final class GrammarChecks {

    private GrammarChecks() {
    }

    static void check(FblBinding binding, String pointer, List<Problem> problems) {
        boolean family = binding.body().family() == Family.GRAMMAR;
        if (binding.body().grammar() != null && !family) {
            problems.add(error(pointer + "/body/grammar", "A grammar is given only on a body of the grammar family (FBL 0.9 4.9)."));
        }
        if (family && binding.body().grammar() == null) {
            problems.add(error(pointer + "/body", "A body of the grammar family carries its grammar (FBL 0.9 4.9)."));
        }
        for (int i = 0; i < binding.blocks().size(); i++) {
            BlockRule block = binding.blocks().get(i);
            String at = pointer + "/blocks/" + i;
            if (family && (block.at() == null || !block.line().isEmpty())) {
                problems.add(error(at, "A block rule of the grammar family has 'at' and no 'line' (FBL 0.11 4.9)."));
            }
            if (!family && (block.at() != null || block.viewSlot() != null || block.insert() != null)) {
                problems.add(error(at, "A block rule's 'at', a view slot and an insert stand only in the grammar family (FBL 0.11 4.9)."));
            }
            if (block.viewSlot() != null && block.viewSlot().node() == null && block.viewSlot().value() == null) {
                problems.add(error(at + "/view", "A block's view is a {node} or a {value} slot (FBL 0.11 4.9)."));
            }
            if (block.viewSlot() != null && block.viewSlot().grammar() != null && block.viewSlot().grammar().match() != null) {
                checkMatch(block.viewSlot().grammar().match(), at + "/view/match", problems);
            }
            if (block.insert() != null && block.insert().emit() == null) {
                problems.add(error(at + "/insert/emit", "A block's insert writes its entry from an emit (FBL 0.11 4.9)."));
            }
        }
        for (Placed<Rule> placed : rules(binding, pointer)) {
            Rule rule = placed.item();
            String at = placed.at();
            if (family && (rule.at() == null || rule.line() != null)) {
                problems.add(error(at, "A rule of the grammar family has 'at' and no 'line' (FBL 0.9 4.9)."));
            }
            if (family && rule.selectedView() && binding.blocks().stream().noneMatch(block -> block.viewSlot() != null || block.view() != null)) {
                problems.add(error(at + "/selectedView", "The rule reads for the selected view only, and no block rule of the binding gives a view, so it could never read anything (FBL 0.11 4.9, 9.3)."));
            }
            if (!family && rule.insert() != null && rule.insert().continues() != null) {
                problems.add(error(at + "/insert/continues", "An insert's continues stands only in a binding of the grammar family (FBL 0.16 14.1)."));
            }
            if (!family && rule.remove() != null && (!rule.remove().parts().isEmpty() || rule.remove().whole() != null)) {
                problems.add(error(at + "/remove/parts", "A remove's parts and whole stand only in a binding of the grammar family (FBL 0.16 14.1)."));
            }
            if (!family && (rule.selectedView() || rule.opensWith() != null)) {
                problems.add(error(at, "A rule's selectedView, and an opens with its open and close, stand only in the grammar family (FBL 0.11 4.9)."));
            }
            for (Placed<Slot> slot : slots(rule, at)) {
                String place = slot.at();
                String kind = unadmitted(slot.item());
                if (family && kind != null) {
                    problems.add(error(place, "A {" + kind + "} slot is not admitted in the grammar family (FBL 0.9 4.9)."));
                }
                if (!family && slot.item().node() != null) {
                    problems.add(error(place + "/node", "A {node} slot is admitted only in the grammar family (FBL 0.9 4.9)."));
                }
                GrammarSlot grammar = slot.item().grammar();
                if (grammar != null && grammar.match() != null) {
                    checkMatch(grammar.match(), place + "/match", problems);
                }
                checkParts(rule, slot.item(), family, place, problems);
            }
        }
    }

    private static void checkParts(Rule rule, Slot slot, boolean family, String place, List<Problem> problems) {
        GrammarSlot grammar = slot.grammar() == null ? new GrammarSlot(null, null, null, null, null, null, null, null, null) : slot.grammar();
        boolean node = family && slot.node() != null;
        if (grammar.split() != null) {
            String split = grammar.split();
            if (!node) {
                problems.add(error(place + "/split", "A split stands only on a {node} slot of the grammar family (FBL 0.13 14.1)."));
            } else if (grammar.escape() != null && (split.indexOf(grammar.escape().with()) >= 0 || split.indexOf(grammar.escape().quote()) >= 0)) {
                problems.add(error(place + "/split", "The split '" + split
                        + "' holds a character of the slot's escape, so cutting before its escapes are resolved would give other items (FBL 0.13 4.9)."));
            }
        }
        if (grammar.escape() != null && !node) {
            problems.add(error(place + "/escape", "An escape stands only on a {node} slot of the grammar family (FBL 0.11 14.1)."));
        }
        if (grammar.separator() != null && !node) {
            problems.add(error(place + "/separator", "A separator stands only on a {node} slot of the grammar family (FBL 0.12 14.1)."));
        }
        if (grammar.items() != null && (!node || grammar.items().isEmpty() || grammar.items().values().stream().anyMatch(item -> item.node() == null))) {
            problems.add(error(place + "/items",
                    "Items stand only on a {node} slot of the grammar family, and map each item attribute to a {node} slot (FBL 0.12 5.2, 14.1)."));
        }
        if (!grammar.gather().isEmpty()) {
            if (!node || grammar.gather().stream().anyMatch(gathered -> gathered.node() == null)) {
                problems.add(error(place + "/gather", "A gather stands only on a {node} slot of the grammar family, and gathers {node} slots (FBL 0.11 14.1)."));
            } else if (slot instanceof AttributeBinding attribute && attribute.readOnly() == null && rule.readOnly() == null) {
                problems.add(error(place + "/gather", "A gathered attribute is read-only, since it is never written (FBL 0.11 3.3, 14.1)."));
            }
        }
        if (slot instanceof AttributeBinding flag && grammar.holds() != null) {
            checkFlag(rule, flag, grammar, node, place, problems);
        }
        if (!(slot instanceof AttributeBinding attribute) || attribute.create() == null || attribute.create().after() == null) {
            return;
        }
        if (!family) {
            problems.add(error(place + "/create/after", "A create's after stands only in the grammar family (FBL 0.11 14.1)."));
        }
        for (String name : attribute.create().after()) {
            if (rule.attribute(name) == null || rule.attribute(name) == slot) {
                problems.add(error(place + "/create/after", "A create's after names '" + name + "', which is no other attribute of the rule (FBL 0.11 14.1)."));
            }
        }
    }

    private static void checkFlag(Rule rule, AttributeBinding flag, GrammarSlot grammar, boolean node, String place, List<Problem> problems) {
        if (!node) {
            problems.add(error(place + "/holds", "A holds stands only on a {node} slot of the grammar family (FBL 0.18 14.1)."));
        }
        if (grammar.items() != null || grammar.split() != null || flag.map() != null || flag.defaultValue() != null || !grammar.or().isEmpty()
                || !grammar.gather().isEmpty() || flag.override() != null || flag.secondary() != null) {
            problems.add(error(place + "/holds",
                    "A flag reads a bool from the nodes that hold its text, so it takes no items, split, map, default, or, gather, override or secondary (FBL 0.18 14.1)."));
        }
        if (flag.readOnly() == null && rule.readOnly() == null && flag.create() == null) {
            problems.add(error(place + "/holds", "A writable flag needs a create to write its node (FBL 0.18 14.1)."));
        }
        if (flag.create() != null && flag.create().pad()) {
            problems.add(error(place + "/create/pad", "A flag is never padded (FBL 0.18 14.1)."));
        }
    }

    /** The selectors of the binding's rules, blocks and slots, against the names of its built grammar (FBL 0.9 §4.9). */
    static void checkSelectors(FblBinding binding, GrammarBuild grammar, String pointer, List<Problem> problems) {
        for (int i = 0; i < binding.blocks().size(); i++) {
            BlockRule block = binding.blocks().get(i);
            String at = pointer + "/blocks/" + i;
            if (block.at() != null) {
                checkSelector(block.at(), false, grammar.names(), at + "/at", problems);
            }
            if (block.viewSlot() != null && block.viewSlot().node() != null) {
                checkSelector(block.viewSlot().node(), true, grammar.names(), at + "/view/node", problems);
            }
            if (block.insert() != null && block.insert().container() != null) {
                checkSelector(block.insert().container(), false, grammar.names(), at + "/insert/container", problems);
            }
        }
        for (Placed<Rule> placed : rules(binding, pointer)) {
            Rule rule = placed.item();
            if (rule.at() != null) {
                checkSelector(rule.at(), false, grammar.names(), placed.at() + "/at", problems);
            }
            for (Placed<Slot> slot : slots(rule, placed.at())) {
                if (slot.item().node() != null) {
                    checkSelector(slot.item().node(), true, grammar.names(), slot.at() + "/node", problems);
                }
            }
        }
    }

    private static void checkSelector(String selector, boolean slot, Set<String> names, String pointer, List<Problem> problems) {
        List<GrammarSelector.Segment> segments = GrammarSelector.parse(selector, slot);
        if (segments == null) {
            String dot = slot ? ", '..' and '+' (FBL 0.15) in a relative selector, or '.' alone" : "";
            problems.add(error(pointer, "'" + selector + "' is not a selector of the grammar family: names, '*', '**' and name[path='v']" + dot + " (FBL 0.9 4.9)."));
            return;
        }
        for (String name : GrammarSelector.unknownNames(segments, names)) {
            problems.add(error(pointer, "The selector '" + selector + "' names '" + name + "', which is no rule, alias or terminal of the grammar (FBL 0.9 4.9)."));
        }
    }

    private static void checkMatch(String match, String pointer, List<Problem> problems) {
        // FBL 0.15 §5.2 writes a string's value as (?s:.*?), a dot that reaches across lines, though §2 admits no inline
        // flag: the one group of that form is read, every other inline flag still refused (etalii.adp spec 108, deviation).
        String problem = RegexSubset.check(match.replace("(?s:", "(?:"));
        if (problem != null) {
            problems.add(error(pointer, problem));
            return;
        }
        boolean named;
        try {
            named = new BoundedRegex(match, false, Duration.ofSeconds(1)).groupNames().contains("value");
        } catch (PatternSyntaxException e) {
            named = false;
        }
        if (!named) {
            problems.add(error(pointer, "A slot's match has the named group 'value' (FBL 0.9 5.2)."));
        }
    }

    private static String unadmitted(Slot slot) {
        return slot.key() != null ? "key"
                : slot.xmlAttribute() != null ? "attribute"
                : slot.text() ? "text"
                : slot.group() != null ? "group"
                : slot.continuation() ? "continuation"
                : slot.capture() != null ? "capture" : null;
    }

    private record Placed<T>(T item, String at) {
    }

    private static List<Placed<Rule>> rules(FblBinding binding, String pointer) {
        List<Placed<Rule>> rules = new ArrayList<>();
        for (int i = 0; i < binding.elements().size(); i++) {
            rules.add(new Placed<>(binding.elements().get(i), pointer + "/elements/" + i));
        }
        for (int i = 0; i < binding.relations().size(); i++) {
            rules.add(new Placed<>(binding.relations().get(i), pointer + "/relations/" + i));
        }
        return rules;
    }

    private static List<Placed<Slot>> slots(Rule rule, String at) {
        List<Placed<Slot>> slots = new ArrayList<>();
        if (rule.id() != null && rule.id().from() != null) {
            slots.add(new Placed<>(rule.id().from(), at + "/id/from"));
        }
        for (Map.Entry<String, AttributeBinding> entry : rule.attributes().entrySet()) {
            AttributeBinding attribute = entry.getValue();
            String a = at + "/attributes/" + FblDocumentLoader.escape(entry.getKey());
            slots.add(new Placed<>(attribute, a));
            if (attribute.override() != null) {
                slots.add(new Placed<>(attribute.override(), a + "/override"));
            }
            if (attribute.secondary() != null) {
                slots.add(new Placed<>(attribute.secondary(), a + "/secondary"));
            }
            GrammarSlot grammar = attribute.grammar();
            if (grammar != null) {
                for (int i = 0; i < grammar.gather().size(); i++) {
                    slots.add(new Placed<>(grammar.gather().get(i), a + "/gather/" + i));
                }
                for (int i = 0; i < grammar.or().size(); i++) {
                    slots.add(new Placed<>(grammar.or().get(i), a + "/or/" + i));
                }
                if (grammar.items() != null) {
                    for (Map.Entry<String, Slot> item : grammar.items().entrySet()) {
                        slots.add(new Placed<>(item.getValue(), a + "/items/" + FblDocumentLoader.escape(item.getKey())));
                    }
                }
            }
        }
        if (rule.source() != null) {
            slots.add(new Placed<>(rule.source(), at + "/source"));
        }
        if (rule.target() != null) {
            slots.add(new Placed<>(rule.target(), at + "/target"));
        }
        return slots;
    }

    private static Problem error(String pointer, String message) {
        return new Problem(pointer, ProblemSeverity.ERROR, message);
    }
}
