package etalii.adp.fbl.document;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a binding says about its registrations (FBL §8). What it does not state is null, false or empty.
 *
 * @param resourceByOrigin {@code registration.resource.byOrigin} (FBL 0.10 §8.2): the capture each origin's reading selects
 *     its resource by, null for an origin that selects none; null when the binding gives one {@code resourceCapture} for all
 * @param anchorLayout {@code registration.layoutPoint: "anchor"} (FBL 0.20 §8.3): a layout entry holds the point the element's
 *     placement anchor names, which the host knows, rather than its top-left corner
 * @param newline {@code registration.newline} (FBL 0.21 §8.4): the ending every line of a block written to ends with,
 *     {@code "\r\n"} or {@code "\n"}; null to take the registration's own
 */
public record RegistrationSettings(List<String> headers, boolean createOnFirstPlacement, String resourceCapture, String legacyLayout,
        String legacyIdentities, Map<String, String> resourceByOrigin, List<RegistrationBlockDeclaration> blocks, boolean anchorLayout, String newline) {

    public static final RegistrationSettings DEFAULT = new RegistrationSettings(List.of(), false, null, null, null, null, List.of(), false, null);

    public RegistrationSettings {
        headers = List.copyOf(headers);
        resourceByOrigin = resourceByOrigin == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(resourceByOrigin));
        blocks = blocks == null ? List.of() : List.copyOf(blocks);
    }

    public RegistrationSettings(List<String> headers, boolean createOnFirstPlacement, String resourceCapture, String legacyLayout, String legacyIdentities) {
        this(headers, createOnFirstPlacement, resourceCapture, legacyLayout, legacyIdentities, null, List.of(), false, null);
    }

    public RegistrationSettings(List<String> headers, boolean createOnFirstPlacement, String resourceCapture, String legacyLayout, String legacyIdentities,
            Map<String, String> resourceByOrigin) {
        this(headers, createOnFirstPlacement, resourceCapture, legacyLayout, legacyIdentities, resourceByOrigin, List.of(), false, null);
    }

    /** The declared block {@code name}, or null. */
    public RegistrationBlockDeclaration block(String name) {
        return blocks.stream().filter(block -> block.name().equals(name)).findFirst().orElse(null);
    }

    /** These settings as the reading of {@code origin} sees them: its own resource capture, or none (FBL 0.10 §8.2). */
    public RegistrationSettings forOrigin(String origin) {
        if (resourceByOrigin == null) {
            return this;
        }
        return new RegistrationSettings(headers, createOnFirstPlacement, resourceByOrigin.get(origin), legacyLayout, legacyIdentities, null, blocks, anchorLayout, newline);
    }
}
