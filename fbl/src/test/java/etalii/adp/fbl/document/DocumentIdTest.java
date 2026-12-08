package etalii.adp.fbl.document;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import etalii.adp.fbl.FblElement;
import etalii.adp.fbl.FblModel;
import etalii.adp.fbl.history.OpenBody;
import etalii.adp.fbl.plan.ModelChange;
import etalii.adp.fbl.plan.PlanResult;

/**
 * The document id a body holds (FBL 0.23 §17.2): read from the root key {@code document.id} names, and written there by
 * the change {@code SetDocumentId}, after a schema marker or replacing the value it had.
 */
class DocumentIdTest {

    private static FblBinding binding(String version, String documentId) {
        String json = "{ \"fbl\": \"" + version + "\", \"bindings\": { \"t\": { \"claims\": { \"extensions\": [\".t\"] }, \"body\": { \"kind\": \"file\", \"family\": \"yaml\" },"
                + " \"reader\": \"declared\", " + documentId
                + " \"elements\": [ { \"name\": \"item\", \"type\": \"Item\", \"at\": \"/items/*\", \"id\": { \"from\": { \"key\": \"id\" } }, \"attributes\": { \"label\": { \"key\": \"label\" } },"
                + " \"insert\": { \"container\": \"/items\", \"keys\": [\"id\", \"label\"] } } ] } } }";
        FblDocumentLoader.Loaded loaded = FblDocumentLoader.load(json.getBytes(UTF_8), null);
        assertFalse(loaded.problems().stream().anyMatch(p -> p.severity() == ProblemSeverity.ERROR), loaded.problems().toString());
        return loaded.document().bindings().get("t");
    }

    private static FblBinding binding() {
        return binding("0.23", "\"document\": { \"id\": { \"key\": \"id\" } },");
    }

    private static OpenBody open(String text, FblBinding binding) {
        return OpenBody.open(text.getBytes(UTF_8), binding);
    }

    @Test
    void isReadFromTheRootKeyTheBindingNamesAndIsNoElement() {
        FblModel model = open("plan: 1\nid: k3f9x2ma\nitems:\n  - id: a\n    label: A\n", binding()).model();

        assertEquals("k3f9x2ma", model.documentId());
        assertEquals(List.of("a"), model.elements().stream().map(FblElement::id).toList());
        assertEquals(List.of(), model.findings());
    }

    @Test
    void isNoneWhenTheBodyHoldsNoneOrTheBindingNamesNoSlot() {
        assertNull(open("items:\n  - id: a\n", binding()).model().documentId());
        assertNull(open("id: k3f9x2ma\nitems: []\n", binding("0.22", "")).model().documentId());
    }

    @Test
    void isWrittenAfterASchemaMarkerWithTheBodyLineEndingsAndUndone() {
        String text = "plan: 1\r\nitems:\r\n  - id: a\r\n    label: A\r\n";
        OpenBody body = open(text, binding());

        assertInstanceOf(PlanResult.Planned.class, body.change(new ModelChange.SetDocumentId("p0q7e2zd")));
        assertEquals("plan: 1\r\nid: p0q7e2zd\r\nitems:\r\n  - id: a\r\n    label: A\r\n", new String(body.bytes(), UTF_8));
        assertEquals("p0q7e2zd", body.model().documentId());
        body.undo(null);
        assertEquals(text, new String(body.bytes(), UTF_8));
    }

    @Test
    void isWrittenBeforeTheFirstKeyWhenThatHoldsNoScalarAndReplacesOneAlreadyThere() {
        OpenBody before = open("items:\n  - id: a\n", binding());
        before.change(new ModelChange.SetDocumentId("p0q7e2zd"));
        assertEquals("id: p0q7e2zd\nitems:\n  - id: a\n", new String(before.bytes(), UTF_8));

        OpenBody replaced = open("plan: 1\nid: old\nitems: []\n", binding());
        replaced.change(new ModelChange.SetDocumentId("p0q7e2zd"));
        assertEquals("plan: 1\nid: p0q7e2zd\nitems: []\n", new String(replaced.bytes(), UTF_8));
    }

    @Test
    void isRefusedWithoutASlotOrEmpty() {
        PlanResult noSlot = open("items: []\n", binding("0.22", "")).change(new ModelChange.SetDocumentId("x"));
        assertEquals("This file keeps no document id.", assertInstanceOf(PlanResult.Refused.class, noSlot).reason());
        PlanResult empty = open("items: []\n", binding()).change(new ModelChange.SetDocumentId(""));
        assertEquals("A document id is not empty.", assertInstanceOf(PlanResult.Refused.class, empty).reason());
    }

    @Test
    void anElementReadsItsIdAsWritten() {
        FblModel model = open("items:\n  - id: a\n    label: A\n", binding()).model();

        assertTrue(model.elements().stream().allMatch(e -> "a".equals(e.writtenId())));
    }
}
