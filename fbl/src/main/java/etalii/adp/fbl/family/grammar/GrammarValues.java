package etalii.adp.fbl.family.grammar;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import etalii.adp.fbl.rule.SlotRead;
import etalii.adp.fbl.text.Span;

/** What a slot of the grammar family reads besides one node: the family's own node of a {@link SlotRead}, for writing. */
final class GrammarValues {

    private GrammarValues() {
    }

    /** A structured value of a slot with {@code items} (FBL 0.12 §5.2): the node it is read from, and what each item attribute reads. */
    record Record(GrammarNode node, Map<String, SlotRead> values) {

        Record {
            values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
        }
    }

    /** The structured values of a slot with {@code items}, in document order. */
    record Records(List<Record> records) {

        Records {
            records = List.copyOf(records);
        }
    }

    /** One item of a list (FBL 0.13 §4.9): its value, its span, and the node that holds it. */
    record Item(String value, Span span, GrammarNode node) {
    }

    /** A placed value of a list: the node and the span of its value. */
    record Value(GrammarNode node, Span span) {
    }

    /** The items of a list, with the nodes that hold them (FBL 0.11 §5.2, 0.13 §4.9). */
    record Items(List<Value> values, List<Item> items) {

        Items {
            values = List.copyOf(values);
            items = List.copyOf(items);
        }
    }

    /** A flag (FBL 0.18 §4.9): the nodes that hold its text, and the last node the slot reaches, or null. */
    record Flag(List<GrammarNode> holding, GrammarNode last) {

        Flag {
            holding = List.copyOf(holding);
        }
    }
}
