package etalii.adp.fbl.registration;

/** A member of a list a registration block keeps (FBL 0.7 §8.1, DESL 0.2 §5.5): its key and its value. */
public record BlockMember(String key, String value) {
}
