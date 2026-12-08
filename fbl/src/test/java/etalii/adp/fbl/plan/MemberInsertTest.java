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
import etalii.adp.fbl.history.OpenBody;

/**
 * An insert of a member under a captured key in the yaml family (FBL 0.14 §6.2), which the corpus shows only in json:
 * the key the add gives, then the entry's keys one step deeper, after the rule's last member; a key the mapping holds,
 * or none, is refused with the binding's sentences.
 */
class MemberInsertTest {

    private static final String BODY = "lanes:\n  todo:\n    title: To do\n  doing:\n    title: Doing\n";

    private static FblBinding binding() {
        String json = """
                { "fbl": "0.14", "bindings": { "t": { "claims": { "extensions": [".t"] }, "body": { "kind": "file", "family": "yaml" }, "reader": "declared",
                  "text": { "newline": "lf", "indent": 2 }, "elements": [{ "name": "lane", "type": "Lane", "at": "/lanes/{lane}", "id": { "from": { "capture": "lane" } },
                  "attributes": { "key": { "capture": "lane", "readOnly": "" }, "title": { "key": "title" } },
                  "insert": { "place": "after-last", "container": "/lanes", "keys": ["title"],
                    "refusals": { "key": "A lane needs a key.", "duplicate": "A lane with that key is already there." } } }] } } }""";
        FblDocumentLoader.Loaded loaded = FblDocumentLoader.load(json.getBytes(UTF_8), null);
        assertEquals(List.of(), loaded.problems().stream().filter(p -> p.severity() == etalii.adp.fbl.document.ProblemSeverity.ERROR).toList());
        return loaded.document().bindings().get("t");
    }

    private static OpenBody open() {
        return OpenBody.open(BODY.getBytes(UTF_8), binding(), FblOptions.DEFAULT.withFileName("board.t"));
    }

    @Test
    void aMemberIsAddedUnderItsKeyAfterTheLastMember() {
        OpenBody body = open();

        PlanResult result = body.change(new ModelChange.Add("Lane", null, Map.of("key", "done", "title", "Done")));

        assertInstanceOf(PlanResult.Planned.class, result);
        assertEquals(BODY + "  done:\n    title: Done\n", new String(body.bytes(), UTF_8));
    }

    @Test
    void aKeyTheMappingHoldsIsRefusedWithTheBindingsSentence() {
        PlanResult result = open().change(new ModelChange.Add("Lane", null, Map.of("key", "todo", "title", "Again")));

        assertEquals("A lane with that key is already there.", assertInstanceOf(PlanResult.Refused.class, result).reason());
    }

    @Test
    void anAddWithNoKeyIsRefusedWithTheBindingsSentence() {
        PlanResult result = open().change(new ModelChange.Add("Lane", null, Map.of("title", "Nameless")));

        assertEquals("A lane needs a key.", assertInstanceOf(PlanResult.Refused.class, result).reason());
    }
}
