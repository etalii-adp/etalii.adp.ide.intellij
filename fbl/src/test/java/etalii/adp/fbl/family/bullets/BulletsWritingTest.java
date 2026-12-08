package etalii.adp.fbl.family.bullets;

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
import etalii.adp.fbl.plan.ChangePosition;
import etalii.adp.fbl.plan.ModelChange;
import etalii.adp.fbl.plan.PlanResult;

/** What the conformance fixtures of the bullets family leave unwritten: a retype (FBL 0.7 §6.4) and an insert after the header (§6.2). */
class BulletsWritingTest {

    private static final String BULLETS = """
            { "fbl": "0.7", "bindings": { "t": { "claims": { "extensions": [".md"] }, "body": { "kind": "file", "family": "bullets" }, "reader": "declared",
              "header": { "line": "^<!-- tasks -->$" },
              "sections": [{ "name": "tasks", "heading": "^Tasks$" }],
              "elements": [
                { "name": "mark", "type": "Mark", "line": "^<!-- last: (?<last>\\\\S+) -->$", "attributes": { "last": { "group": "last" } },
                  "insert": { "place": "after-header", "emit": "<!-- last: {last} -->" } },
                { "name": "done", "type": "Done", "within": ["tasks"], "line": "^\\\\[x\\\\] (?<id>\\\\w+): (?<title>.+)$", "id": { "from": { "group": "id" } },
                  "parent": { "rules": ["open", "done"], "slot": "children" },
                  "attributes": { "title": { "group": "title" } }, "insert": { "place": "last-child", "emit": "\\\\[x\\\\] {id}: {title}" }, "remove": {} },
                { "name": "open", "type": "Open", "within": ["tasks"], "line": "^(?<id>\\\\w+): (?<title>.+)$", "id": { "from": { "group": "id" } },
                  "parent": { "rules": ["open", "done"], "slot": "children" },
                  "attributes": { "title": { "group": "title" } }, "insert": { "place": "last-child", "emit": "{id}: {title}" }, "remove": {} }
              ] } } }""";

    private static FblBinding binding(String json) {
        FblDocumentLoader.Loaded loaded = FblDocumentLoader.load(json.getBytes(UTF_8), null);
        assertEquals(List.of(), loaded.problems().stream().filter(p -> p.severity() == ProblemSeverity.ERROR).toList());
        return loaded.document().bindings().get("t");
    }

    private static PlanResult change(String body, FblBinding binding, String fileName, ModelChange change, String[] written) {
        OpenBody open = OpenBody.open(body.getBytes(UTF_8), binding, FblOptions.DEFAULT.withFileName(fileName));
        PlanResult result = open.change(change);
        written[0] = new String(open.bytes(), UTF_8);
        return result;
    }

    private static String edit(String body, ModelChange change) {
        String[] written = new String[1];
        PlanResult result = change(body, binding(BULLETS), "tasks.md", change, written);
        assertInstanceOf(PlanResult.Planned.class, result, result::toString);
        return written[0];
    }

    @Test
    void aRetypeReEmitsTheItemsTextAndKeepsItsMarkerAndNestedItems() {
        String body = "<!-- tasks -->\n\n## Tasks\n\n* a1: Write\n  Some notes\n  * a2: Draft\n";

        assertEquals("<!-- tasks -->\n\n## Tasks\n\n* [x] a1: Written\n  Some notes\n  * a2: Draft\n",
                edit(body, new ModelChange.Retype("a1", "Done", Map.of("title", "Written"))));
    }

    @Test
    void aRetypeWithoutAnIdTakesTheItemsOwn() {
        String body = "<!-- tasks -->\n\n## Tasks\n\n- a1: Write\n";

        assertEquals("<!-- tasks -->\n\n## Tasks\n\n- [x] a1: Write\n", edit(body, new ModelChange.Retype("a1", "Done", Map.of("title", "Write"))));
    }

    @Test
    void anAfterHeaderInsertIsALineRightAfterTheHeader() {
        String body = "<!-- tasks -->\n\n## Tasks\n\n- a1: Write\n";

        assertEquals("<!-- tasks -->\n<!-- last: a1 -->\n\n## Tasks\n\n- a1: Write\n", edit(body, new ModelChange.Add("Mark", null, Map.of("last", "a1"))));
    }

    @Test
    void aMoveOutOfItsParentReIndentsTheItem() {
        String body = "<!-- tasks -->\n\n## Tasks\n\n- a1: Write\n  - a2: Draft\n    More\n- a3: Send\n";

        assertEquals("<!-- tasks -->\n\n## Tasks\n\n- a1: Write\n- a3: Send\n- a2: Draft\n  More\n", edit(body, new ModelChange.Move("a2", null, null)));
        assertEquals("<!-- tasks -->\n\n## Tasks\n\n- a1: Write\n- a2: Draft\n  More\n- a3: Send\n", edit(body, new ModelChange.Move("a2", null, ChangePosition.at(1))));
    }

    @Test
    void aMoveIntoItselfIsRefused() {
        String body = "<!-- tasks -->\n\n## Tasks\n\n- a1: Write\n  - a2: Draft\n";
        String[] written = new String[1];

        PlanResult result = change(body, binding(BULLETS), "tasks.md", new ModelChange.Move("a1", "a2", null), written);

        assertEquals(new PlanResult.Refused("A Open cannot be moved into itself."), result);
        assertEquals(body, written[0]);
    }

    @Test
    void aFamilyThatDoesNotPlaceByPositionRefusesARetypeAndAnAddAtAPosition() {
        FblBinding lines = binding("""
                { "fbl": "0.7", "bindings": { "t": { "claims": { "extensions": [".t"] }, "body": { "kind": "file", "family": "lines" }, "reader": "declared",
                  "elements": [
                    { "name": "a", "type": "A", "line": "^a (?<id>\\\\w+)$", "id": { "from": { "group": "id" } }, "insert": { "place": "end", "emit": "a {id}" }, "remove": {} },
                    { "name": "b", "type": "B", "line": "^b (?<id>\\\\w+)$", "id": { "from": { "group": "id" } }, "insert": { "place": "end", "emit": "b {id}" }, "remove": {} }
                  ] } } }""");
        String body = "a x\na y\n";
        String[] written = new String[1];

        assertEquals(new PlanResult.Refused("This file's binding cannot change an element's type; only a persistence plugin can."),
                change(body, lines, "f.t", new ModelChange.Retype("x", "B", Map.of()), written));
        assertEquals(new PlanResult.Refused("This file's binding cannot add a A at a position; only a persistence plugin can."),
                change(body, lines, "f.t", new ModelChange.Add("A", "z", Map.of(), null, null, ChangePosition.at(0)), written));
        assertEquals(body, written[0]);
    }
}
