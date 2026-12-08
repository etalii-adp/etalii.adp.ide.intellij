package etalii.adp.fbl.plan;

/**
 * Where an add or a move puts an element among its siblings (FBL §11.2): at {@code index} among them as they are
 * without it, or directly after or before the sibling with the id {@code after} or {@code before}. Only one is given.
 */
public record ChangePosition(Integer index, String after, String before) {

    public static ChangePosition at(int index) {
        return new ChangePosition(index, null, null);
    }
}
