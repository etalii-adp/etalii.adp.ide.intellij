package etalii.adp.fbl.support;

import java.util.Map;

/**
 * The attribute types of the timeline's specification (etalii-adp/etalii.adp {@code definitions/diagrams/timeline.dis},
 * its metamodel's types with the attributes each inherits), which a binding does not carry and FBL 0.5 §5.2 asks of the
 * host. The counterpart of standalone's {@code Support/TimelineTypes.cs}, which reads them from the specification; the
 * corpus copied here holds no specification, so they are written out, as {@link NaturalIds} writes out the ids.
 */
public final class TimelineTypes {

    private static final Map<String, String> ELEMENT = Map.of("label", "string", "begin", "datetime", "row", "int");

    private TimelineTypes() {
    }

    /** The type of {@code attribute} of the binding type {@code type}, or null when the specification gives none. */
    public static String of(String type, String attribute) {
        return switch (type) {
            case "Element", "Moment" -> ELEMENT.get(attribute);
            case "Period" -> attribute.equals("end") ? "datetime" : ELEMENT.get(attribute);
            case "LinkedPeriod" -> attribute.equals("link") ? "link" : attribute.equals("end") ? "datetime" : ELEMENT.get(attribute);
            case "LinkedMoment" -> attribute.equals("link") ? "link" : ELEMENT.get(attribute);
            case "Connection" -> attribute.equals("label") ? "string" : null;
            default -> null;
        };
    }
}
