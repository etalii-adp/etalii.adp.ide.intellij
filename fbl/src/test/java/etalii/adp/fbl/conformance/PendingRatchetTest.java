package etalii.adp.fbl.conformance;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import etalii.adp.fbl.support.PendingTests;

/**
 * The list of tests that do not pass yet (etalii.adp spec 108, contracts/pending-ratchet.md) says of each what it waits
 * on: the FBL construct, the version that added it and the section that defines it. {@link PendingTests} judges the
 * tests themselves; this checks the list.
 */
class PendingRatchetTest {

    private static final Pattern ID = Pattern.compile("[A-Z][A-Za-z0-9]*Test#[A-Za-z0-9_]+\\(.*\\)");
    private static final Pattern VERSION = Pattern.compile("0\\.[0-9]+");
    private static final Pattern SECTION = Pattern.compile("[0-9]+(\\.[0-9]+)*");

    @Test
    void everyPendingTestSaysWhatItWaitsOn() {
        List<String> problems = new ArrayList<>();
        for (Map.Entry<String, PendingTests.Entry> pending : PendingTests.pending().entrySet()) {
            String id = pending.getKey();
            PendingTests.Entry entry = pending.getValue();
            if (!ID.matcher(id).matches()) {
                problems.add(id + ": not a test id");
            }
            if (entry.construct() == null || entry.construct().isBlank()) {
                problems.add(id + ": no construct");
            }
            if (entry.fbl() == null || !VERSION.matcher(entry.fbl()).matches()) {
                problems.add(id + ": no FBL version");
            }
            if (entry.section() == null || !SECTION.matcher(entry.section()).matches()) {
                problems.add(id + ": no section");
            }
        }
        assertEquals(List.of(), problems);
    }
}
