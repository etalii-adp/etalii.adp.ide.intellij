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
 */
public record RegistrationSettings(List<String> headers, boolean createOnFirstPlacement, String resourceCapture, String legacyLayout,
        String legacyIdentities, Map<String, String> resourceByOrigin, List<RegistrationBlockDeclaration> blocks) {

    public static final RegistrationSettings DEFAULT = new RegistrationSettings(List.of(), false, null, null, null, null, List.of());

    public RegistrationSettings {
        headers = List.copyOf(headers);
        resourceByOrigin = resourceByOrigin == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(resourceByOrigin));
        blocks = blocks == null ? List.of() : List.copyOf(blocks);
    }

    public RegistrationSettings(List<String> headers, boolean createOnFirstPlacement, String resourceCapture, String legacyLayout, String legacyIdentities) {
        this(headers, createOnFirstPlacement, resourceCapture, legacyLayout, legacyIdentities, null, List.of());
    }

    public RegistrationSettings(List<String> headers, boolean createOnFirstPlacement, String resourceCapture, String legacyLayout, String legacyIdentities,
            Map<String, String> resourceByOrigin) {
        this(headers, createOnFirstPlacement, resourceCapture, legacyLayout, legacyIdentities, resourceByOrigin, List.of());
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
        return new RegistrationSettings(headers, createOnFirstPlacement, resourceByOrigin.get(origin), legacyLayout, legacyIdentities, null, blocks);
    }
}
