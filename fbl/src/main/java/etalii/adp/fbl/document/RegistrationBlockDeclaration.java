package etalii.adp.fbl.document;

/**
 * A block of the registration the binding declares (FBL 0.7 §8.1, §8.4): its name, whether its entries stand in the
 * order the user gave ({@code order: "kept"}) or in the ordinal order of their keys, whether its keys are element ids
 * (so an entry for an id the body no longer has is stale, FBL §8.5), and whether a write to it is a step of the history
 * (FBL §7.1).
 */
public record RegistrationBlockDeclaration(String name, boolean kept, boolean keyedByIds, boolean inHistory) {
}
