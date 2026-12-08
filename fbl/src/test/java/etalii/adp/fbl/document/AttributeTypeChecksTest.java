package etalii.adp.fbl.document;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import etalii.adp.fbl.support.CausalLoopTypes;
import etalii.adp.fbl.support.Corpus;

/**
 * The checks of a grammar binding against its tool type's attribute types (FBL 0.11 to 0.18 section 14.1, step 6): a
 * slot that splits, gathers or holds items needs a many attribute, and one that holds a flag needs a flag attribute.
 * The binding itself loads; only the host, which knows the types, refuses it.
 */
class AttributeTypeChecksTest {

    private static FblBinding binding(String refused) {
        FblDocumentLoader.Loaded loaded = FblDocumentLoader.load(Corpus.conformance().resolve("refused").resolve(refused));
        assertFalse(loaded.problems().stream().anyMatch(p -> p.severity() == ProblemSeverity.ERROR), loaded.problems().toString());
        return loaded.document().bindings().values().iterator().next();
    }

    @Test
    void anItemsSlotIsAcceptedWhenItsAttributeIsMany() {
        assertEquals(List.of(), AttributeTypeChecks.checkManyAttributes(binding("items-not-many.fbl"), (type, attribute) -> true));
    }

    @Test
    void anItemsSlotIsRefusedWhenItsAttributeIsSingleValued() {
        List<Problem> problems = AttributeTypeChecks.checkManyAttributes(binding("items-not-many.fbl"), CausalLoopTypes::many);

        assertTrue(problems.stream().anyMatch(p -> p.severity() == ProblemSeverity.ERROR && p.pointer().endsWith("/items")), problems.toString());
    }

    @Test
    void aHoldsSlotIsAcceptedWhenItsAttributeIsAFlagAndRefusedOtherwise() {
        FblBinding binding = binding("holds-not-bool.fbl");

        assertEquals(List.of(), AttributeTypeChecks.checkFlagAttributes(binding, (type, attribute) -> true));
        assertTrue(AttributeTypeChecks.checkFlagAttributes(binding, CausalLoopTypes::flag).stream().anyMatch(p -> p.pointer().endsWith("/holds")));
    }
}
