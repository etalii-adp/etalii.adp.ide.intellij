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

/** A key slot of an entry written as a flow mapping reads its member, read-only (FBL 0.28 §4.3). */
class FlowMappingMemberTest {

    private static final String BODY = "steps:\n  - { id: s1, name: Fix }\n";

    private static FblBinding binding() {
        String json = """
                { "fbl": "0.28", "bindings": { "t": { "claims": { "extensions": [".t"] }, "body": { "kind": "file", "family": "yaml" }, "reader": "declared",
                  "elements": [{ "name": "step", "type": "Step", "at": "/steps/*", "id": { "from": { "key": "id" } },
                    "attributes": { "name": { "key": "name" } } }] } } }""";
        FblDocumentLoader.Loaded loaded = FblDocumentLoader.load(json.getBytes(UTF_8), null);
        assertEquals(List.of(), loaded.problems().stream().filter(p -> p.severity() == ProblemSeverity.ERROR).toList());
        return loaded.document().bindings().get("t");
    }

    @Test
    void theMemberIsReadAndASetOfItIsRefused() {
        OpenBody body = OpenBody.open(BODY.getBytes(UTF_8), binding(), FblOptions.DEFAULT.withFileName("map.t"));

        assertEquals("Fix", body.model().find("s1").attributes().get("name"));
        PlanResult result = body.change(new ModelChange.Set("s1", Map.of("name", "Mend")));

        PlanResult.Refused refused = assertInstanceOf(PlanResult.Refused.class, result);
        assertEquals("The value stands in a flow mapping, which is written only as a whole, so it is read-only here.", refused.reason());
        assertEquals(BODY, new String(body.bytes(), UTF_8));
    }
}
