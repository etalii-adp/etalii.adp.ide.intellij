package etalii.adp.fbl.expression;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A CEL type as a value: what {@code type(x)} returns and what the identifiers {@code map},
 * {@code list}, {@code string}, {@code int}, {@code double}, {@code bool} and {@code null_type}
 * denote, so that {@code type(entry.view) == map} asks what a value is before reading into it.
 */
record CelType(String name) {

    static final Set<String> NAMES = Set.of("map", "list", "string", "int", "double", "bool", "null_type", "type");

    /** The type of a value, as CEL names it. */
    static CelType of(Object value) {
        return new CelType(switch (value) {
            case null -> "null_type";
            case String s -> "string";
            case Boolean b -> "bool";
            case Long l -> "int";
            case Double d -> "double";
            case CelType t -> "type";
            case Map<?, ?> m -> "map";
            case List<?> l -> "list";
            default -> throw new CelException("type() does not know this value.");
        });
    }

    @Override
    public String toString() {
        return name;
    }
}
