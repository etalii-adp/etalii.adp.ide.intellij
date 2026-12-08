package etalii.adp.fbl.support;

import java.util.Map;

/**
 * What the causal loop diagram's specification (etalii-adp/etalii.adp {@code definitions/diagrams/causal-loop-diagram.dis},
 * its metamodel's types) declares of the attributes the refused corpus binds, which a binding does not carry and FBL
 * §14.1 step 6 asks of the host. The corpus copied here holds no specification, so they are written out, as
 * {@link TimelineTypes} writes out the timeline's.
 */
public final class CausalLoopTypes {

    /** The origin a binding names when it is read for the causal loop diagram. */
    public static final String ORIGIN = "systems/causal-loop-diagram";

    /** Per type, the attributes the specification declares, each with its type and whether it is {@code many}. */
    private static final Map<String, Map<String, Declared>> TYPES = Map.of("Loop", Map.of("title", new Declared("string", false)));

    private record Declared(String type, boolean many) {
    }

    private CausalLoopTypes() {
    }

    /** Whether the attribute is {@code many}; true for one this stand-in does not know, so that it refuses nothing it cannot tell. */
    public static boolean many(String type, String attribute) {
        Declared declared = TYPES.getOrDefault(type, Map.of()).get(attribute);
        return declared == null || declared.many();
    }

    /** Whether the attribute is a single-valued bool; true for one this stand-in does not know. */
    public static boolean flag(String type, String attribute) {
        Declared declared = TYPES.getOrDefault(type, Map.of()).get(attribute);
        return declared == null || (declared.type().equals("bool") && !declared.many());
    }
}
