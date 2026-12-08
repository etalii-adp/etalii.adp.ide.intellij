package etalii.adp.fbl.document;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import etalii.adp.fbl.family.json.JsonParser;
import etalii.adp.fbl.family.json.JsonValue;
import etalii.adp.fbl.support.Corpus;

/**
 * A binding newer than this library is reported, not refused (etalii.adp spec 108, FR-015, FR-016, SC-006; FBL §2.7,
 * §15.1): it loads with one warning naming both versions, and each construct the library does not read is reported
 * with its version and section. Another major version is still refused.
 */
class NewerVersionTest {

    private static final String MINDMAP = new String(Corpus.bytes(Corpus.conformance().resolve("mindmap.fbl")), UTF_8);

    private static FblDocumentLoader.Loaded load(String json) {
        return FblDocumentLoader.load(json.getBytes(UTF_8), null);
    }

    private static String withVersion(String version) {
        String json = MINDMAP.replaceFirst("\"fbl\"\\s*:\\s*\"[0-9.]+\"", "\"fbl\": \"" + version + "\"");
        assertTrue(json.contains("\"fbl\": \"" + version + "\""), "The corpus's mind map binding states its version");
        return json;
    }

    @Test
    void aNewerMinorVersionLoadsWithOneWarningNamingBothVersions() {
        FblDocumentLoader.Loaded loaded = load(withVersion("0.99"));

        assertNotNull(loaded.document(), loaded.problems().toString());
        List<Problem> newer = loaded.problems().stream().filter(p -> Constructs.NEWER_VERSION.equals(p.code())).toList();
        assertEquals(1, newer.size(), loaded.problems().toString());
        assertEquals(ProblemSeverity.WARNING, newer.get(0).severity());
        assertTrue(newer.get(0).message().contains("0.99") && newer.get(0).message().contains(Constructs.SUPPORTED), newer.get(0).message());
    }

    @Test
    void anotherMajorVersionIsRefused() {
        FblDocumentLoader.Loaded loaded = load(withVersion("1.0"));

        assertNull(loaded.document());
        assertTrue(loaded.problems().stream().anyMatch(p -> p.severity() == ProblemSeverity.ERROR && p.pointer().equals("/fbl")), loaded.problems().toString());
    }

    private static final String WITH_EXPAND = "{ \"fbl\": \"0.28\", \"bindings\": { \"t\": { \"claims\": { \"extensions\": [\".t\"] }, \"body\": { \"kind\": \"file\", \"family\": \"yaml\" },"
            + " \"reader\": \"declared\", \"elements\": [ { \"name\": \"e\", \"type\": \"E\", \"at\": \"/items/*\", \"id\": { \"from\": \"id\" },"
            + " \"attributes\": { \"x\": { \"key\": \"x\", \"expand\": true } } } ] } } }";

    /**
     * The table of constructs this library does not read is empty since it reads FBL 0.15 and 0.16 (T044), so the report is
     * held here to a table that lists {@code expand}, as it did before: once, at its first place, with its version and section.
     */
    @Test
    void aConstructThisLibraryDoesNotReadIsReportedWithItsVersionAndSection() throws Exception {
        JsonValue binding = JsonParser.parse(WITH_EXPAND.getBytes(UTF_8), 0).get("bindings").get("t");
        List<Problem> problems = new java.util.ArrayList<>();

        Constructs.report(binding, "/bindings/t", problems, Map.of("expand", new Constructs.Construct("0.15", "5.2")));

        List<Problem> unsupported = problems.stream().filter(p -> Constructs.UNSUPPORTED.equals(p.code())).toList();
        assertEquals(1, unsupported.size(), problems.toString());
        assertEquals("/bindings/t/elements/0/attributes/x/expand", unsupported.get(0).pointer());
        assertTrue(unsupported.get(0).message().contains("0.15") && unsupported.get(0).message().contains("5.2"), unsupported.get(0).message());
    }

    @Test
    void aConstructThisLibraryReadsIsNotReported() {
        FblDocumentLoader.Loaded loaded = load(WITH_EXPAND);

        assertTrue(loaded.problems().stream().noneMatch(p -> Constructs.UNSUPPORTED.equals(p.code())), loaded.problems().toString());
    }

    @Test
    void aFamilyThisLibraryDoesNotReadIsReported() {
        String json = MINDMAP.replace("\"family\": \"xml\"", "\"family\": \"toml\"");

        FblDocumentLoader.Loaded loaded = load(json);

        assertTrue(loaded.problems().stream().anyMatch(p -> Constructs.UNSUPPORTED.equals(p.code()) && p.pointer().endsWith("/body/family")
                && p.message().contains("toml")), loaded.problems().toString());
    }
}
