package etalii.adp.fbl.registration;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import etalii.adp.fbl.document.RegistrationSettings;
import etalii.adp.fbl.plan.ModelChange;

/**
 * {@code registration.newline} (FBL 0.21 §8.4): a write to a block ends every line of that block with the binding's
 * ending, the lines it writes and the others, and leaves every other line of the registration as it is.
 */
class BlockNewlineTest {

    private static RegistrationSettings crlf() {
        return new RegistrationSettings(List.of(), false, null, null, null, null, List.of(), false, "\r\n");
    }

    @Test
    void aWriteToTheLayoutEndsEveryLineOfItWithTheBindingsEnding() {
        OpenRegistration registration = OpenRegistration.open("helm/chart\nlayout:\n  a: 1 2\n  b: 3 4\nidentities:\n  k: a\n".getBytes(UTF_8), crlf());

        registration.change(new ModelChange.Place("c", 5, 6));

        assertEquals("helm/chart\nlayout:\r\n  a: 1 2\r\n  b: 3 4\r\n  c: 5 6\r\nidentities:\n  k: a\n", new String(registration.bytes(), UTF_8));
        assertTrue(registration.undo() != null);
        assertEquals("helm/chart\nlayout:\n  a: 1 2\n  b: 3 4\nidentities:\n  k: a\n", new String(registration.bytes(), UTF_8));
    }

    @Test
    void aBlockTheWriteCreatesIsWrittenWithTheBindingsEnding() {
        OpenRegistration registration = OpenRegistration.open("helm/chart\n".getBytes(UTF_8), crlf());

        registration.change(new ModelChange.Place("a", 1, 2));

        assertEquals("helm/chart\nlayout:\r\n  a: 1 2\r\n", new String(registration.bytes(), UTF_8));
    }
}
