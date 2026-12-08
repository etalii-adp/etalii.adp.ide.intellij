package etalii.adp.fbl;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Function;

/**
 * The caller's settings for reading and writing one body.
 *
 * @param fileName the body's file name, relative to the subject, for findings
 * @param regexTimeout the bound on one regular expression match (FBL §16)
 * @param maxBodyBytes a body larger than this is unreadable rather than read in part (FBL §16)
 * @param maxEntries a body with more entries than this is unreadable rather than read in part (FBL §16)
 * @param deriveId the DISL id strategy for rules that store no id: returns the derived id, or null to
 *        address the element by its place. Null when the caller has none. FBL defines no derivation
 *        of its own (FBL §5.3)
 * @param registrationHeaders the registration's headers, visible to CEL as {@code registration}
 * @param resource the registration's {@code resource} header (FBL §8.2), or null
 * @param identities the registration's {@code identities} block, for rules with {@code id.sidecar}
 * @param attributeType the type the tool type's specification gives an attribute, by binding type and attribute name
 *     (FBL 0.5 §5.2), or null when the host gives none; a function that answers null for an attribute it does not type
 * @param timeAttributes the attributes the tool type gives a date or date-time type, as {@code rule.attribute}, which FBL
 *     §6.3 asks of the host: a value written for one is plain where YAML would otherwise read it as a timestamp
 * @param origin the reading the body is read for (FBL 0.10 §5.1, §9.1): the registration's origin, or null for a reading
 *     that names none, which reads every rule
 * @param many whether the tool type's specification gives an attribute of an element type {@code many}, by binding type
 *     and attribute name (FBL 0.7 §4.6), or null when the host gives none: a word slot of such an attribute holds every
 *     word of its group that matches
 * @param unreadableTypes the binding types the tool type's specification maps as unreadable (DESL 5.2): an entry a rule of
 *     such a type takes is an unreadable entry, reported and kept, and nothing nested in it is looked into
 * @param view the registration's {@code view} header (FBL §9.3): which view of the body the reading shows, matched ignoring
 *     the case of ASCII letters; null for the first view in document order. A header that names no view shows none (FBL 0.11)
 */
public record FblOptions(
        String fileName,
        Duration regexTimeout,
        int maxBodyBytes,
        int maxEntries,
        Function<IdRequest, String> deriveId,
        Map<String, String> registrationHeaders,
        String resource,
        Map<String, String> identities,
        BiFunction<String, String, String> attributeType,
        Set<String> timeAttributes,
        String origin,
        BiPredicate<String, String> many,
        Set<String> unreadableTypes,
        String view) {

    public FblOptions(String fileName, Duration regexTimeout, int maxBodyBytes, int maxEntries, Function<IdRequest, String> deriveId,
            Map<String, String> registrationHeaders, String resource, Map<String, String> identities, BiFunction<String, String, String> attributeType,
            Set<String> timeAttributes, String origin, BiPredicate<String, String> many, Set<String> unreadableTypes) {
        this(fileName, regexTimeout, maxBodyBytes, maxEntries, deriveId, registrationHeaders, resource, identities, attributeType, timeAttributes, origin, many,
                unreadableTypes, null);
    }

    public FblOptions {
        unreadableTypes = unreadableTypes == null ? Set.of() : Set.copyOf(unreadableTypes);
    }

    public FblOptions(String fileName, Duration regexTimeout, int maxBodyBytes, int maxEntries, Function<IdRequest, String> deriveId,
            Map<String, String> registrationHeaders, String resource, Map<String, String> identities, BiFunction<String, String, String> attributeType,
            Set<String> timeAttributes, String origin) {
        this(fileName, regexTimeout, maxBodyBytes, maxEntries, deriveId, registrationHeaders, resource, identities, attributeType, timeAttributes, origin, null, Set.of());
    }

    public static final FblOptions DEFAULT = new FblOptions("body", Duration.ofMillis(250), 32 * 1024 * 1024, 500_000, null, Map.of(), null, Map.of(), null, Set.of(), null);

    public FblOptions withFileName(String value) {
        return new FblOptions(value, regexTimeout, maxBodyBytes, maxEntries, deriveId, registrationHeaders, resource, identities, attributeType, timeAttributes, origin, many, unreadableTypes, view);
    }

    public FblOptions withRegexTimeout(Duration value) {
        return new FblOptions(fileName, value, maxBodyBytes, maxEntries, deriveId, registrationHeaders, resource, identities, attributeType, timeAttributes, origin, many, unreadableTypes, view);
    }

    public FblOptions withMaxBodyBytes(int value) {
        return new FblOptions(fileName, regexTimeout, value, maxEntries, deriveId, registrationHeaders, resource, identities, attributeType, timeAttributes, origin, many, unreadableTypes, view);
    }

    public FblOptions withMaxEntries(int value) {
        return new FblOptions(fileName, regexTimeout, maxBodyBytes, value, deriveId, registrationHeaders, resource, identities, attributeType, timeAttributes, origin, many, unreadableTypes, view);
    }

    public FblOptions withDeriveId(Function<IdRequest, String> value) {
        return new FblOptions(fileName, regexTimeout, maxBodyBytes, maxEntries, value, registrationHeaders, resource, identities, attributeType, timeAttributes, origin, many, unreadableTypes, view);
    }

    public FblOptions withRegistrationHeaders(Map<String, String> value) {
        return new FblOptions(fileName, regexTimeout, maxBodyBytes, maxEntries, deriveId, value, resource, identities, attributeType, timeAttributes, origin, many, unreadableTypes, view);
    }

    public FblOptions withResource(String value) {
        return new FblOptions(fileName, regexTimeout, maxBodyBytes, maxEntries, deriveId, registrationHeaders, value, identities, attributeType, timeAttributes, origin, many, unreadableTypes, view);
    }

    public FblOptions withIdentities(Map<String, String> value) {
        return new FblOptions(fileName, regexTimeout, maxBodyBytes, maxEntries, deriveId, registrationHeaders, resource, value, attributeType, timeAttributes, origin, many, unreadableTypes, view);
    }

    public FblOptions withAttributeType(BiFunction<String, String, String> value) {
        return new FblOptions(fileName, regexTimeout, maxBodyBytes, maxEntries, deriveId, registrationHeaders, resource, identities, value, timeAttributes, origin, many, unreadableTypes, view);
    }

    public FblOptions withTimeAttributes(Set<String> value) {
        return new FblOptions(fileName, regexTimeout, maxBodyBytes, maxEntries, deriveId, registrationHeaders, resource, identities, attributeType, value, origin, many, unreadableTypes, view);
    }

    public FblOptions withOrigin(String value) {
        return new FblOptions(fileName, regexTimeout, maxBodyBytes, maxEntries, deriveId, registrationHeaders, resource, identities, attributeType, timeAttributes, value, many, unreadableTypes, view);
    }

    public FblOptions withMany(BiPredicate<String, String> value) {
        return new FblOptions(fileName, regexTimeout, maxBodyBytes, maxEntries, deriveId, registrationHeaders, resource, identities, attributeType, timeAttributes, origin, value, unreadableTypes, view);
    }

    public FblOptions withView(String value) {
        return new FblOptions(fileName, regexTimeout, maxBodyBytes, maxEntries, deriveId, registrationHeaders, resource, identities, attributeType, timeAttributes, origin, many, unreadableTypes, value);
    }

    public FblOptions withUnreadableTypes(Set<String> value) {
        return new FblOptions(fileName, regexTimeout, maxBodyBytes, maxEntries, deriveId, registrationHeaders, resource, identities, attributeType, timeAttributes, origin, many, value, view);
    }

    /** Whether the attribute {@code attribute} of the type {@code elementType} holds many values (FBL 0.7 §4.6). */
    public boolean isMany(String elementType, String attribute) {
        return many != null && many.test(elementType, attribute);
    }
}
