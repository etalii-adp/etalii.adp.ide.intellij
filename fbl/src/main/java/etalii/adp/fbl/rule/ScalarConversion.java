package etalii.adp.fbl.rule;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

import etalii.adp.fbl.family.yaml.YamlScalars;

/**
 * The conversion of a value to the type its specification gives the attribute (FBL 0.5 §5.2, §7.4).
 * The type names are the specification languages' scalar types; a type this class does not know, an
 * element type among them, is not checked and the value is kept as it is.
 */
final class ScalarConversion {

    /** The outcome of a conversion: whether it converted, and the value. */
    record Converted(boolean ok, Object value) {
    }

    private ScalarConversion() {
    }

    /**
     * The value a slot reads as {@code type}, or not ok when it does not convert. {@code style} is the
     * style name of a written scalar of a yaml or json body (FBL 0.5 §2.4), and null for a value that is
     * no such scalar: text from the xml, lines and blocks families, which converts from that text as
     * before FBL 0.5 and is kept as it is, or a collection. A quoted scalar converts to a number or a
     * bool only when {@code quoted} asks for it, and then from its {@code written} text by the core schema.
     */
    static Converted convert(String type, Object typed, String written, String style, boolean quoted) {
        if (typed == null) {
            return new Converted(true, null);
        }
        if (style == null) {
            return new Converted(reads(type, typed), typed);
        }
        Object value = typed;
        if ((style.equals("single") || style.equals("double")) && (type.equals("int") || type.equals("number") || type.equals("bool"))) {
            if (!quoted) {
                return new Converted(false, typed);
            }
            value = YamlScalars.typed(written);
        }
        return switch (type) {
            case "int" -> {
                if (value instanceof Long l) {
                    yield new Converted(true, l);
                }
                if (value instanceof Double d && d == Math.rint(d) && d >= Long.MIN_VALUE && d < Long.MAX_VALUE) {
                    yield new Converted(true, (long) d.doubleValue());
                }
                yield new Converted(false, typed);
            }
            case "number" -> new Converted(value instanceof Long || value instanceof Double, value instanceof Long || value instanceof Double ? value : typed);
            case "bool" -> new Converted(value instanceof Boolean, value instanceof Boolean ? value : typed);
            default -> new Converted(reads(type, value), value);
        };
    }

    /** What a value of each type is called in a finding: "'wide' is not a whole number". */
    static String describe(String type) {
        return switch (type) {
            case "int" -> "a whole number";
            case "number" -> "a number";
            case "bool" -> "true or false";
            case "date" -> "a date";
            case "datetime" -> "a date and time";
            case "time" -> "a time";
            default -> "a " + type;
        };
    }

    /** Whether a value converts to {@code type} as it is: typed from a tree, text from the other families. */
    private static boolean reads(String type, Object value) {
        return switch (type) {
            case "number" -> value instanceof Number || (value instanceof String text && isNumber(text));
            case "bool" -> value instanceof Boolean || "true".equals(value) || "false".equals(value);
            case "date" -> value instanceof String text && parses(() -> LocalDate.parse(text, DateTimeFormatter.ISO_LOCAL_DATE));
            case "datetime" -> value instanceof String text
                    && (parses(() -> OffsetDateTime.parse(text)) || parses(() -> LocalDateTime.parse(text)) || parses(() -> LocalDate.parse(text)));
            case "time" -> value instanceof String text && parses(() -> LocalTime.parse(text));
            default -> true;
        };
    }

    private static boolean parses(Runnable parse) {
        try {
            parse.run();
            return true;
        } catch (DateTimeParseException e) {
            return false;
        }
    }

    private static boolean isNumber(String text) {
        try {
            return Double.isFinite(Double.parseDouble(text.strip()));
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
