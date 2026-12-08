package etalii.adp.fbl.plan;

/**
 * Where an entry of a {@code kept} block goes (FBL 0.7 §8.4, §15.3): at {@code index} among the block's entries as they
 * are without it, or directly after or before the entry with the key {@code after} or {@code before}.
 */
public record SettingPosition(Integer index, String after, String before) {
}
