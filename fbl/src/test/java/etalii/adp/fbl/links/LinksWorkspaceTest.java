package etalii.adp.fbl.links;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import etalii.adp.fbl.FblElement;
import etalii.adp.fbl.FblModel;
import etalii.adp.fbl.document.FblBinding;
import etalii.adp.fbl.document.FblDocumentLoader;
import etalii.adp.fbl.document.ProblemSeverity;
import etalii.adp.fbl.history.OpenBody;
import etalii.adp.fbl.links.LinkWorkspace.HeldLink;
import etalii.adp.fbl.links.LinkWorkspace.IndexedDocument;
import etalii.adp.fbl.links.LinkWorkspace.IndexedElement;
import etalii.adp.fbl.links.LinkWorkspace.Resolution;
import etalii.adp.fbl.rule.TreeEntry;
import etalii.adp.fbl.rule.TreeFamily;
import etalii.adp.fbl.rule.TreeValue;
import etalii.adp.fbl.rule.ValueKind;
import etalii.adp.fbl.support.Corpus;

/**
 * The conformance fixture of FBL 0.23 §17, {@code specifications/fbl/fixtures/links-workspace/} of etalii.adp (spec
 * 089): its folder is one workspace, and every link its documents hold resolves, or is reported, and is rewritten by
 * load-time validation as {@code conformance.json} says. A timeline and a dependency graph are read through a yaml
 * binding that names their document id, which this library reads; a knowledge file and a mind map are read directly,
 * as their definitions describe them, so that the index does not depend on a tool type it is used to test. The
 * counterpart of VS Code's {@code linksWorkspace.test.ts}.
 */
class LinksWorkspaceTest {

    private static final Path ROOT = Corpus.conformance().resolve("fixtures/links-workspace");

    private static final JsonObject CONFORMANCE = JsonParser.parseString(new String(Corpus.bytes(ROOT.resolve("conformance.json")), UTF_8)).getAsJsonObject();

    private static final FblBinding DIAGRAM = binding("{ \"fbl\": \"0.23\", \"bindings\": { \"t\": { \"claims\": { \"extensions\": [\".tml\", \".dgr\"] }, \"body\": { \"kind\": \"file\", \"family\": \"yaml\" },"
            + " \"reader\": \"declared\", \"document\": { \"id\": { \"key\": \"id\" } },"
            + " \"elements\": [ { \"name\": \"element\", \"type\": \"Element\", \"at\": \"/elements/*\", \"id\": { \"from\": { \"key\": \"id\" } },"
            + " \"attributes\": { \"label\": { \"key\": \"label\" }, \"link\": { \"key\": \"link\" } } } ] } } }");

    /** A body read only for its tree: its root, as a knowledge file is read directly. */
    private static final FblBinding TREE = binding("{ \"fbl\": \"0.23\", \"bindings\": { \"t\": { \"claims\": { \"extensions\": [\".yaml\"] }, \"body\": { \"kind\": \"file\", \"family\": \"yaml\" },"
            + " \"reader\": \"declared\", \"elements\": [ { \"name\": \"row\", \"type\": \"Row\", \"at\": \"/rows/*\", \"id\": { \"from\": { \"key\": \"id\" } } } ] } } }");

    private static FblBinding binding(String json) {
        FblDocumentLoader.Loaded loaded = FblDocumentLoader.load(json.getBytes(UTF_8), null);
        assertFalse(loaded.problems().stream().anyMatch(p -> p.severity() == ProblemSeverity.ERROR), loaded.problems().toString());
        return loaded.document().bindings().get("t");
    }

    /** A path as the workspace keeps it: with forward slashes. */
    private static String pathOf(Path file) {
        return file.toString().replace('\\', '/');
    }

    /** A timeline or a dependency graph: its elements named by {@code label}, and the {@code link} of a linked one. */
    private static IndexedDocument diagram(Path file) {
        FblModel model = OpenBody.open(Corpus.bytes(file), DIAGRAM).model();
        assertFalse(model.unreadable(), file.toString());
        List<IndexedElement> elements = new ArrayList<>();
        List<HeldLink> links = new ArrayList<>();
        for (FblElement element : model.elements()) {
            if (element.isRelation() || element.parentId() != null) {
                continue;
            }
            Object label = element.attributes().get("label");
            elements.add(new IndexedElement(element.writtenId() != null ? element.writtenId() : element.id(), List.of(List.of("label", label == null ? "" : String.valueOf(label)))));
            if (element.attributes().get("link") instanceof String link) {
                links.add(new HeldLink(element.id(), link));
            }
        }
        return new IndexedDocument(pathOf(file), model.documentId(), "label", elements, links);
    }

    /** A yaml value as plain data: a mapping as a map, a sequence as a list, a scalar as its text. */
    private static Object plain(TreeValue value) {
        if (value.kind() == ValueKind.MAPPING) {
            Map<String, Object> map = new LinkedHashMap<>();
            for (TreeEntry entry : value.entries()) {
                map.put(entry.name(), plain(entry.value()));
            }
            return map;
        }
        if (value.kind() == ValueKind.SEQUENCE) {
            List<Object> list = new ArrayList<>();
            for (TreeEntry entry : value.entries()) {
                list.add(plain(entry.value()));
            }
            return list;
        }
        return value.text();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Object value) {
        return value instanceof List<?> list ? (List<Map<String, Object>>) list : List.of();
    }

    /** A knowledge file: its rows named by the title property, and the links its relations and their cells hold. */
    @SuppressWarnings("unchecked")
    private static IndexedDocument knowledge(Path file) {
        OpenBody body = OpenBody.open(Corpus.bytes(file), TREE);
        Map<String, Object> root = (Map<String, Object>) plain(((TreeFamily) body.reading().family()).root().value());
        List<Map<String, Object>> properties = list(root.get("properties"));
        List<HeldLink> links = new ArrayList<>();
        List<IndexedElement> elements = new ArrayList<>();
        for (Map<String, Object> row : list(root.get("rows"))) {
            List<List<String>> attributes = new ArrayList<>();
            for (Map<String, Object> cell : list(row.get("cells"))) {
                String name = properties.stream().filter(p -> p.get("id").equals(cell.get("property"))).map(p -> (String) p.get("name")).findFirst().orElse(null);
                if (name != null && cell.get("text") != null) {
                    attributes.add(List.of(name, String.valueOf(cell.get("text"))));
                }
                for (Map<String, Object> item : list(cell.get("rows"))) {
                    if (item.get("row") instanceof String link && link.startsWith("$")) {
                        links.add(new HeldLink(row.get("id") + "/" + cell.get("property"), link));
                    }
                }
            }
            elements.add(new IndexedElement((String) row.get("id"), attributes));
        }
        for (Map<String, Object> property : properties) {
            if (property.get("target") instanceof String target && target.startsWith("$")) {
                links.add(new HeldLink((String) property.get("id"), target));
            }
        }
        String title = properties.stream().filter(p -> "true".equals(p.get("title"))).map(p -> (String) p.get("name")).findFirst().orElse(null);
        return new IndexedDocument(pathOf(file), (String) root.get("id"), title, elements, links);
    }

    private static final Pattern NODE = Pattern.compile("<node TEXT=\"([^\"]*)\" ID=\"([^\"]*)\"");
    private static final Pattern ATTRIBUTE = Pattern.compile("<attribute NAME=\"([^\"]*)\" VALUE=\"([^\"]*)\"");

    /** A mind map: the central topic's {@code adp-id}, every node by its {@code TEXT}, and each node's {@code adp-link} (mindmap.md, section 3.8). */
    private static IndexedDocument mindmap(Path file) {
        List<IndexedElement> elements = new ArrayList<>();
        List<HeldLink> links = new ArrayList<>();
        String documentId = null;
        String node = null;
        for (String line : new String(Corpus.bytes(file), UTF_8).split("\r?\n")) {
            Matcher opened = NODE.matcher(line);
            if (opened.find()) {
                node = opened.group(2);
                elements.add(new IndexedElement(node, List.of(List.of("text", opened.group(1)))));
            }
            Matcher attribute = ATTRIBUTE.matcher(line);
            if (attribute.find()) {
                if (attribute.group(1).equals("adp-id") && documentId == null) {
                    documentId = attribute.group(2);
                }
                if (attribute.group(1).equals("adp-link") && node != null) {
                    links.add(new HeldLink(node, attribute.group(2)));
                }
            }
        }
        return new IndexedDocument(pathOf(file), documentId, "text", elements, links);
    }

    private static LinkWorkspace theWorkspace() {
        List<IndexedDocument> documents = new ArrayList<>();
        try (Stream<Path> files = Files.walk(ROOT)) {
            for (Path file : files.filter(Files::isRegularFile).sorted().toList()) {
                String name = file.getFileName().toString();
                if (name.endsWith(".tml") || name.endsWith(".dgr")) {
                    documents.add(diagram(file));
                } else if (name.endsWith(".yaml")) {
                    documents.add(knowledge(file));
                } else if (name.endsWith(".mm")) {
                    documents.add(mindmap(file));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return new LinkWorkspace(pathOf(ROOT), documents);
    }

    private static String string(JsonObject object, String name) {
        JsonElement value = object.get(name);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }

    static Stream<String> links() {
        List<String> labels = new ArrayList<>();
        for (JsonElement entry : CONFORMANCE.getAsJsonArray("links")) {
            JsonObject link = entry.getAsJsonObject();
            labels.add(string(link, "in") + " at " + string(link, "at"));
        }
        return labels.stream();
    }

    @Test
    void onlyTheDocumentsTheFixtureListsReadWithoutAnId() {
        LinkWorkspace workspace = theWorkspace();
        Set<String> without = new TreeSet<>(workspace.documents().stream().filter(d -> d.documentId() == null).map(d -> workspace.display(d.path())).toList());
        Set<String> listed = new TreeSet<>();
        CONFORMANCE.getAsJsonArray("withoutId").forEach(path -> listed.add(path.getAsString()));
        assertEquals(listed, without);
    }

    @Test
    void everyLinkTheFixtureListsIsHeldAndNoOther() {
        LinkWorkspace workspace = theWorkspace();
        Set<String> held = new TreeSet<>();
        for (IndexedDocument document : workspace.documents()) {
            for (HeldLink link : document.links()) {
                held.add(workspace.display(document.path()) + " at " + link.holder() + ": " + link.text());
            }
        }
        Set<String> listed = new TreeSet<>();
        for (JsonElement entry : CONFORMANCE.getAsJsonArray("links")) {
            JsonObject link = entry.getAsJsonObject();
            listed.add(string(link, "in") + " at " + string(link, "at") + ": " + string(link, "link"));
        }
        assertEquals(listed, held);
    }

    @ParameterizedTest
    @MethodSource("links")
    void theLinkResolvesOrIsReportedAsTheFixtureSays(String label) {
        LinkWorkspace workspace = theWorkspace();
        JsonObject entry = null;
        for (JsonElement candidate : CONFORMANCE.getAsJsonArray("links")) {
            JsonObject link = candidate.getAsJsonObject();
            if ((string(link, "in") + " at " + string(link, "at")).equals(label)) {
                entry = link;
            }
        }
        assertNotNull(entry, label);
        Resolution resolution = workspace.resolve(string(entry, "link"));
        String why = label + ": " + string(entry, "case");
        if (string(entry, "finding") != null) {
            assertNotNull(resolution.finding(), why);
            assertEquals(string(entry, "finding"), resolution.finding().code(), why);
            if (entry.has("candidates")) {
                List<String> candidates = new ArrayList<>();
                entry.getAsJsonArray("candidates").forEach(path -> candidates.add(path.getAsString()));
                assertEquals(candidates, resolution.finding().candidates().stream().map(workspace::display).toList(), why);
            }
        } else {
            assertNull(resolution.finding(), () -> why + ": " + resolution.finding().message());
            assertEquals(string(entry, "target"), workspace.display(resolution.resolved().path()), why);
            assertEquals(string(entry, "element"), resolution.resolved().link().element() == null ? null : resolution.resolved().link().element().id(), why);
            assertEquals(string(entry, "after"), resolution.resolved().refreshed().text(), why);
        }
    }

    @Test
    void theBacklinksOfARowAreFoundInEveryKindOfDocument() {
        LinkWorkspace workspace = theWorkspace();
        Set<String> from = new TreeSet<>(workspace.backlinks(pathOf(ROOT.resolve("knowledge/provinces.yaml")), "nh").stream().map(b -> workspace.display(b.path())).toList());
        assertTrue(from.contains("plan/release.tml"), from.toString());
        assertTrue(from.contains("teams/services.dgr"), from.toString());
        assertTrue(from.stream().anyMatch(path -> path.startsWith("knowledge/")), from.toString());
    }
}
