package etalii.adp.fbl.plan;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import etalii.adp.fbl.FblOptions;
import etalii.adp.fbl.document.FblBinding;
import etalii.adp.fbl.document.FblDocumentLoader;
import etalii.adp.fbl.document.ProblemSeverity;
import etalii.adp.fbl.history.OpenBody;

/**
 * The changes of one transaction planned as one edit (FBL §6.4): planned against the body before the edit, a relation
 * naming as its ends the elements the transaction's earlier adds give, undone as one step; and refused as a whole.
 */
class TransactionTest {

    private static final String BODY = "nodes:\n  - id: a\nflows:\n  - from: a\n    to: a\n";

    private static FblBinding binding() {
        String json = """
                { "fbl": "0.10", "bindings": { "t": { "claims": { "extensions": [".t"] }, "body": { "kind": "file", "family": "yaml" }, "reader": "declared",
                  "text": { "newline": "lf", "indent": 2 }, "elements": [
                    { "name": "node", "type": "Node", "at": "/nodes/*", "id": { "from": { "key": "id" } },
                      "insert": { "place": "after-last", "container": "/nodes", "keys": ["id"] }, "remove": {} }],
                  "relations": [
                    { "name": "flow", "type": "Flow", "at": "/flows/*", "source": { "key": "from" }, "target": { "key": "to" },
                      "insert": { "place": "after-last", "container": "/flows", "keys": ["from", "to"] }, "remove": {} }] } } }""";
        FblDocumentLoader.Loaded loaded = FblDocumentLoader.load(json.getBytes(UTF_8), null);
        assertEquals(List.of(), loaded.problems().stream().filter(p -> p.severity() == ProblemSeverity.ERROR).toList());
        return loaded.document().bindings().get("t");
    }

    private static OpenBody open() {
        return OpenBody.open(BODY.getBytes(UTF_8), binding(), FblOptions.DEFAULT.withFileName("map.t"));
    }

    @Test
    void aRelationMayNameTheElementsTheTransactionAdds() {
        OpenBody body = open();

        PlanResult result = body.changeAll(List.of(
                new ModelChange.Add("Node", "b", Map.of()),
                new ModelChange.Add("Node", "c", Map.of()),
                new ModelChange.Add("Flow", null, Map.of("source", "b", "target", "c"))));

        assertInstanceOf(PlanResult.Planned.class, result, result::toString);
        assertEquals("nodes:\n  - id: a\n  - id: b\n  - id: c\nflows:\n  - from: a\n    to: a\n  - from: b\n    to: c\n", new String(body.bytes(), UTF_8));
        body.undo();
        assertEquals(BODY, new String(body.bytes(), UTF_8));
    }

    @Test
    void oneChangeThatCannotBePlannedRefusesTheWholeTransaction() {
        OpenBody body = open();

        PlanResult result = body.changeAll(List.of(
                new ModelChange.Add("Node", "b", Map.of()),
                new ModelChange.Add("Flow", null, Map.of("source", "b", "target", "nowhere"))));

        assertInstanceOf(PlanResult.Refused.class, result);
        assertEquals(BODY, new String(body.bytes(), UTF_8));
    }
}
