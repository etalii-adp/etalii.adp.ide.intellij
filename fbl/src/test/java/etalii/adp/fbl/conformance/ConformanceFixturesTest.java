package etalii.adp.fbl.conformance;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import etalii.adp.fbl.Edit;
import etalii.adp.fbl.Finding;
import etalii.adp.fbl.FblElement;
import etalii.adp.fbl.FblModel;
import etalii.adp.fbl.FblOptions;
import etalii.adp.fbl.Splice;
import etalii.adp.fbl.SpliceOperation;
import etalii.adp.fbl.document.AttributeBinding;
import etalii.adp.fbl.document.FblBinding;
import etalii.adp.fbl.document.FblDocumentLoader;
import etalii.adp.fbl.document.ProblemSeverity;
import etalii.adp.fbl.document.Rule;
import etalii.adp.fbl.history.IdentifiedBody;
import etalii.adp.fbl.history.OpenBody;
import etalii.adp.fbl.history.UndoResult;
import etalii.adp.fbl.plan.ChangePosition;
import etalii.adp.fbl.plan.ModelChange;
import etalii.adp.fbl.plan.PlanResult;
import etalii.adp.fbl.plan.SettingPosition;
import etalii.adp.fbl.registration.BodyLocation;
import etalii.adp.fbl.registration.BodyLocator;
import etalii.adp.fbl.registration.LegacySidecar;
import etalii.adp.fbl.registration.OpenRegistration;
import etalii.adp.fbl.registration.RegistrationDocument;
import etalii.adp.fbl.routing.FolderReading;
import etalii.adp.fbl.rule.BodyReading;
import etalii.adp.fbl.support.Corpus;
import etalii.adp.fbl.support.HierarchicalRequirement;
import etalii.adp.fbl.support.Knowledge;
import etalii.adp.fbl.support.NaturalIds;
import etalii.adp.fbl.support.PostIncidentReview;
import etalii.adp.fbl.support.TimelineTypes;

/**
 * Every round-trip fixture copied from etalii-adp/etalii.adp, run through the library as FBL
 * §15.3 says a host passes one: reading the input gives what {@code read} lists, and every step
 * produces exactly its splices and its document, or its refusal with nothing written. The
 * counterparts of standalone's {@code Conformance/ConformanceFixtures.Tests.cs}.
 */
class ConformanceFixturesTest {

    /** The number of fixtures copied when this suite was written: fewer means the enumeration broke. */
    private static final int MINIMUM_FIXTURES = 8;

    /**
     * The fixture folders of every copied corpus, by their path under {@code fbl/testdata} with {@code /}
     * between the segments (the corpus, {@code fixtures}, the fixture), in ordinal order.
     */
    static List<String> fixtures() {
        List<String> names = new ArrayList<>();
        for (Path corpus : List.of(Corpus.conformance())) {
            // Every folder that holds a fixture.json, at any depth: a fixture's variants stand in folders inside it.
            try (Stream<Path> folders = Files.walk(corpus.resolve("fixtures"))) {
                folders.filter(Files::isDirectory)
                        .filter(folder -> Files.exists(folder.resolve("fixture.json")))
                        .sorted()
                        .map(folder -> Corpus.root().relativize(folder).toString().replace('\\', '/'))
                        .forEach(names::add);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return names.stream().sorted(Comparator.naturalOrder()).toList();
    }

    @Test
    void theFixturesAreFound() {
        int count = fixtures().size();

        assertTrue(count >= MINIMUM_FIXTURES, () -> "Only " + count + " fixtures were found; " + MINIMUM_FIXTURES + " are vendored.");
    }

    @ParameterizedTest
    @MethodSource("fixtures")
    void theFixturePasses(String name) {
        // Arrange.
        Path folder = Corpus.root().resolve(name);
        Path fixturePath = folder.resolve("fixture.json");
        JsonObject root = JsonParser.parseString(new String(Corpus.bytes(fixturePath), UTF_8)).getAsJsonObject();
        FblDocumentLoader.Resolved resolved = FblDocumentLoader.resolveReference(Corpus.reference(property(root, "binding").getAsString(), fixturePath), fixturePath);
        FblBinding binding = resolved.binding();
        String bindingReference = Corpus.reference(property(root, "binding").getAsString(), fixturePath);
        String bindingText = new String(Corpus.bytes(fixturePath.toAbsolutePath().getParent().resolve(bindingReference.substring(0, bindingReference.lastIndexOf('#'))).normalize()), UTF_8);
        assertFalse(resolved.problems().stream().anyMatch(p -> p.severity() == ProblemSeverity.ERROR), () -> resolved.problems().toString());
        String inputName = property(root, "input").getAsString();
        byte[] input = Corpus.bytes(folder.resolve(Corpus.reference(inputName, fixturePath)));
        if (HierarchicalRequirement.isHierarchicalRequirement(bindingReference)) {
            theRequirementFixturePasses(name, folder, root, binding, bindingText, input, inputName);
            return;
        }
        Subject subject = Subject.open(input, inputName, binding, folder, Knowledge.isKnowledge(bindingReference));
        subject.numbers = PostIncidentReview.isPostIncidentReview(bindingReference);

        // Act and assert: the reading.
        Map<String, String> aliases = aliases(root, subject.model(), folder);
        if (root.has("read")) {
            assertRead(subject, root.getAsJsonObject("read"), name, aliases);
        }

        // Act and assert: every step.
        int index = 0;
        for (JsonElement stepElement : property(root, "steps").getAsJsonArray()) {
            JsonObject step = stepElement.getAsJsonObject();
            index++;
            String label = name + " step " + index;
            byte[] before = subject.bytes();
            List<Splice> expected = new ArrayList<>();
            for (JsonElement splice : property(step, "splices").getAsJsonArray()) {
                expected.add(readSplice(splice.getAsJsonObject()));
            }
            // A fixture lists a removal's splices in the order its author reads them; they are compared by their place.
            expected.sort(Comparator.comparingInt(Splice::start));
            List<Splice> actual;
            subject.expect(step, label);
            if (step.has("undo") && step.get("undo").getAsBoolean()) {
                actual = subject.undo(label);
            } else if (step.has("redo") && step.get("redo").getAsBoolean()) {
                actual = subject.redo(label);
            } else {
                JsonElement edit = property(step, "edit");
                PlanResult result;
                if (edit.isJsonArray()) {
                    // A list of changes is one transaction, planned as one edit (FBL §6.4).
                    List<ModelChange> changes = new ArrayList<>();
                    for (JsonElement one : edit.getAsJsonArray()) {
                        changes.add(readChange(aliased(one.getAsJsonObject(), aliases), subject.model()));
                    }
                    result = subject.changeAll(changes);
                } else {
                    result = subject.change(readChange(aliased(edit.getAsJsonObject(), aliases), subject.model()));
                }
                if (step.has("refused")) {
                    PlanResult.Refused refusal = assertInstanceOf(PlanResult.Refused.class, result);
                    // FBL words a refusal only where the binding gives the words (a readOnly text, a when with a
                    // reason); elsewhere the reason is the host's own, and a fixture's text for it is how its author
                    // would say it, not something a host can be held to.
                    String refused = step.get("refused").getAsString();
                    if (bindingText.contains(refused)) {
                        assertEquals(refused, refusal.reason());
                    }
                    assertFalse(refusal.reason() == null || refusal.reason().isBlank(), label + ": refused without a reason.");
                    assertArrayEquals(before, subject.bytes());
                    actual = List.of();
                } else if (result instanceof PlanResult.Planned planned) {
                    actual = planned.edit().splices();
                } else {
                    actual = fail(label + ": refused with '" + (result instanceof PlanResult.Refused refused ? refused.reason() : "") + "'.");
                }
            }
            List<Splice> produced = actual;
            // The splices first: operation, start, end and text, which is what two splices are equal by.
            assertTrue(expected.equals(produced), () -> label + ": expected splices\n  " + lines(expected) + "\nbut planned\n  " + lines(produced));
            // FBL 0.10: the bytes after the step of each file beside the input that its splices name.
            if (step.has("expectFiles")) {
                subject.assertFiles(step.getAsJsonObject("expectFiles"), label);
            }
            // A refused step may leave out the document it leaves, which is the one before it; and a step whose splices
            // are the body's a registration opens states that body's bytes in expectFiles alone.
            if (!step.has("expect") && !step.has("expectFile")) {
                continue;
            }
            byte[] expect = step.has("expect")
                    ? step.get("expect").getAsString().getBytes(UTF_8)
                    : Corpus.bytes(folder.resolve(property(step, "expectFile").getAsString()));
            byte[] document = subject.bytes();
            assertTrue(Arrays.equals(expect, document),
                    () -> label + ": the document differs from 'expect'.\nExpected:\n" + new String(expect, UTF_8) + "\nActual:\n" + new String(document, UTF_8));
        }
    }

    /**
     * A fixture of the Hierarchical Requirement Designer: its document, body or registration, read and changed as the
     * designer does (DESL 0.2 §5.3.5), whose settings and numbering FBL does not know.
     */
    private static void theRequirementFixturePasses(String name, Path folder, JsonObject root, FblBinding binding, String bindingText, byte[] input, String inputName) {
        String[] bodyName = new String[1];
        HierarchicalRequirement document = HierarchicalRequirement.open(input, inputName, binding, registration -> {
            String base = inputName.substring(0, inputName.lastIndexOf('.'));
            String named = registration.document().body();
            List<String> candidates = named != null ? List.of(named) : binding.claims().extensions().stream().map(extension -> base + extension).toList();
            String found = candidates.stream().filter(candidate -> Files.isRegularFile(folder.resolve(candidate))).findFirst().orElse(null);
            bodyName[0] = found;
            return found == null ? null : new HierarchicalRequirement.BesideFile(found, Corpus.bytes(folder.resolve(found)));
        });
        if (root.has("read")) {
            String difference = document.differences(root.getAsJsonObject("read"), name, inputName);
            assertNull(difference, difference);
        }
        int index = 0;
        for (JsonElement stepElement : property(root, "steps").getAsJsonArray()) {
            JsonObject step = stepElement.getAsJsonObject();
            index++;
            String label = name + " step " + index;
            byte[] before = document.bytes();
            List<Splice> expected = new ArrayList<>();
            for (JsonElement splice : property(step, "splices").getAsJsonArray()) {
                expected.add(readSplice(splice.getAsJsonObject()));
            }
            expected.sort(Comparator.comparingInt(Splice::start));
            List<Splice> actual;
            if (step.has("undo") && step.get("undo").getAsBoolean()) {
                actual = Subject.done(document.undo(), label);
            } else if (step.has("redo") && step.get("redo").getAsBoolean()) {
                actual = Subject.done(document.redo(), label);
            } else {
                PlanResult result = document.change(property(step, "edit"));
                if (step.has("refused")) {
                    PlanResult.Refused refusal = assertInstanceOf(PlanResult.Refused.class, result);
                    String refused = step.get("refused").getAsString();
                    if (bindingText.contains(refused)) {
                        assertEquals(refused, refusal.reason());
                    }
                    assertFalse(refusal.reason() == null || refusal.reason().isBlank(), label + ": refused without a reason.");
                    assertArrayEquals(before, document.bytes());
                    actual = List.of();
                } else if (result instanceof PlanResult.Planned planned) {
                    actual = planned.edit().splices();
                } else {
                    actual = fail(label + ": refused with '" + (result instanceof PlanResult.Refused refused ? refused.reason() : "") + "'.");
                }
            }
            List<Splice> produced = actual;
            assertTrue(expected.equals(produced), () -> label + ": expected splices\n  " + lines(expected) + "\nbut planned\n  " + lines(produced));
            if (step.has("expectFiles")) {
                for (Map.Entry<String, JsonElement> file : step.getAsJsonObject("expectFiles").entrySet()) {
                    byte[] bytes = bodyName[0] != null && folder.resolve(file.getKey()).normalize().equals(folder.resolve(bodyName[0]).normalize()) ? document.bodyBytes() : null;
                    assertTrue(bytes != null, () -> label + ": expectFiles names '" + file.getKey() + "', which is no file beside the input that it opens.");
                    String expectedFile = file.getValue().getAsString();
                    assertTrue(Arrays.equals(expectedFile.getBytes(UTF_8), bytes),
                            () -> label + ": '" + file.getKey() + "' differs from expectFiles.\nExpected:\n" + expectedFile + "\nActual:\n" + new String(bytes, UTF_8));
                }
            }
            if (!step.has("expect") && !step.has("expectFile")) {
                continue;
            }
            byte[] expect = step.has("expect")
                    ? step.get("expect").getAsString().getBytes(UTF_8)
                    : Corpus.bytes(folder.resolve(property(step, "expectFile").getAsString()));
            byte[] written = document.bytes();
            assertTrue(Arrays.equals(expect, written),
                    () -> label + ": the document differs from 'expect'.\nExpected:\n" + new String(expect, UTF_8) + "\nActual:\n" + new String(written, UTF_8));
        }
    }

    @ParameterizedTest
    @MethodSource("fixtures")
    void everyByteOfTheInputBelongsToTheReading(String name) {
        // Arrange.
        Path folder = Corpus.root().resolve(name);
        Path fixturePath = folder.resolve("fixture.json");
        JsonObject root = JsonParser.parseString(new String(Corpus.bytes(fixturePath), UTF_8)).getAsJsonObject();
        String inputName = property(root, "input").getAsString();
        if (isRegistration(inputName)) {
            return;
        }
        // A document the fixture reads as unreadable has no reading for its bytes to belong to.
        if (root.has("read") && root.getAsJsonObject("read").has("unreadable") && root.getAsJsonObject("read").get("unreadable").getAsBoolean()) {
            return;
        }
        String bindingReference = Corpus.reference(property(root, "binding").getAsString(), fixturePath);
        FblBinding binding = FblDocumentLoader.resolveReference(bindingReference, fixturePath).binding();
        FblOptions options = HierarchicalRequirement.isHierarchicalRequirement(bindingReference) ? HierarchicalRequirement.options(inputName) : FblOptions.DEFAULT.withFileName(inputName);

        // Act.
        BodyReading reading = BodyReading.read(Corpus.bytes(folder.resolve(Corpus.reference(inputName, fixturePath))), binding, options);

        // Assert: the byte-coverage invariant of FBL §4.1.
        assertNull(reading.unreadable());
        assertEquals(List.of(), reading.family().unaccounted());
    }

    private static void assertRead(Subject subject, JsonObject read, String name, Map<String, String> aliases) {
        FblModel model = subject.model();
        if (read.has("unreadable")) {
            assertEquals(read.get("unreadable").getAsBoolean(), model.unreadable());
        }
        if (read.has("elements")) {
            for (JsonElement item : read.getAsJsonArray("elements")) {
                JsonObject element = item.getAsJsonObject();
                String id = property(element, "id").getAsString();
                String type = property(element, "type").getAsString();
                FblElement found = model.find(aliases.getOrDefault(id, id));
                assertTrue(found != null, () -> name + ": no element '" + id + "' was read; read: "
                        + model.elements().stream().map(e -> e.id() + " (" + e.type() + ")").collect(Collectors.joining(", ")) + ".");
                assertEquals(type, found.type());
            }
        }
        if (read.has("findings")) {
            for (JsonElement item : read.getAsJsonArray("findings")) {
                JsonObject finding = item.getAsJsonObject();
                if (finding.has("x-element")) {
                    // A finding of the tool type's own checks on an element, not of the binding: a host reports it.
                    continue;
                }
                String code = property(finding, "rule").getAsString();
                Integer line = finding.has("line") ? Integer.valueOf(finding.get("line").getAsInt()) : null;
                assertTrue(
                        model.findings().stream().anyMatch(f -> f.code().equals(code)
                                && (line == null || (f.location() != null && f.location().line() == line))),
                        () -> name + ": no finding " + code + (line == null ? "" : " on line " + line) + " among " + model.findings());
            }
        }
    }

    // A splice's "file", which FBL gives for folder subjects, is not read: no fixture has a folder subject, and the source's runner reads none either.
    private static Splice readSplice(JsonObject splice) {
        return new Splice(
                SpliceOperation.parse(property(splice, "operation").getAsString()),
                property(splice, "start").getAsInt(),
                property(splice, "end").getAsInt(),
                property(splice, "text").getAsString());
    }

    /** An add's or a move's {@code position} (FBL §11.2, §15.3), or null. */
    private static ChangePosition position(JsonObject edit) {
        if (!edit.has("position") || !edit.get("position").isJsonObject()) {
            return null;
        }
        JsonObject position = edit.getAsJsonObject("position");
        return new ChangePosition(position.has("index") ? position.get("index").getAsInt() : null,
                position.has("after") ? position.get("after").getAsString() : null, position.has("before") ? position.get("before").getAsString() : null);
    }

    /** A fixture's edit as a model change; an add after an entry of another type is no position among siblings (etalii.adp spec 074). */
    private static ModelChange readChange(JsonObject edit, FblModel model) {
        if (edit.has("save")) {
            return new ModelChange.Save();
        }
        if (edit.has("set")) {
            JsonObject set = edit.getAsJsonObject("set");
            return new ModelChange.Set(property(set, "element").getAsString(), attributes(property(set, "attributes").getAsJsonObject()));
        }
        if (edit.has("add")) {
            JsonObject add = edit.getAsJsonObject("add");
            String type = property(add, "type").getAsString();
            if (add.has("position") && add.getAsJsonObject("position").has("after") && model != null) {
                FblElement anchor = model.find(add.getAsJsonObject("position").get("after").getAsString());
                if (anchor != null && !anchor.type().equals(type)) {
                    return new ModelChange.AddAfter(type, add.has("attributes") ? attributes(add.getAsJsonObject("attributes")) : new LinkedHashMap<String, Object>(), anchor.id());
                }
            }
            return new ModelChange.Add(
                    property(add, "type").getAsString(),
                    add.has("id") ? add.get("id").getAsString() : null,
                    add.has("attributes") ? attributes(add.getAsJsonObject("attributes")) : new LinkedHashMap<String, Object>(),
                    add.has("parent") && !add.get("parent").isJsonNull() ? add.get("parent").getAsString() : null,
                    add.has("slot") ? add.get("slot").getAsString() : null,
                    position(add));
        }
        if (edit.has("remove")) {
            return new ModelChange.Remove(property(edit.getAsJsonObject("remove"), "element").getAsString());
        }
        if (edit.has("move")) {
            JsonObject move = edit.getAsJsonObject("move");
            return new ModelChange.Move(property(move, "element").getAsString(),
                    move.has("parent") && !move.get("parent").isJsonNull() ? move.get("parent").getAsString() : null, position(move));
        }
        if (edit.has("place")) {
            JsonObject place = edit.getAsJsonObject("place");
            return new ModelChange.Place(property(place, "element").getAsString(), property(place, "x").getAsDouble(), property(place, "y").getAsDouble());
        }
        if (edit.has("setting")) {
            JsonObject setting = edit.getAsJsonObject("setting");
            JsonObject position = setting.has("position") ? setting.getAsJsonObject("position") : null;
            return new ModelChange.Setting(property(setting, "block").getAsString(), property(setting, "key").getAsString(),
                    setting.has("value") ? setting.get("value").getAsString() : null,
                    position == null ? null : new SettingPosition(position.has("index") ? position.get("index").getAsInt() : null,
                            position.has("after") ? position.get("after").getAsString() : null, position.has("before") ? position.get("before").getAsString() : null),
                    setting.has("rename") ? setting.get("rename").getAsString() : null,
                    setting.has("remove") && setting.get("remove").getAsBoolean());
        }
        throw new IllegalStateException("Unknown fixture edit: " + edit + ".");
    }

    private static Map<String, Object> attributes(JsonObject attributes) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> member : attributes.entrySet()) {
            values.put(member.getKey(), value(member.getValue()));
        }
        return values;
    }

    /** A fixture's value as the model holds it: text, a whole number, a number, a boolean, a list of these, a structured value (FBL 0.12 §5.2) of these by name, or null. */
    private static Object value(JsonElement value) {
        if (value.isJsonPrimitive()) {
            JsonPrimitive primitive = value.getAsJsonPrimitive();
            if (primitive.isString()) {
                return primitive.getAsString();
            }
            if (primitive.isBoolean()) {
                return primitive.getAsBoolean();
            }
            // A number written without a fraction or an exponent is a whole number; any other is a double.
            try {
                return Long.parseLong(primitive.getAsString());
            } catch (NumberFormatException e) {
                return primitive.getAsDouble();
            }
        }
        if (value.isJsonArray()) {
            List<Object> items = new ArrayList<>();
            for (JsonElement item : value.getAsJsonArray()) {
                items.add(value(item));
            }
            return items;
        }
        if (value.isJsonObject()) {
            Map<String, Object> record = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> member : value.getAsJsonObject().entrySet()) {
                record.put(member.getKey(), value(member.getValue()));
            }
            return record;
        }
        return null;
    }

    /** A member that has to be there: a fixture without it fails here, by its name. */
    private static JsonElement property(JsonObject object, String name) {
        JsonElement member = object.get(name);
        if (member == null) {
            throw new IllegalStateException("The fixture has no '" + name + "' in " + object + ".");
        }
        return member;
    }

    private static String lines(List<Splice> splices) {
        return splices.stream().map(Splice::toString).collect(Collectors.joining("\n  "));
    }

    /**
     * The read element each of the fixture's elements stands for where the reading holds no element of its id and the
     * binding stores none for it: a fixture must name every element (FBL §15.3), and where FBL reads no id the name is
     * the fixture author's. Such an element is the next one of its type, in document order, whose id is not stored and
     * that no other fixture element stands for. An id a legacy identities file beside the input stores (FBL 0.12 §8.7)
     * is never aliased, so a stored id the library fails to read still fails.
     */
    private static Map<String, String> aliases(JsonObject root, FblModel model, Path folder) {
        Map<String, String> aliases = new LinkedHashMap<>();
        if (model == null || !root.has("read")) {
            return aliases;
        }
        JsonObject read = root.getAsJsonObject("read");
        List<JsonObject> elements = new ArrayList<>();
        for (String property : List.of("elements", "x-binding")) {
            if (read.has(property) && read.get(property).isJsonArray()) {
                read.getAsJsonArray(property).forEach(element -> elements.add(element.getAsJsonObject()));
            }
        }
        Set<String> named = elements.stream().map(element -> property(element, "id").getAsString()).collect(Collectors.toSet());
        Set<String> stored = storedIds(folder);
        Set<String> claimed = new java.util.HashSet<>();
        for (JsonObject element : elements) {
            String id = property(element, "id").getAsString();
            if (model.find(id) != null || stored.contains(id)) {
                continue;
            }
            String type = property(element, "type").getAsString();
            model.elements().stream()
                    .filter(candidate -> candidate.type().equals(type) && !candidate.idIsStored() && !claimed.contains(candidate.id()) && !named.contains(candidate.id()))
                    .findFirst()
                    .ifPresent(stands -> {
                        claimed.add(stands.id());
                        aliases.put(id, stands.id());
                    });
        }
        return aliases;
    }

    /** The ids the legacy identities files beside a fixture's input store. */
    private static Set<String> storedIds(Path folder) {
        Set<String> ids = new java.util.HashSet<>();
        try (Stream<Path> files = Files.list(folder)) {
            for (Path file : files.filter(f -> f.getFileName().toString().endsWith(".identities.json")).toList()) {
                JsonElement identities = JsonParser.parseString(new String(Corpus.bytes(file), UTF_8));
                if (!identities.isJsonArray()) {
                    continue;
                }
                for (JsonElement entry : identities.getAsJsonArray()) {
                    if (entry.isJsonObject() && entry.getAsJsonObject().has("id") && entry.getAsJsonObject().get("id").isJsonPrimitive()) {
                        ids.add(entry.getAsJsonObject().get("id").getAsString());
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return ids;
    }

    /** The keys of a fixture's edit that name an element. */
    private static final Set<String> NAMING_KEYS = Set.of("element", "id", "parent", "after", "before");

    /** A fixture's edit with every element id it names that {@link #aliases} maps replaced by the read element's. */
    private static JsonObject aliased(JsonObject edit, Map<String, String> aliases) {
        if (aliases.isEmpty()) {
            return edit;
        }
        JsonObject copy = edit.deepCopy();
        replace(copy, aliases);
        return copy;
    }

    private static void replace(JsonElement node, Map<String, String> aliases) {
        if (node.isJsonArray()) {
            node.getAsJsonArray().forEach(item -> replace(item, aliases));
            return;
        }
        if (!node.isJsonObject()) {
            return;
        }
        JsonObject object = node.getAsJsonObject();
        for (Map.Entry<String, JsonElement> member : new ArrayList<>(object.entrySet())) {
            JsonElement child = member.getValue();
            if (NAMING_KEYS.contains(member.getKey()) && child.isJsonPrimitive() && child.getAsJsonPrimitive().isString() && aliases.containsKey(child.getAsString())) {
                object.addProperty(member.getKey(), aliases.get(child.getAsString()));
            } else {
                replace(child, aliases);
            }
        }
    }

    private static boolean isRegistration(String name) {
        return name.toLowerCase(Locale.ROOT).endsWith(".adp");
    }

    /**
     * A fixture's subject: a body read through its binding, or a registration (an {@code .adp} input), which opens the
     * body beside it when there is one, read for the registration's origin and resource (FBL 0.10 §8.2, §9.1).
     */
    private static final class Subject {

        /** Which file a step wrote: the input, the body a registration opens, or the legacy layout it keeps positions in. */
        private enum Written { INPUT, BODY, SIDECAR }

        /** The body read: the input, or the one a registration opens; null for a registration that opens none. */
        private final OpenBody body;

        /**
         * The body with the legacy identities its ids are read from (FBL 0.12 §8.6, §8.7), when there are any: a model edit
         * of the body writes the entries it changes there in the same edit, and its undo takes both back.
         */
        private IdentifiedBody identified;

        /** The path of the legacy identities, relative to the folder, as expectFiles and a step's splices name it. */
        private String identitiesName;

        /** Null for a body. */
        private final OpenRegistration registration;

        /** The name of the body a registration opens, relative to its folder; null otherwise. */
        private final String bodyName;

        private final Path folder;

        /** The registration's findings, beside the body's (FBL 0.10 §8.2); empty for a body. */
        private final List<Finding> registrationFindings;

        private final ArrayDeque<Written> done = new ArrayDeque<>();
        private final ArrayDeque<Written> undone = new ArrayDeque<>();

        /** Whether an edit also numbers the placeholders as the post-incident review designer does (DESL 0.2 §5.3.5). */
        boolean numbers;

        /** The reading of a folder subject, which opens no body (FBL §10.3); null otherwise. */
        private FblModel folderReading;

        /**
         * The legacy layout the registration's positions are kept in (FBL §8.7): the binding's {@code legacyLayout} beside
         * the body, when the registration has no {@code layout:} block and the file exists; null otherwise.
         */
        private LegacySidecar sidecar;

        /** The path of the legacy layout, relative to the folder, as a step's splices name it in {@code file}. */
        private String sidecarName;

        private Subject(OpenBody body, OpenRegistration registration, String bodyName, Path folder, List<Finding> registrationFindings) {
            this.body = body;
            this.registration = registration;
            this.bodyName = bodyName;
            this.folder = folder;
            this.registrationFindings = registrationFindings;
        }

        /** The options a fixture's body is read with: the ids, times and types of its tool type, which a binding does not carry. */
        private static FblOptions options(FblBinding binding, String name, boolean knowledge) {
            if (knowledge) {
                return FblOptions.DEFAULT.withFileName(name).withDeriveId(Knowledge::id).withAttributeType(Knowledge::type);
            }
            return FblOptions.DEFAULT.withFileName(name).withDeriveId(NaturalIds.forBinding(binding.name()))
                    .withAttributeType(binding.name().equals("timeline") ? TimelineTypes::of : null)
                    .withTimeAttributes(NaturalIds.timeAttributes(binding.name()));
        }

        static Subject open(byte[] input, String name, FblBinding binding, Path folder, boolean knowledge) {
            if (!isRegistration(name)) {
                return new Subject(OpenBody.open(input, binding, options(binding, name, knowledge)), null, null, folder, List.of());
            }
            OpenRegistration registration = OpenRegistration.open(input, binding.registration());
            RegistrationDocument document = registration.document();
            if (binding.body().isFolder()) {
                // A folder subject's registration sits in the folder it reads (FBL §10.4), file by file (FBL §10.3).
                Subject subject = new Subject(null, registration, null, folder, List.of());
                FblModel read = FolderReading.read(binding, folder.resolve(name).getParent(), options(binding, name, knowledge));
                List<Finding> findings = new ArrayList<>(read.findings());
                findings.addAll(registration.findings(name));
                subject.folderReading = new FblModel(read.elements(), findings, false);
                return subject;
            }
            // Without a body header, the body is the sibling of the registration's base name (FBL §8.2).
            String bodyName = document.body();
            if (bodyName == null) {
                BodyLocation located = BodyLocator.locate(folder.resolve(name), document, binding, folder);
                bodyName = located.exists() && located.path() != null && !located.isFolder() ? located.path().getFileName().toString() : null;
            }
            if (bodyName == null || !Files.isRegularFile(folder.resolve(bodyName))) {
                return new Subject(null, registration, null, folder, List.of());
            }
            String origin = binding.claims().origins().contains(document.origin()) ? document.origin() : null;
            FblOptions options = options(binding, bodyName, knowledge).withOrigin(origin).withResource(document.resource()).withIdentities(document.identityMap())
                    .withView(document.view());
            // Without the registration's identities block, the legacy identities file beside the body (FBL 0.12 §8.7).
            LegacySidecar identities = null;
            String identitiesName = null;
            String legacy = binding.forOrigin(origin).registration().legacyIdentities();
            if (legacy != null && document.identities() == null) {
                Path identitiesPath = LegacySidecar.pathFor(legacy, folder.resolve(bodyName));
                if (Files.isRegularFile(identitiesPath)) {
                    identities = LegacySidecar.open(Corpus.bytes(identitiesPath));
                    identitiesName = folder.toAbsolutePath().normalize().relativize(identitiesPath).toString().replace('\\', '/');
                }
            }
            IdentifiedBody identified = identities == null ? null : IdentifiedBody.open(Corpus.bytes(folder.resolve(bodyName)), binding, options, identities);
            OpenBody body = identified != null ? identified.body() : OpenBody.open(Corpus.bytes(folder.resolve(bodyName)), binding, options);
            Set<String> ids = body.model().elements().stream().map(FblElement::id).collect(Collectors.toSet());
            registration.setKnownIds(ids);
            registration.setShowsNoView(body.model().showsNoView(document.view()));
            List<Finding> findings = new ArrayList<>(document.unknownHeaders(binding.registration().headers(), name));
            findings.addAll(registration.findings(name));
            if (binding.forOrigin(origin).registration().resourceCapture() != null) {
                findings.addAll(document.missingResource(body.model().resources(), name));
            }
            Subject subject = new Subject(body, registration, bodyName, folder, findings);
            subject.identified = identified;
            subject.identitiesName = identitiesName;
            if (identities != null) {
                findings.addAll(identities.identityFindings(IdentifiedBody.kinds(binding), identitiesName));
            }
            String pattern = binding.forOrigin(origin).registration().legacyLayout();
            if (pattern != null && document.layout() == null) {
                Path sidecarPath = LegacySidecar.pathFor(pattern, folder.resolve(bodyName));
                if (Files.isRegularFile(sidecarPath)) {
                    subject.sidecar = LegacySidecar.open(Corpus.bytes(sidecarPath));
                    subject.sidecarName = folder.toAbsolutePath().normalize().relativize(sidecarPath).toString().replace('\\', '/');
                    findings.addAll(subject.sidecar.findings(body.model().selectedView(), ids, subject.sidecarName));
                }
            }
            return subject;
        }

        /** Whether the input is a registration that opened its body, whose model edits go to that body. */
        private boolean opensItsBody() {
            return registration != null && body != null;
        }

        /** The file a change writes: the body a registration opens for a model change, the legacy layout for a placement while it is kept there, else the input. */
        private Written target(ModelChange change) {
            if (opensItsBody() && !(change instanceof ModelChange.Place || change instanceof ModelChange.Identify || change instanceof ModelChange.Setting)) {
                return Written.BODY;
            }
            return sidecar != null && change instanceof ModelChange.Place && !registration.showsNoView() ? Written.SIDECAR : Written.INPUT;
        }

        /** The ids of the body's reading, which a legacy layout's keys are matched with (FBL 0.11 §8.7). */
        private Set<String> ids() {
            return body.model().elements().stream().map(FblElement::id).collect(Collectors.toSet());
        }

        /** That every splice a step lists names the file the step writes (FBL 0.10 §15.3): the body a registration opens by its file, the input by none. */
        void expect(JsonObject step, String label) {
            Written writes = step.has("undo") && step.get("undo").getAsBoolean() ? (done.isEmpty() ? Written.INPUT : done.peek())
                    : step.has("redo") && step.get("redo").getAsBoolean() ? (undone.isEmpty() ? Written.INPUT : undone.peek())
                    : step.has("edit") && step.get("edit").isJsonArray() ? (opensItsBody() ? Written.BODY : Written.INPUT)
                    : step.has("edit") ? target(readChange(step.getAsJsonObject("edit"), model())) : Written.INPUT;
            String expected = writes == Written.BODY ? bodyName : writes == Written.SIDECAR ? sidecarName : null;
            // A model edit of a body with legacy identities writes the entries it changes there too, after the body's splices (FBL 0.12 §8.6).
            String alongside = writes == Written.BODY && identified != null ? identitiesName : null;
            for (JsonElement splice : property(step, "splices").getAsJsonArray()) {
                JsonObject object = splice.getAsJsonObject();
                String file = object.has("file") ? object.get("file").getAsString() : null;
                assertTrue(Objects.equals(file, expected) || (alongside != null && alongside.equals(file)), () -> label + ": a splice names the file '" + file + "', where the step writes "
                        + (expected == null ? "the input" : "'" + expected + "'") + ".");
            }
        }

        /** The bytes of each file expectFiles names after a step: the body a registration opens is the file beside it this runner keeps. */
        void assertFiles(JsonObject files, String label) {
            for (Map.Entry<String, JsonElement> file : files.entrySet()) {
                Path path = folder.resolve(file.getKey()).toAbsolutePath().normalize();
                byte[] actual = bodyName != null && path.equals(folder.resolve(bodyName).toAbsolutePath().normalize()) ? body.bytes()
                        : sidecarName != null && path.equals(folder.resolve(sidecarName).toAbsolutePath().normalize()) ? sidecar.bytes()
                        : identitiesName != null && path.equals(folder.resolve(identitiesName).toAbsolutePath().normalize()) ? identified.identities().bytes() : null;
                assertTrue(actual != null, () -> label + ": expectFiles names '" + file.getKey() + "', which is no file beside the input that it opens.");
                String expected = file.getValue().getAsString();
                assertTrue(Arrays.equals(expected.getBytes(UTF_8), actual),
                        () -> label + ": '" + file.getKey() + "' differs from expectFiles.\nExpected:\n" + expected + "\nActual:\n" + new String(actual, UTF_8));
            }
        }

        /** The input's bytes: the body, or the registration. */
        byte[] bytes() {
            return registration != null ? registration.bytes() : body.bytes();
        }

        /** The body's model, with a registration's findings beside its own; null for a registration that opens no body. */
        FblModel model() {
            if (body == null) {
                return folderReading;
            }
            if (registration == null) {
                return body.model();
            }
            FblModel model = body.model();
            List<Finding> findings = new ArrayList<>(model.findings());
            findings.addAll(registrationFindings);
            return new FblModel(model.elements(), findings, model.unreadable(), model.views(), model.resources());
        }

        /** Plans and applies a transaction of changes to the body as one edit, one step of the history (FBL §6.4). */
        PlanResult changeAll(List<ModelChange> requested) {
            List<ModelChange> changes = new ArrayList<>(numbering(requested));
            changes.addAll(requested);
            PlanResult result = body.changeAll(changes.stream().map(this::withDefaults).toList());
            if (result instanceof PlanResult.Planned) {
                done.push(opensItsBody() ? Written.BODY : Written.INPUT);
                undone.clear();
            }
            return result;
        }

        /** An add with the defaults its tool type gives the attributes it leaves out, as a host fills them in. */
        private ModelChange withDefaults(ModelChange change) {
            if (!(change instanceof ModelChange.Add add) || body == null) {
                return change;
            }
            Map<String, Object> defaults = NaturalIds.addDefaults(body.binding().name(), add.type());
            if (defaults.isEmpty()) {
                return change;
            }
            Map<String, Object> attributes = new LinkedHashMap<>(defaults);
            attributes.putAll(add.attributes());
            return new ModelChange.Add(add.type(), add.id(), attributes, add.parentId());
        }

        /** The changes the designer's numbering makes with an edit of the body; empty for any other tool type. */
        private List<ModelChange> numbering(List<ModelChange> changes) {
            if (!numbers || body == null || registration != null || changes.stream().allMatch(change -> change instanceof ModelChange.Save)) {
                return List.of();
            }
            return PostIncidentReview.numbering(body.model(), body.bytes(), changes);
        }

        PlanResult change(ModelChange original) {
            if (!numbering(List.of(original)).isEmpty()) {
                return changeAll(List.of(original));
            }
            ModelChange change = withDefaults(original);
            Written written = registration == null ? Written.INPUT : target(change);
            PlanResult result;
            if (written == Written.BODY && identified != null) {
                result = both(identified.change(change));
            } else if (written == Written.BODY || registration == null) {
                if (change instanceof ModelChange.Remove remove && !unsets(remove.id()).isEmpty()) {
                    result = removeWith(remove, unsets(remove.id()));
                } else {
                    result = body.change(change);
                }
            } else if (written == Written.SIDECAR) {
                ModelChange.Place place = (ModelChange.Place) change;
                result = sidecar.change(file -> file.planPlace(body.model().selectedView(), place.id(), place.x(), place.y(), ids()));
            } else {
                result = registration.change(change);
            }
            // A write to a block declared history: false is no step of the history (FBL 0.7 §7.1).
            boolean step = !(change instanceof ModelChange.Setting setting) || registration.inHistory(setting.block());
            if (result instanceof PlanResult.Planned && step) {
                done.push(written);
                undone.clear();
            }
            return result;
        }

        /**
         * The keys DISL's default deletion policy clears when an element is removed: every reference to it from an
         * entry that does not go with it. A fixture of a tool type gives a removal as one edit with those splices in
         * it, because to its user it is one gesture; FBL itself only cascades (section 6.2), so the runner supplies the
         * policy as it supplies the derived ids.
         */
        private List<ModelChange.Set> unsets(String id) {
            FblBinding binding = body.binding();
            FblElement removed = body.model().elements().stream().filter(e -> e.id().equals(id)).findFirst().orElse(null);
            if (!NaturalIds.unsetsReferences(binding.name()) || removed == null) {
                return List.of();
            }
            Rule removedRule = binding.allRules().stream().filter(r -> r.name().equals(removed.rule())).findFirst().orElseThrow();
            List<String> cascade = removedRule.remove() != null ? removedRule.remove().cascade() : List.of();
            List<ModelChange.Set> unsets = new ArrayList<>();
            for (FblElement other : body.model().elements()) {
                if (other.id().equals(id) || cascade.contains(other.rule()) || id.equals(other.parentId())) {
                    continue;
                }
                Rule rule = binding.allRules().stream().filter(r -> r.name().equals(other.rule())).findFirst().orElseThrow();
                Map<String, Object> cleared = new LinkedHashMap<>();
                for (Map.Entry<String, AttributeBinding> attribute : rule.attributes().entrySet()) {
                    if (attribute.getValue().reference() != null && attribute.getValue().reference().to().contains(removed.rule())
                            && id.equals(other.attributes().get(attribute.getKey()))) {
                        cleared.put(attribute.getKey(), null);
                    }
                }
                if (!cleared.isEmpty()) {
                    unsets.add(new ModelChange.Set(other.id(), cleared));
                }
            }
            return unsets;
        }

        /** Plans the unsets and the removal against the body as it is, and applies them as one edit. */
        private PlanResult removeWith(ModelChange.Remove remove, List<ModelChange.Set> unsets) {
            List<Splice> splices = new ArrayList<>();
            List<ModelChange> changes = new ArrayList<>(unsets);
            changes.add(remove);
            for (ModelChange change : changes) {
                PlanResult planned = body.plan(change);
                if (!(planned instanceof PlanResult.Planned part)) {
                    return planned;
                }
                splices.addAll(part.edit().splices());
            }
            splices.sort(Comparator.comparingInt(Splice::start));
            Edit edit = new Edit(splices, false);
            body.apply(edit);
            return new PlanResult.Planned(edit);
        }


        /** An edit of a body with legacy identities as one list: the body's splices, then those of the identities file. */
        private static PlanResult both(IdentifiedBody.IdentifiedEdit edit) {
            if (!(edit.body() instanceof PlanResult.Planned planned)) {
                return edit.body();
            }
            List<Splice> splices = new ArrayList<>(planned.edit().splices());
            splices.addAll(edit.identities().splices());
            return new PlanResult.Planned(new Edit(splices));
        }

        List<Splice> undo(String label) {
            Written written = done.isEmpty() ? Written.INPUT : done.pop();
            undone.push(written);
            if (written == Written.BODY && identified != null) {
                IdentifiedBody.IdentifiedUndo result = identified.undo();
                List<Splice> splices = new ArrayList<>(done(result.body(), label));
                splices.addAll(result.identities());
                return splices;
            }
            return done(written == Written.BODY || registration == null ? body.undo(null) : written == Written.SIDECAR ? sidecar.undo() : registration.undo(null), label);
        }

        List<Splice> redo(String label) {
            Written written = undone.isEmpty() ? Written.INPUT : undone.pop();
            done.push(written);
            if (written == Written.BODY && identified != null) {
                IdentifiedBody.IdentifiedUndo result = identified.redo();
                List<Splice> splices = new ArrayList<>(done(result.body(), label));
                splices.addAll(result.identities());
                return splices;
            }
            return done(written == Written.BODY || registration == null ? body.redo(null) : written == Written.SIDECAR ? sidecar.redo() : registration.redo(null), label);
        }

        static List<Splice> done(UndoResult result, String label) {
            if (result instanceof UndoResult.Done done) {
                return done.splices();
            }
            return fail(label + ": refused with '" + (result instanceof UndoResult.Refused refused ? refused.reason() : "") + "'.");
        }
    }
}
