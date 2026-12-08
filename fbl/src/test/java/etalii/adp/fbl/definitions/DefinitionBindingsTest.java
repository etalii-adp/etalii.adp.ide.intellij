package etalii.adp.fbl.definitions;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import etalii.adp.fbl.FblModel;
import etalii.adp.fbl.FindingCodes;
import etalii.adp.fbl.FindingSeverity;
import etalii.adp.fbl.FblOptions;
import etalii.adp.fbl.document.Constructs;
import etalii.adp.fbl.document.FblBinding;
import etalii.adp.fbl.document.FblDocumentLoader;
import etalii.adp.fbl.document.ProblemSeverity;
import etalii.adp.fbl.history.OpenBody;
import etalii.adp.fbl.plugin.PluginBody;
import etalii.adp.fbl.registration.BodyLocation;
import etalii.adp.fbl.registration.BodyLocator;
import etalii.adp.fbl.registration.OpenRegistration;
import etalii.adp.fbl.registration.RegistrationDocument;
import etalii.adp.fbl.routing.FolderReading;
import etalii.adp.fbl.routing.FolderSubject;
import etalii.adp.fbl.routing.Router;
import etalii.adp.fbl.support.Corpus;
import etalii.adp.fbl.support.HierarchicalRequirement;
import etalii.adp.fbl.support.Knowledge;
import etalii.adp.fbl.support.NaturalIds;
import etalii.adp.fbl.support.TimelineTypes;

/**
 * The bindings ADP's tool definitions name, as {@code testdata/definitions/README.md} lists them (etalii.adp spec 108,
 * FR-013 and FR-014): each loads with no error, and each example document of its tool type, and each registration
 * beside one, is read and saved back without an edit byte for byte.
 */
class DefinitionBindingsTest {

    /** The number of distinct bindings the table listed when this suite was written: fewer means the reading broke. */
    private static final int MINIMUM_BINDINGS = 26;

    /** The number of example documents and registrations found when this suite was written. */
    private static final int MINIMUM_EXAMPLES = 170;

    private static final Pattern ROW = Pattern.compile("^\\| (\\S+) \\| `([^`]+)` \\| `([^`]+)` \\| `([^`]+)` \\|$");

    /** Every distinct binding of the table, as {@code <repository>/<path>#<fragment>}, in the table's order. */
    static List<String> bindings() {
        Set<String> found = new LinkedHashSet<>();
        for (String line : new String(Corpus.bytes(Corpus.definitions().resolve("README.md")), UTF_8).split("\\R")) {
            Matcher row = ROW.matcher(line);
            if (row.matches()) {
                found.add(row.group(1) + "/" + row.group(2) + "#" + row.group(3));
            }
        }
        return List.copyOf(found);
    }

    /**
     * Every example document and registration of the tool types whose bindings the table lists: the files under each
     * {@code examples} folder beside the bindings (in the binding's own folder for etalii.adp's definitions, in its
     * module's folder for the standalone host's), with the binding each is read through.
     */
    static List<String> examples() {
        return List.copyOf(Examples.all().keySet());
    }

    @Test
    void theTableListsTheBindings() {
        assertTrue(bindings().size() >= MINIMUM_BINDINGS, () -> "Only " + bindings().size() + " bindings in README.md.");
        assertTrue(examples().size() >= MINIMUM_EXAMPLES, () -> "Only " + examples().size() + " examples found.");
    }

    @ParameterizedTest
    @MethodSource("bindings")
    void theBindingLoads(String reference) {
        // Act.
        FblDocumentLoader.Resolved resolved = resolve(reference);

        // Assert.
        assertNotNull(resolved.binding(), () -> resolved.problems().toString());
        assertFalse(resolved.problems().stream().anyMatch(p -> p.severity() == ProblemSeverity.ERROR), () -> resolved.problems().toString());
        // Every construct a definition uses is read: nothing is reported as newer or unread (FR-015, FR-016).
        assertFalse(resolved.problems().stream().anyMatch(p -> Constructs.NEWER_VERSION.equals(p.code()) || Constructs.UNSUPPORTED.equals(p.code())),
                () -> resolved.problems().toString());
    }

    @ParameterizedTest
    @MethodSource("examples")
    void theExampleSavesBackUnchanged(String example) {
        // Arrange.
        Example subject = Examples.all().get(example);
        Path file = Corpus.definitions().resolve(example);
        byte[] input = Corpus.bytes(file);
        FblBinding binding = resolve(subject.binding()).binding();
        assertNotNull(binding, subject.binding());

        // Act and assert.
        if (subject.registration()) {
            theRegistrationSavesBackUnchanged(file, input, binding, subject.binding());
        } else {
            theBodySavesBackUnchanged(file, input, binding, subject.binding(), null);
        }
    }

    private static void theRegistrationSavesBackUnchanged(Path file, byte[] input, FblBinding binding, String reference) {
        OpenRegistration registration = OpenRegistration.open(input, binding.registration());
        assertArrayEquals(input, registration.bytes(), "The registration changed on reading.");
        RegistrationDocument document = registration.document();
        String origin = binding.claims().origins().contains(document.origin()) ? document.origin() : null;
        if (binding.body().isFolder() && binding.plugin() != null) {
            // Without its plugin this host reads no folder subject (FBL §11.3) but still selects its files (FBL §10.2).
            assertNull(PluginBody.readFolder(binding, null, file.getParent()));
            assertFalse(FolderSubject.files(binding, file.getParent()).isEmpty(), "The folder's file rules select no file.");
            return;
        }
        if (binding.body().isFolder()) {
            FblModel read = FolderReading.read(binding, file.getParent(), options(binding, reference, file.getFileName().toString()).withOrigin(origin));
            assertNull(read.findings().stream().filter(f -> f.severity() == FindingSeverity.ERROR).findFirst().orElse(null));
            return;
        }
        String bodyName = document.body();
        Path body = bodyName == null ? null : file.getParent().resolve(bodyName);
        if (body == null) {
            BodyLocation located = BodyLocator.locate(file, document, binding, file.getParent());
            body = located.exists() && located.path() != null && !located.isFolder() ? located.path() : null;
        }
        assertNotNull(body, "The registration's body is not found.");
        assertTrue(Files.isRegularFile(body), () -> "The registration's body is not found: " + bodyName);
        theBodySavesBackUnchanged(body, Corpus.bytes(body), binding.forOrigin(origin), reference, origin);
    }

    private static void theBodySavesBackUnchanged(Path file, byte[] input, FblBinding binding, String reference, String origin) {
        if (binding.plugin() != null) {
            // A body whose reader is a persistence plugin this host lacks opens read-only with std.pluginMissing (FBL §11.3, §15.1).
            PluginBody body = PluginBody.open(input, binding, null, file.getFileName().toString());
            assertTrue(body.isReadOnly(), "A body without its plugin is not read-only.");
            assertTrue(body.model().findings().stream().anyMatch(f -> f.code().equals(FindingCodes.PLUGIN_MISSING)), () -> body.model().findings().toString());
            assertArrayEquals(input, body.bytes());
            return;
        }
        FblOptions options = options(binding, reference, file.getFileName().toString()).withOrigin(origin);
        OpenBody body = OpenBody.open(input, binding, options);
        assertNull(body.reading().unreadable(), () -> "Unreadable: " + body.reading().unreadable());
        if (body.isReadOnly()) {
            assertArrayEquals(input, body.bytes());
            return;
        }
        List<byte[]> written = new ArrayList<>();
        body.save(written::add);
        assertEquals(1, written.size());
        assertArrayEquals(input, written.get(0), "The body changed on saving without an edit.");
    }

    /** The options a tool type's body is read with: the ids, times and types of its tool type, which a binding does not carry. */
    private static FblOptions options(FblBinding binding, String reference, String fileName) {
        if (HierarchicalRequirement.isHierarchicalRequirement(reference)) {
            return HierarchicalRequirement.options(fileName);
        }
        if (Knowledge.isKnowledge(reference)) {
            return FblOptions.DEFAULT.withFileName(fileName).withDeriveId(Knowledge::id).withAttributeType(Knowledge::type);
        }
        return FblOptions.DEFAULT.withFileName(fileName).withDeriveId(NaturalIds.forBinding(binding.name()))
                .withAttributeType(binding.name().equals("timeline") ? TimelineTypes::of : null)
                .withTimeAttributes(NaturalIds.timeAttributes(binding.name()));
    }

    private static FblDocumentLoader.Resolved resolve(String reference) {
        int hash = reference.lastIndexOf('#');
        Path path = Corpus.definitions().resolve(reference.substring(0, hash)).toAbsolutePath().normalize();
        return FblDocumentLoader.resolveReference(path + reference.substring(hash), path);
    }

    /** One example: the binding it is read through and whether it is a registration. */
    private record Example(String binding, boolean registration) {
    }

    /** The examples of the table's bindings, found once. */
    private static final class Examples {

        private static Map<String, Example> all;

        static synchronized Map<String, Example> all() {
            if (all == null) {
                all = find();
            }
            return all;
        }

        private static Map<String, Example> find() {
            // The bindings of each tool type's folder: etalii.adp's definitions folder or the standalone module.
            Map<Path, List<String>> groups = new LinkedHashMap<>();
            for (String reference : bindings()) {
                groups.computeIfAbsent(group(reference), g -> new ArrayList<>()).add(reference);
            }
            Map<String, Example> found = new TreeMap<>();
            for (Map.Entry<Path, List<String>> group : groups.entrySet()) {
                Map<String, FblBinding> loaded = new LinkedHashMap<>();
                for (String reference : group.getValue()) {
                    FblBinding binding = resolve(reference).binding();
                    if (binding != null) {
                        loaded.put(reference, binding);
                    }
                }
                Path folder = Corpus.definitions().resolve(group.getKey());
                for (String relative : Corpus.files(folder)) {
                    if (!("/" + relative).contains("/examples/")) {
                        continue;
                    }
                    Path file = folder.resolve(relative);
                    String name = file.getFileName().toString();
                    String key = Corpus.definitions().relativize(file).toString().replace('\\', '/');
                    if (name.endsWith(".adp")) {
                        String origin = RegistrationDocument.read(Corpus.bytes(file)).origin();
                        loaded.entrySet().stream().filter(e -> e.getValue().claims().origins().contains(origin)).findFirst()
                                .ifPresent(e -> found.put(key, new Example(e.getKey(), true)));
                        continue;
                    }
                    byte[] bytes = Corpus.bytes(file);
                    List<FblBinding> candidates = Router.candidates(name, bytes, loaded.values());
                    if (candidates.isEmpty()) {
                        continue;
                    }
                    FblBinding first = candidates.get(0);
                    loaded.entrySet().stream().filter(e -> e.getValue() == first).findFirst()
                            .ifPresent(e -> found.put(key, new Example(e.getKey(), false)));
                }
            }
            return found;
        }

        /** The folder a binding's tool type keeps its examples under. */
        private static Path group(String reference) {
            Path path = Path.of(reference.substring(0, reference.lastIndexOf('#')));
            if (path.startsWith(Path.of("etalii.adp.ide.standalone", "src", "diagrams"))) {
                return path.subpath(0, 4);
            }
            return path.getParent();
        }
    }
}
