package etalii.adp.fbl.document;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

/** {@code registration.layoutPoint} (FBL 0.20 §8.3) and {@code registration.newline} (FBL 0.21 §8.4) are read, and reported as read. */
class LayoutPointTest {

    private static FblDocumentLoader.Loaded load(String registration) {
        String json = "{ \"fbl\": \"0.21\", \"bindings\": { \"t\": { \"claims\": { \"extensions\": [\".t\"] }, \"body\": { \"kind\": \"file\", \"family\": \"yaml\" },"
                + " \"reader\": \"declared\", \"registration\": " + registration + ", \"elements\": [ { \"name\": \"e\", \"type\": \"E\", \"at\": \"/items/*\" } ] } } }";
        return FblDocumentLoader.load(json.getBytes(UTF_8), null);
    }

    @Test
    void anAnchorLayoutAndACrlfNewlineAreRead() {
        FblDocumentLoader.Loaded loaded = load("{ \"layoutPoint\": \"anchor\", \"newline\": \"crlf\" }");

        // Only the version warning: the library reads FBL 0.6 as a whole, and every construct of these two.
        assertEquals(List.of(), loaded.problems().stream().filter(p -> !Constructs.NEWER_VERSION.equals(p.code())).toList());
        RegistrationSettings settings = loaded.document().bindings().get("t").registration();
        assertTrue(settings.anchorLayout());
        assertEquals("\r\n", settings.newline());
    }

    @Test
    void aCornerLayoutAndNoNewlineAreTheDefaults() {
        RegistrationSettings settings = load("{ \"layoutPoint\": \"corner\" }").document().bindings().get("t").registration();

        assertFalse(settings.anchorLayout());
        assertEquals(null, settings.newline());
    }
}
