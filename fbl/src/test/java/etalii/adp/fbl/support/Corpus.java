package etalii.adp.fbl.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** The files under {@code fbl/testdata}, read as bytes: the conformance corpus, the real files and the lists beside them. */
public final class Corpus {

    private Corpus() {
    }

    /** {@code fbl/testdata}, from the system property the build sets. */
    public static Path root() {
        return Path.of(System.getProperty("adp.fbl.testdata", "testdata"));
    }

    /** The bindings, grammars, fixtures, refused bindings and registrations copied from {@code specifications/fbl/} in etalii.adp at one commit. */
    public static Path conformance() {
        return root().resolve("conformance");
    }

    /** The bindings, grammars and example documents that ADP's tool definitions name, copied at the corpus's commit (etalii.adp spec 108). */
    public static Path definitions() {
        return root().resolve("definitions");
    }

    /** Every copy under {@code fbl/testdata} that a {@code SHA256SUMS} records: the corpus and the definitions' bindings. */
    public static List<Path> conformanceCorpora() {
        return List.of(conformance(), definitions());
    }

    /**
     * A binding reference written in a file of the corpus, made to name the copy. The corpus stands at
     * {@code specifications/fbl/} of etalii.adp, so a reference that leaves it, such as a fixture's
     * {@code ../../../../definitions/designers/knowledge.fbl#yaml}, names a file of etalii.adp that this repository keeps
     * under {@code definitions/etalii.adp/}; any other reference is returned as written.
     */
    public static String reference(String reference, Path referrer) {
        int hash = reference.lastIndexOf('#');
        String file = hash < 0 ? reference : reference.substring(0, hash);
        if (file.isEmpty()) {
            return reference;
        }
        Path corpus = conformance().toAbsolutePath().normalize();
        Path from = referrer.toAbsolutePath().normalize().getParent();
        Path inAdp = Path.of("specifications", "fbl").resolve(corpus.relativize(from)).resolve(file).normalize();
        if (inAdp.startsWith(Path.of("specifications", "fbl")) || inAdp.startsWith("..")) {
            return reference;
        }
        return definitions().resolve("etalii.adp").resolve(inAdp).toAbsolutePath().normalize() + (hash < 0 ? "" : reference.substring(hash));
    }

    /** The bytes of a file, by its path under {@code fbl/testdata} with {@code /} between the segments. */
    public static byte[] bytes(String relative) {
        return bytes(root().resolve(relative));
    }

    public static byte[] bytes(Path file) {
        try {
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Every regular file under a folder, as paths relative to it with {@code /} between the segments, in ordinal order. */
    public static List<String> files(Path folder) {
        if (!Files.isDirectory(folder)) {
            return List.of();
        }
        try (Stream<Path> paths = Files.walk(folder)) {
            return paths.filter(Files::isRegularFile).map(p -> folder.relativize(p).toString().replace('\\', '/'))
                    .sorted(Comparator.naturalOrder()).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
