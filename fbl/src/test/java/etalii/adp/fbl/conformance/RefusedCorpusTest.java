package etalii.adp.fbl.conformance;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import etalii.adp.fbl.document.AttributeTypeChecks;
import etalii.adp.fbl.document.FblBinding;
import etalii.adp.fbl.document.FblDocumentLoader;
import etalii.adp.fbl.document.Problem;
import etalii.adp.fbl.document.ProblemSeverity;
import etalii.adp.fbl.support.CausalLoopTypes;
import etalii.adp.fbl.support.Corpus;

/**
 * Every binding of the corpus's {@code refused/} folder is refused when it is loaded (FBL §14.1): each one states in
 * its {@code doc} the step that refuses it, and a library that loads it without an error has missed that step.
 */
class RefusedCorpusTest {

    /** The refused bindings copied when this suite was written: fewer means the enumeration broke. */
    private static final int MINIMUM_REFUSED = 20;

    static List<String> refused() {
        try (Stream<Path> files = Files.list(Corpus.conformance().resolve("refused"))) {
            return files.filter(file -> file.getFileName().toString().endsWith(".fbl")).map(file -> file.getFileName().toString()).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void theRefusedBindingsAreFound() {
        assertTrue(refused().size() >= MINIMUM_REFUSED, "Only " + refused().size() + " refused bindings were found.");
    }

    @ParameterizedTest
    @MethodSource("refused")
    void theBindingIsRefusedWhenItIsLoaded(String name) {
        FblDocumentLoader.Loaded loaded = FblDocumentLoader.load(Corpus.conformance().resolve("refused").resolve(name));
        List<Problem> problems = new ArrayList<>(loaded.problems());
        // FBL 0.11 to 0.18 section 14.1, step 6: what the tool type declares of an attribute is the host's to tell.
        if (loaded.document() != null) {
            for (FblBinding binding : loaded.document().bindings().values()) {
                if (binding.claims().origins().contains(CausalLoopTypes.ORIGIN)) {
                    problems.addAll(AttributeTypeChecks.checkManyAttributes(binding, CausalLoopTypes::many));
                    problems.addAll(AttributeTypeChecks.checkFlagAttributes(binding, CausalLoopTypes::flag));
                }
            }
        }

        assertTrue(problems.stream().anyMatch(p -> p.severity() == ProblemSeverity.ERROR), () -> name + " loads without an error: " + problems);
    }
}
