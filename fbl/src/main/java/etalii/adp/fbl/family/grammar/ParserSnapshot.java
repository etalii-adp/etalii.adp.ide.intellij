package etalii.adp.fbl.family.grammar;

import java.util.List;

import etalii.lark.InteractiveParser;
import etalii.lark.ParserState;
import etalii.lark.Tree;

/**
 * A copy of a parser that a later shift cannot change: a shallow copy whose trees on the value stack are copied one
 * level deep, since a reduction appends to the children of a tree it is handed.
 */
final class ParserSnapshot {

    private ParserSnapshot() {
    }

    static InteractiveParser of(InteractiveParser parser) {
        InteractiveParser copy = parser.copy(false);
        detach(copy.parserState.valueStack);
        return copy;
    }

    static ParserState of(ParserState state) {
        ParserState copy = state.copy(false);
        detach(copy.valueStack);
        return copy;
    }

    private static void detach(List<Object> values) {
        for (int i = 0; i < values.size(); i++) {
            if (values.get(i) instanceof Tree tree) {
                values.set(i, tree.copy());
            }
        }
    }
}
