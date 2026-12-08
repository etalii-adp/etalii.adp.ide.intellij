package etalii.adp.fbl.document;

/**
 * A problem in an FBL document, at the JSON Pointer of its location (FBL §14.1). {@code code} names the kind of problem
 * where FBL or this library gives it one, such as {@code fbl.newer-version}; it is null otherwise.
 */
public record Problem(String pointer, ProblemSeverity severity, String message, String code) {

    /** A problem without a code. */
    public Problem(String pointer, ProblemSeverity severity, String message) {
        this(pointer, severity, message, null);
    }

    @Override
    public String toString() {
        String name = switch (severity) {
            case INFO -> "Info";
            case WARNING -> "Warning";
            case ERROR -> "Error";
        };
        return name + " at " + (pointer.isEmpty() ? "/" : pointer) + ": " + message;
    }
}
