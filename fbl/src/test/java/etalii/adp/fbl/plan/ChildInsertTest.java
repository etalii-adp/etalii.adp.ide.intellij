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
 * An add writing an attribute bound under {@code child} into the new entry's mapping (FBL 0.10 §6.2) in the json
 * family, which the corpus shows only in yaml: the level as an object of its members, after the entry's other keys.
 */
class ChildInsertTest {

    private static final String BODY = "{\n  \"libraries\": [\n    { \"notebook\": { \"path\": \"a\" } }\n  ]\n}\n";

    private static FblBinding binding() {
        String json = """
                { "fbl": "0.10", "bindings": { "t": { "claims": { "extensions": [".t"] }, "body": { "kind": "file", "family": "json" }, "reader": "declared",
                  "text": { "newline": "lf", "indent": 2 }, "elements": [{ "name": "library", "type": "Library", "at": "/libraries/*",
                  "attributes": { "path": { "key": "path", "child": "notebook" } },
                  "insert": { "place": "after-last", "container": "/libraries" } }] } } }""";
        FblDocumentLoader.Loaded loaded = FblDocumentLoader.load(json.getBytes(UTF_8), null);
        assertEquals(List.of(), loaded.problems().stream().filter(p -> p.severity() == ProblemSeverity.ERROR).toList());
        return loaded.document().bindings().get("t");
    }

    @Test
    void theChildLevelIsWrittenAsAnObjectOfItsMembers() {
        OpenBody body = OpenBody.open(BODY.getBytes(UTF_8), binding(), FblOptions.DEFAULT.withFileName("pipeline.t"));

        PlanResult result = body.change(new ModelChange.Add("Library", null, Map.of("path", "b")));

        assertInstanceOf(PlanResult.Planned.class, result);
        assertEquals("{\n  \"libraries\": [\n    { \"notebook\": { \"path\": \"a\" } },\n    { \"notebook\": { \"path\": \"b\" } }\n  ]\n}\n", new String(body.bytes(), UTF_8));
    }
}
