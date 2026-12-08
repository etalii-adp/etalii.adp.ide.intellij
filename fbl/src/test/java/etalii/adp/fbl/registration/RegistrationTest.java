package etalii.adp.fbl.registration;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import etalii.adp.fbl.FindingCodes;
import etalii.adp.fbl.SourceLocation;
import etalii.adp.fbl.Splice;
import etalii.adp.fbl.SpliceOperation;
import etalii.adp.fbl.document.FblBinding;
import etalii.adp.fbl.history.UndoResult;
import etalii.adp.fbl.plan.ModelChange;
import etalii.adp.fbl.plan.PlanResult;
import etalii.adp.fbl.support.Corpus;
import etalii.adp.fbl.support.CorpusBindings;
import etalii.adp.fbl.support.TemporaryFolder;

/**
 * Finding the body (FBL §8.2), identities (FBL §8.6) and legacy sidecars (FBL §8.7). The
 * counterparts of standalone's {@code Registration/Registration.Tests.cs}.
 */
class RegistrationTest {

    private static final FblBinding TIMELINE = CorpusBindings.binding("timeline.fbl", "timeline");

    private static byte[] utf8(String text) {
        return text.getBytes(UTF_8);
    }

    private static String text(byte[] bytes) {
        return new String(bytes, UTF_8);
    }

    @Test
    void theBodyIsTheSiblingWithTheRegistrationsBaseName() {
        try (TemporaryFolder folder = new TemporaryFolder()) {
            Path registration = folder.write("plan.adp", utf8("generic/timeline\n"));
            Path body = folder.write("plan.tml", utf8("elements: []\n"));

            BodyLocation location = BodyLocator.locate(registration, RegistrationDocument.read(Corpus.bytes(registration)), TIMELINE, folder.root());

            assertEquals(body, location.path());
            assertTrue(location.exists());
        }
    }

    @Test
    void aMissingBodyOpensAsMissing() {
        try (TemporaryFolder folder = new TemporaryFolder()) {
            Path registration = folder.write("plan.adp", utf8("generic/timeline\nbody: gone.tml\n"));

            BodyLocation location = BodyLocator.locate(registration, RegistrationDocument.read(Corpus.bytes(registration)), TIMELINE, folder.root());

            assertTrue(location.isMissing());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "body: ../outside.tml\n", "body: /etc/passwd\n" })
    void aBodyOutsideTheWorkspaceIsRefused(String header) {
        try (TemporaryFolder folder = new TemporaryFolder()) {
            Path registration = folder.write("workspace/plan.adp", utf8("generic/timeline\n" + header));

            BodyLocation location = BodyLocator.locate(registration, RegistrationDocument.read(Corpus.bytes(registration)), TIMELINE,
                    folder.root().resolve("workspace"));

            assertNotNull(location.refusal());
            assertNull(location.path());
        }
    }

    @Test
    void aBodyReachedThroughALinkIsRefused() {
        try (TemporaryFolder folder = new TemporaryFolder(); TemporaryFolder outside = new TemporaryFolder()) {
            outside.write("plan.tml", utf8("elements: []\n"));
            folder.link("linked", outside.root());
            Path registration = folder.write("plan.adp", utf8("generic/timeline\nbody: linked/plan.tml\n"));

            BodyLocation location = BodyLocator.locate(registration, RegistrationDocument.read(Corpus.bytes(registration)), TIMELINE, folder.root());

            assertNotNull(location.refusal());
        }
    }

    @Test
    void anIdentityIsStoredInOrderAfterTheLayout() {
        OpenRegistration registration = OpenRegistration.open(utf8("wardley/map\r\nlayout:\r\n  a: 1 2\r\n"));

        registration.change(new ModelChange.Identify("Tea", "c2"));
        registration.change(new ModelChange.Identify("Cup", "c1"));
        registration.change(new ModelChange.Identify("Tea", "c3"));

        assertEquals("wardley/map\r\nlayout:\r\n  a: 1 2\r\nidentities:\r\n  Cup: c1\r\n  Tea: c3\r\n", text(registration.bytes()));
        assertEquals("c3", registration.document().identityMap().get("Tea"));
    }

    @Test
    void aLegacyLayoutIsReadForItsViewIgnoringCase() {
        LegacySidecar sidecar = LegacySidecar.open(utf8("{\n  \"SystemContext\": {\n    \"a\": { \"x\": 40, \"y\": 60.5 }\n  }\n}\n"));

        var positions = sidecar.positions("systemcontext");

        assertEquals(new RegistrationEntry.Position(40d, 60.5d), positions.get("a"));
        assertTrue(sidecar.positions("Containers").isEmpty());
    }

    @Test
    void aLegacyLayoutIsWrittenBySplicesAndUndone() {
        String original = "{\n  \"SystemContext\": {\n    \"a\": {\n      \"x\": 40,\n      \"y\": 60\n    }\n  }\n}\n";
        LegacySidecar sidecar = LegacySidecar.open(utf8(original));

        sidecar.change(s -> s.planPlace("systemContext", "a", 41.25, 60));
        sidecar.change(s -> s.planPlace("SystemContext", "b", 10, 20.0004));

        // Numbers replaced in place, a new member written as the file writes them.
        assertEquals(
                "{\n  \"SystemContext\": {\n    \"a\": {\n      \"x\": 41.25,\n      \"y\": 60\n    },\n    \"b\": {\n      \"x\": 10,\n      \"y\": 20.0004\n    }\n  }\n}\n",
                text(sidecar.bytes()));
        assertEquals(new RegistrationEntry.Position(10d, 20.0004d), sidecar.positions("SystemContext").get("b"));
        assertInstanceOf(UndoResult.Done.class, sidecar.undo());
        assertInstanceOf(UndoResult.Done.class, sidecar.undo());
        assertEquals(original, text(sidecar.bytes()));
    }

    /** A legacy identities file as the Wardley map's tool writes it (FBL 0.12 §8.7): an array of entries, one of a kind no rule declares last. */
    private static final String IDENTITIES = "[\n  {\n    \"id\": \"c1\",\n    \"kind\": \"component\",\n    \"key\": \"Tea\"\n  },\n  {\n    \"id\": \"c2\",\n    \"kind\": \"component\",\n    \"key\": \"Tea\\u001F2\\t\"\n  },\n  {\n    \"id\": \"n1\",\n    \"kind\": \"note\",\n    \"key\": \"Tea\"\n  },\n  {\n    \"id\": \"e1\",\n    \"kind\": \"evolution\",\n    \"key\": \"Tea\"\n  }\n]\n";

    @Test
    void legacyIdentitiesAreReadByKindAndKeyAndAnUndeclaredKindIsReported() {
        LegacySidecar sidecar = LegacySidecar.open(utf8(IDENTITIES));

        var identities = sidecar.identities();
        var findings = sidecar.identityFindings(Set.of("component", "note"), "map.identities.json");

        // Each entry under its kind and key, the ordinal's escapes resolved (FBL 0.12 §8.6, §8.7).
        assertEquals("c1", identities.get("component:Tea"));
        assertEquals("c2", identities.get("component:Tea\u001f2\t"));
        assertEquals("n1", identities.get("note:Tea"));
        assertEquals(1, findings.size());
        assertEquals(FindingCodes.STALE_VIEW_DATA, findings.get(0).code());
        assertEquals(new SourceLocation("map.identities.json", 17, 3, 63), findings.get(0).location());
    }

    @Test
    void legacyIdentitiesAreWrittenInTheirShapeAKeyMovedAnEntryPrunedAndANewOneAdded() {
        // The second Tea renamed to Cup, the note gone, and a new component.
        LegacySidecar sidecar = LegacySidecar.open(utf8(IDENTITIES));
        List<LegacyIdentity> wanted = List.of(new LegacyIdentity("c1", "component", "Tea"), new LegacyIdentity("c2", "component", "Cup"),
                new LegacyIdentity("c3", "component", "Tea\u001f2\t"));

        PlanResult result = sidecar.change(file -> file.planIdentities(wanted, Set.of("component", "note")));

        // The key replaced, the note's entry removed with the separator before it, the new entry after the last item and laid
        // out as it is, with RFC 8785's escapes; the entry of the undeclared kind kept as written (FBL 0.12 §8.7).
        PlanResult.Planned planned = assertInstanceOf(PlanResult.Planned.class, result);
        assertEquals(List.of(SpliceOperation.REPLACE_VALUE, SpliceOperation.REMOVE_ENTRY, SpliceOperation.INSERT_ENTRY),
                planned.edit().splices().stream().map(Splice::operation).toList());
        assertEquals("[\n  {\n    \"id\": \"c1\",\n    \"kind\": \"component\",\n    \"key\": \"Tea\"\n  },\n  {\n    \"id\": \"c2\",\n    \"kind\": \"component\",\n    \"key\": \"Cup\"\n  },\n  {\n    \"id\": \"e1\",\n    \"kind\": \"evolution\",\n    \"key\": \"Tea\"\n  },\n  {\n    \"id\": \"c3\",\n    \"kind\": \"component\",\n    \"key\": \"Tea\\u001f2\\t\"\n  }\n]\n",
                text(sidecar.bytes()));
        assertInstanceOf(UndoResult.Done.class, sidecar.undo());
        assertEquals(IDENTITIES, text(sidecar.bytes()));
    }

    @Test
    void legacyIdentitiesThatHoldWhatIsWantedWriteNothing() {
        LegacySidecar sidecar = LegacySidecar.open(utf8(IDENTITIES));
        List<LegacyIdentity> wanted = List.of(new LegacyIdentity("c1", "component", "Tea"), new LegacyIdentity("c2", "component", "Tea\u001f2\t"),
                new LegacyIdentity("n1", "note", "Tea"));

        PlanResult result = sidecar.change(file -> file.planIdentities(wanted, Set.of("component", "note")));

        // An escape written in capitals is the same key.
        assertEquals(List.of(), assertInstanceOf(PlanResult.Planned.class, result).edit().splices());
    }

    @Test
    void aLegacyIdentitiesFileOfTheFormNoToolWroteIsNotRead() {
        // FBL 0.9's object from natural key to id (FBL 0.12 §8.7).
        LegacySidecar sidecar = LegacySidecar.open(utf8("{\r\n  \"Tea\": \"c1\"\r\n}\r\n"));

        PlanResult result = sidecar.change(file -> file.planIdentities(List.of(new LegacyIdentity("c1", "component", "Tea")), Set.of("component")));

        assertTrue(sidecar.identities().isEmpty());
        assertEquals("The identities file could not be read, so it is not written.", assertInstanceOf(PlanResult.Refused.class, result).reason());
    }

    @Test
    void theSidecarPathIsBesideTheBodyWithItsBaseName() {
        Path path = LegacySidecar.pathFor("{base}.layout.json", Path.of("x", "bottling-mes.dsl"));

        assertEquals(Path.of("x").toAbsolutePath().resolve("bottling-mes.layout.json"), path);
    }
}
