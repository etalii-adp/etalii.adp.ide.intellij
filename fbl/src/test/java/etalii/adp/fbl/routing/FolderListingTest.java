package etalii.adp.fbl.routing;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import etalii.adp.fbl.document.FblBinding;
import etalii.adp.fbl.document.FblDocumentLoader;
import etalii.adp.fbl.plugin.PersistencePlugin;
import etalii.adp.fbl.plugin.PluginBody;
import etalii.adp.fbl.plugin.PluginPlanRequest;
import etalii.adp.fbl.plugin.PluginPlanResult;
import etalii.adp.fbl.plugin.PluginReadRequest;
import etalii.adp.fbl.plugin.PluginReadResult;
import etalii.adp.fbl.plugin.PluginTemplateRequest;
import etalii.adp.fbl.support.TemporaryFolder;

/** A folder subject's plugin is handed the selected files and, with {@code listing: true}, the folder's listing (FBL 0.26 §10.2). */
class FolderListingTest {

    private static FblBinding binding(boolean listing) {
        String json = """
                { "fbl": "0.28", "bindings": { "f": { "claims": { "registrationOnly": true },
                  "body": { "kind": "folder", "files": [{ "name": "md", "glob": "**/*.md", "family": "lines" }], "ignore": ["skip/**"] %s },
                  "reader": { "plugin": "lister" } } } }""".formatted(listing ? ", \"listing\": true" : "");
        return FblDocumentLoader.load(json.getBytes(UTF_8), null).document().bindings().get("f");
    }

    /** A plugin that keeps what it was asked to read. */
    private static final class Lister implements PersistencePlugin {
        final List<PluginReadRequest> asked = new ArrayList<>();

        @Override
        public String id() {
            return "lister";
        }

        @Override
        public PluginReadResult read(PluginReadRequest request) {
            asked.add(request);
            return new PluginReadResult(List.of(), List.of(), false);
        }

        @Override
        public PluginPlanResult plan(PluginPlanRequest request) {
            throw new UnsupportedOperationException();
        }

        @Override
        public byte[] template(PluginTemplateRequest request) {
            return new byte[0];
        }

        @Override
        public List<String> watch(PluginReadResult last) {
            return List.of();
        }
    }

    @Test
    void theListingNamesFoldersAndTheFilesNoRuleSelects() {
        try (TemporaryFolder folder = new TemporaryFolder()) {
            folder.write("a.md", "# A\n".getBytes(UTF_8));
            folder.write("notes/b.md", "# B\n".getBytes(UTF_8));
            folder.write("notes/image.png", new byte[] {1});
            folder.folder("empty");
            folder.write("skip/c.md", "# C\n".getBytes(UTF_8));
            Lister plugin = new Lister();

            PluginBody.readFolder(binding(true), plugin, folder.root());
            PluginBody.readFolder(binding(false), plugin, folder.root());

            PluginReadRequest listed = plugin.asked.get(0);
            assertEquals(List.of("a.md", "notes/b.md"), listed.files().stream().map(f -> f.relativePath()).toList());
            assertEquals(List.of("empty/", "notes/", "notes/image.png"), listed.listing());
            assertEquals(List.of(), plugin.asked.get(1).listing());
        }
    }
}
