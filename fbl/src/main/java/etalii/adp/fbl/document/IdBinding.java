package etalii.adp.fbl.document;

/**
 * Where a rule's id comes from (FBL §5.3): a slot of the entry, or a key of the registration's
 * identities. The other is null. A sidecar id may name the kind its keys are counted and stored in,
 * and the ordinal that tells later holders of one key apart (FBL 0.12 §8.6); each is null without it.
 */
public record IdBinding(Slot from, String sidecarKey, String sidecarKind, String sidecarOrdinal) {

    public IdBinding(Slot from, String sidecarKey) {
        this(from, sidecarKey, null, null);
    }
}
