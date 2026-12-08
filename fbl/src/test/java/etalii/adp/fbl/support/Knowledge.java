package etalii.adp.fbl.support;

import java.util.Map;

import etalii.adp.fbl.IdRequest;

/**
 * The id derivations and attribute types of the Knowledge designer's specification (etalii-adp/etalii.adp
 * {@code definitions/designers/knowledge.des}), standing in for DESL, which the library does not implement any more
 * than it implements DISL. The counterpart of the Visual Studio Code host's {@code test/core/fbl/support/knowledge.ts}.
 * The corpus copied here holds no specification, so both are written out, as {@link NaturalIds} writes out the ids.
 */
public final class Knowledge {

    private static final Map<String, Map<String, String>> TYPES = Map.ofEntries(
            Map.entry("Property", Map.of("name", "string", "valueType", "ValueType", "title", "bool", "targetFile", "link", "limit", "Limit",
                    "backlinkName", "string", "counterpart", "string", "computed", "bool", "isParent", "bool")),
            Map.entry("Option", Map.of("name", "string", "colour", "Colour")),
            Map.entry("View", Map.of("name", "string", "filterMatch", "Match", "groupBy", "Property", "hideEmptyGroups", "bool", "freeze", "Property")),
            Map.entry("Column", Map.of("property", "Property", "visible", "bool", "width", "int", "wrap", "bool", "calculate", "Calculation")),
            Map.entry("Sort", Map.of("property", "Property", "direction", "Direction")),
            Map.entry("Condition", Map.of("property", "Property", "operator", "string", "text", "text", "number", "number", "checked", "bool",
                    "date", "date", "dateTime", "datetime", "time", "time", "option", "Option")),
            Map.entry("FilterGroup", Map.of("match", "Match")),
            Map.entry("GroupSetting", Map.of("key", "string")),
            Map.entry("Cell", Map.of("property", "Property", "text", "text", "number", "number", "checked", "bool", "date", "date",
                    "dateTime", "datetime", "time", "time", "option", "Option")),
            Map.entry("CellItem", Map.of("option", "Option", "row", "link")));

    private Knowledge() {
    }

    /** Whether a fixture's binding reference names the Knowledge designer's binding document. */
    public static boolean isKnowledge(String bindingReference) {
        String document = bindingReference.substring(0, bindingReference.lastIndexOf('#'));
        return document.endsWith("/knowledge.fbl") || document.equals("knowledge.fbl");
    }

    /**
     * The ids of {@code persistence.ids}: a column and a sort by their view and property, a cell by its row and property,
     * a cell's item by its cell and what it names, a group setting by its view, slot and key, and a filter's conditions
     * and groups by their place. Null for a rule whose entries store their id.
     */
    public static String id(IdRequest request) {
        return switch (request.rule()) {
            case "table" -> "table";
            case "column" -> request.parentId() + "/columns/" + attribute(request, "property");
            case "sort" -> request.parentId() + "/sorts/" + attribute(request, "property");
            case "condition1", "filterGroup1" -> request.parentId() + "/filter/" + request.positionInSlot();
            case "condition2", "filterGroup2", "condition3" -> request.parentId() + "/" + request.positionInSlot();
            case "groupOrder", "hiddenGroup", "collapsedGroup" -> request.parentId() + "/" + request.parentSlot() + "/" + attribute(request, "key");
            case "cell" -> request.parentId() + "/" + attribute(request, "property");
            case "cellOption" -> request.parentId() + "/" + attribute(request, "option");
            case "cellRow" -> request.parentId() + "/" + attribute(request, "row");
            default -> null;
        };
    }

    /** The type the specification gives {@code attribute} of {@code type}, or null when it gives none. */
    public static String type(String type, String attribute) {
        Map<String, String> attributes = TYPES.get(type);
        return attributes == null ? null : attributes.get(attribute);
    }

    private static String attribute(IdRequest request, String name) {
        Object value = request.attributes().get(name);
        return value == null ? "" : String.valueOf(value);
    }
}
