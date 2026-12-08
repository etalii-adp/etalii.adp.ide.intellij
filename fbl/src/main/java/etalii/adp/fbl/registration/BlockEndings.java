package etalii.adp.fbl.registration;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import etalii.adp.fbl.Splice;
import etalii.adp.fbl.SpliceOperation;
import etalii.adp.fbl.text.BodyText;
import etalii.adp.fbl.text.Span;
import etalii.adp.fbl.text.TextLine;

/**
 * The line endings of a block written to under {@code registration.newline} (FBL 0.21 §8.4): every line the write adds
 * ends with that ending, and every other line of the block that ends otherwise gets a {@code replace-value} of its
 * ending in the same edit. A line the edit removes is not rewritten, and no line outside the block is touched.
 */
final class BlockEndings {

    private BlockEndings() {
    }

    /**
     * @param block   the block as it is read before the write, or null when the write creates it
     * @param newline the binding's ending, or null to leave the splices as they are
     */
    static List<Splice> apply(List<Splice> splices, BodyText text, RegistrationBlock block, String newline) {
        if (newline == null || splices.isEmpty()) {
            return splices;
        }
        List<Splice> written = new ArrayList<>();
        for (Splice splice : splices) {
            written.add(new Splice(splice.operation(), splice.start(), splice.end(), splice.text().replace("\r\n", "\n").replace("\n", newline)));
        }
        if (block != null) {
            for (TextLine line : text.lines()) {
                if (line.start() < block.span().start() || line.start() >= block.span().end() || line.ending().isEmpty() || line.ending().equals(newline)) {
                    continue;
                }
                Span whole = new Span(line.start(), line.end());
                boolean removed = splices.stream().anyMatch(s -> s.start() < s.end() && s.start() <= whole.start() && whole.end() <= s.end());
                if (!removed) {
                    written.add(new Splice(SpliceOperation.REPLACE_VALUE, line.contentEnd(), line.end(), newline));
                }
            }
        }
        // By start, a zero-width insertion before a replacement at the same offset, otherwise in the order planned.
        written.sort(Comparator.comparingInt(Splice::start).thenComparingInt(splice -> splice.start() == splice.end() ? 0 : 1));
        return written;
    }
}
