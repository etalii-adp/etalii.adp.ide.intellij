package etalii.adp.fbl.family.yaml;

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
import etalii.adp.fbl.plan.ModelChange;
import etalii.adp.fbl.plan.PlanResult;

/** The yaml writing settings of FBL 0.24 to 0.28 (§6.2, §6.3): newKeys, keepStyle, a one-line literal and leadingComments. */
class YamlWritingTest {

    private static FblBinding binding(String text, String insert, String remove, String nameStyle) {
        String json = """
                { "fbl": "0.28", "bindings": { "t": { "claims": { "extensions": [".t"] }, "body": { "kind": "file", "family": "yaml" }, "reader": "declared",
                  %s
                  "elements": [{ "name": "step", "type": "Step", "at": "/steps/*", "id": { "from": { "key": "id" } },
                    %s %s
                    "attributes": { "name": { "key": "name" %s }, "note": { "key": "note" } } }] } } }"""
                .formatted(text, insert, remove, nameStyle);
        FblDocumentLoader.Loaded loaded = FblDocumentLoader.load(json.getBytes(UTF_8), null);
        assertEquals(List.of(), loaded.problems().stream().filter(p -> p.severity() == ProblemSeverity.ERROR).toList());
        return loaded.document().bindings().get("t");
    }

    private static String edit(String body, FblBinding binding, ModelChange change) {
        OpenBody open = OpenBody.open(body.getBytes(UTF_8), binding, FblOptions.DEFAULT.withFileName("map.t"));
        PlanResult result = open.change(change);
        assertInstanceOf(PlanResult.Planned.class, result, () -> result.toString());
        return new String(open.bytes(), UTF_8);
    }

    @Test
    void afterFirstWritesANewKeyRightAfterTheFirstKey() {
        String body = "steps:\n  - id: s1\n    name: Fix\n";
        FblBinding binding = binding("", "\"insert\": { \"newKeys\": \"after-first\" },", "", "");

        assertEquals("steps:\n  - id: s1\n    note: Soon\n    name: Fix\n", edit(body, binding, new ModelChange.Set("s1", Map.of("note", "Soon"))));
    }

    @Test
    void inOrderWritesANewKeyAtItsPlace() {
        String body = "steps:\n  - id: s1\n    name: Fix\n";

        assertEquals("steps:\n  - id: s1\n    name: Fix\n    note: Soon\n", edit(body, binding("", "", "", ""), new ModelChange.Set("s1", Map.of("note", "Soon"))));
    }

    @Test
    void keepStyleFalseWritesAReplacedValueAsANewValue() {
        String body = "steps:\n  - id: s1\n    name: 'Fix'\n";

        assertEquals("steps:\n  - id: s1\n    name: Mend\n", edit(body, binding("\"text\": { \"keepStyle\": false },", "", "", ""), new ModelChange.Set("s1", Map.of("name", "Mend"))));
        assertEquals("steps:\n  - id: s1\n    name: 'Mend'\n", edit(body, binding("", "", "", ""), new ModelChange.Set("s1", Map.of("name", "Mend"))));
    }

    @Test
    void aLiteralStyleWritesAOneLineStringAsALiteralBlock() {
        String body = "steps:\n  - id: s1\n    name: Fix\n";
        FblBinding binding = binding("\"text\": { \"keepStyle\": false },", "", "", ", \"style\": \"literal\"");

        assertEquals("steps:\n  - id: s1\n    name: |-\n      Mend\n", edit(body, binding, new ModelChange.Set("s1", Map.of("name", "Mend"))));
    }

    @Test
    void leadingCommentsKeepLeavesTheCommentsAbove() {
        String body = "steps:\n  # The first group\n  - id: s1\n  - id: s2\n";

        assertEquals("steps:\n  # The first group\n  - id: s2\n",
                edit(body, binding("", "", "\"remove\": { \"leadingComments\": \"keep\" },", ""), new ModelChange.Remove("s1")));
        assertEquals("steps:\n  - id: s2\n", edit(body, binding("", "", "\"remove\": {},", ""), new ModelChange.Remove("s1")));
    }
}
