package etalii.adp.fbl.document;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import etalii.adp.fbl.FblOptions;
import etalii.adp.fbl.family.json.JsonParser;
import etalii.adp.fbl.family.json.JsonSyntaxException;
import etalii.adp.fbl.history.OpenBody;
import etalii.adp.fbl.plan.ModelChange;
import etalii.adp.fbl.plan.PlanResult;
import etalii.adp.fbl.support.Corpus;

/**
 * A binding that uses what this library does not read loads with one {@code fbl.unsupported-construct} warning naming
 * it, and the text it governs is kept (etalii.adp spec 108 FR-016, contracts/version-and-degradation.md; FBL 2.7 and
 * 15.1): a family the library lacks opens its body unread and never written, and a property of a newer FBL is ignored
 * while the rest of the binding reads and edits as before.
 */
class UnsupportedConstructTest {

    private static final String NEWER_FAMILY = """
            { "fbl": "0.29", "bindings": { "t": { "claims": { "extensions": [".t"] }, "body": { "kind": "file", "family": "toml" }, "reader": "declared",
              "elements": [{ "name": "step", "type": "Step", "at": "/steps/*", "id": { "from": { "key": "id" } } }] } } }""";

    private static final String NEWER_PROPERTY = """
            { "fbl": "0.29", "bindings": { "t": { "claims": { "extensions": [".t"] }, "body": { "kind": "file", "family": "yaml" }, "reader": "declared",
              "elements": [{ "name": "step", "type": "Step", "at": "/steps/*", "id": { "from": { "key": "id" } }, "weave": { "with": "name" },
                "attributes": { "name": { "key": "name" } } }] } } }""";

    private static final String TOML = "[[steps]]\nid = \"s1\"\n";

    private static final String YAML = "steps:\n  - id: s1\n    name:   Fix   # kept as written\n  - id: s2\n    name: Test\n";

    private static FblDocumentLoader.Loaded load(String json) {
        return FblDocumentLoader.load(json.getBytes(UTF_8), null);
    }

    private static List<Problem> unsupported(FblDocumentLoader.Loaded loaded) {
        return loaded.problems().stream().filter(p -> Constructs.UNSUPPORTED.equals(p.code())).toList();
    }

    @Test
    void aFamilyThisLibraryLacksLoadsWithOneWarningNamingIt() {
        // Act.
        FblDocumentLoader.Loaded loaded = load(NEWER_FAMILY);

        // Assert.
        assertNotNull(loaded.document(), loaded.problems().toString());
        List<Problem> unsupported = unsupported(loaded);
        assertEquals(1, unsupported.size(), loaded.problems().toString());
        assertEquals("/bindings/t/body/family", unsupported.get(0).pointer());
        assertTrue(unsupported.get(0).message().contains("toml"), unsupported.get(0).message());
    }

    @Test
    void aBodyInAFamilyThisLibraryLacksIsKeptUnreadAndNeverWritten() {
        // Arrange.
        FblBinding binding = load(NEWER_FAMILY).document().bindings().get("t");

        // Act.
        OpenBody body = OpenBody.open(TOML.getBytes(UTF_8), binding, FblOptions.DEFAULT.withFileName("map.t"));

        // Assert.
        assertNotNull(body.reading().unreadable());
        assertTrue(body.isReadOnly());
        assertArrayEquals(TOML.getBytes(UTF_8), body.bytes());
        assertInstanceOf(PlanResult.Refused.class, body.plan(new ModelChange.Remove("s1")));
    }

    @Test
    void aPropertyOfANewerFblLoadsWithOneWarningNamingIt() {
        // Act.
        FblDocumentLoader.Loaded loaded = load(NEWER_PROPERTY);

        // Assert.
        assertNotNull(loaded.document(), loaded.problems().toString());
        List<Problem> unsupported = unsupported(loaded);
        assertEquals(1, unsupported.size(), loaded.problems().toString());
        assertEquals("/bindings/t/elements/0/weave", unsupported.get(0).pointer());
        assertTrue(unsupported.get(0).message().contains("'weave'") && unsupported.get(0).message().contains("0.29"), unsupported.get(0).message());
    }

    @Test
    void aBodyOfABindingWithANewerPropertySavesBackByteForByte() {
        // Arrange.
        FblBinding binding = load(NEWER_PROPERTY).document().bindings().get("t");
        OpenBody body = OpenBody.open(YAML.getBytes(UTF_8), binding, FblOptions.DEFAULT.withFileName("map.t"));
        List<byte[]> written = new ArrayList<>();

        // Act.
        body.save(written::add);

        // Assert.
        assertEquals(List.of("s1", "s2"), body.model().elements().stream().map(e -> e.id()).toList());
        assertArrayEquals(YAML.getBytes(UTF_8), written.get(0));
    }

    @Test
    void anEditElsewhereLeavesTheGovernedTextByteForByte() {
        // Arrange.
        FblBinding binding = load(NEWER_PROPERTY).document().bindings().get("t");
        OpenBody body = OpenBody.open(YAML.getBytes(UTF_8), binding, FblOptions.DEFAULT.withFileName("map.t"));

        // Act.
        PlanResult result = body.change(new ModelChange.Set("s2", Map.of("name", "Verify")));

        // Assert.
        assertInstanceOf(PlanResult.Planned.class, result);
        assertEquals(YAML.replace("name: Test", "name: Verify"), new String(body.bytes(), UTF_8));
    }

    @Test
    void theLibrarysSchemaIsTheCorpussSchema() throws IOException {
        // The library finds a newer FBL's properties with its own copy of the schema, which a corpus sync copies again.
        try (InputStream in = NewerProperties.class.getResourceAsStream("fbl.schema.json")) {
            assertNotNull(in, "The library carries no fbl.schema.json.");
            assertArrayEquals(Corpus.bytes(Corpus.conformance().resolve("fbl.schema.json")), in.readAllBytes(),
                    "The library's fbl.schema.json differs from the corpus's; run scripts/sync-fbl-corpus.sh.");
        }
    }

    @Test
    void noBindingOfTheCorpusOrTheDefinitionsWritesAPropertyBeyondTheSchema() throws JsonSyntaxException {
        // Every binding FBL accepts would load without a false warning, were it declared newer.
        Map<String, Map<String, String>> found = new LinkedHashMap<>();
        int bindings = 0;
        for (Path corpus : Corpus.conformanceCorpora()) {
            for (String file : Corpus.files(corpus)) {
                if (!file.endsWith(".fbl") || file.startsWith("refused/")) {
                    continue;
                }
                bindings++;
                Map<String, String> beyond = NewerProperties.find(JsonParser.parseStrict(Corpus.bytes(corpus.resolve(file)), 0));
                if (!beyond.isEmpty()) {
                    found.put(file, beyond);
                }
            }
        }
        assertTrue(bindings >= 60, "Only " + bindings + " bindings found.");
        assertEquals(Map.of(), found);
    }
}
