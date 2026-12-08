package etalii.adp.fbl.family.grammar;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;

/** The files beside an FBL document, where a binding's grammar file and the grammars it imports are (FBL 0.9 §4.9). */
public final class BesideFiles {

    private final Path folder;

    private BesideFiles(Path folder) {
        this.folder = folder;
    }

    /** The files of {@code folder}; null when there is no folder, as for a document that came from no file. */
    public static BesideFiles inFolder(Path folder) {
        return folder == null ? null : new BesideFiles(folder);
    }

    boolean exists(String name) {
        return Files.isRegularFile(folder.resolve(name));
    }

    /** The text of a file beside the document, a byte order mark left out. */
    String read(String name) {
        try {
            byte[] bytes = Files.readAllBytes(folder.resolve(name));
            int bom = bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF ? 3 : 0;
            return new String(bytes, bom, bytes.length - bom, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The names, without {@code .lark}, of the grammar files beside the document: what an import may name. */
    Set<String> grammars() {
        Set<String> names = new HashSet<>();
        if (!Files.isDirectory(folder)) {
            return names;
        }
        try (Stream<Path> files = Files.list(folder)) {
            files.map(file -> file.getFileName().toString()).filter(name -> name.endsWith(".lark") && name.length() > ".lark".length())
                    .forEach(name -> names.add(name.substring(0, name.length() - ".lark".length())));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return names;
    }

    /** Where the grammar is read from, so that its relative imports resolve beside it. */
    String sourcePath() {
        return folder.resolve("binding.lark").toString();
    }
}
