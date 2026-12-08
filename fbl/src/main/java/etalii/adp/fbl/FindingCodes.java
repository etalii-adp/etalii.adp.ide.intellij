package etalii.adp.fbl;

/** The finding codes FBL defines (FBL §7.4) and the DISL ones it uses (DISL §8.6). */
public final class FindingCodes {

    public static final String UNBOUND_STATEMENT = "fbl.unbound-statement";
    /** A registration's {@code resource} header names a resource the body does not hold (FBL 0.10 §8.2). */
    public static final String MISSING_RESOURCE = "fbl.missing-resource";

    public static final String UNCONVERTED_VALUE = "fbl.unconverted-value";
    public static final String DANGLING_REFERENCE = "fbl.dangling-reference";
    public static final String HEADER_MISMATCH = "fbl.header-mismatch";
    public static final String DUPLICATE_KEY = "fbl.duplicate-key";
    public static final String MISSING_BODY = "fbl.missing-body";
    public static final String STALE_VIEW_DATA = "fbl.stale-view-data";
    public static final String UNKNOWN_BLOCK = "fbl.unknown-block";
    public static final String UNKNOWN_HEADER = "fbl.unknown-header";
    /** Text a grammar body's units do not read (FBL 0.14). */
    public static final String UNPARSED_TEXT = "fbl.unparsed-text";
    /** A grammar body's nested unit never closed (FBL 0.14). */
    public static final String UNCLOSED_BLOCK = "fbl.unclosed-block";
    /** A closing token of a grammar body's nesting with no opening one (FBL 0.14). */
    public static final String UNMATCHED_CLOSE = "fbl.unmatched-close";
    /** A grammar body's comment that runs to the end of the file. */
    public static final String UNCLOSED_COMMENT = "fbl.unclosed-comment";
    public static final String REGEX_TIMEOUT = "fbl.regex-timeout";
    public static final String UNPARSEABLE = "std.unparseable";
    public static final String UNREADABLE_ENTRY = "std.unreadableEntry";
    public static final String MISSING_ID = "std.missingId";
    public static final String DUPLICATE_ID = "std.duplicateId";
    public static final String PLUGIN_MISSING = "std.pluginMissing";

    private FindingCodes() {
    }
}
