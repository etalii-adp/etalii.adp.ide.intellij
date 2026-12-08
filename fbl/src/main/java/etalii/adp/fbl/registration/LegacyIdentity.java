package etalii.adp.fbl.registration;

/**
 * An entry of a legacy identities file (FBL 0.12 §8.7): an element's id, the {@code sidecar.kind} of its rule and the key
 * section 8.6 makes for it, its ordinal included; {@code kind} is null for a rule that declares none.
 */
public record LegacyIdentity(String id, String kind, String key) {
}
