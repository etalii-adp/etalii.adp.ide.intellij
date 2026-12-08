package etalii.adp.fbl.document;

/**
 * A section of a {@code bullets} body (FBL 0.7 §4.8): its name, and the expression its heading's text matches. The
 * section is the lines after the first heading that matches, up to the next heading with as many {@code #} or fewer.
 */
public record SectionRule(String name, String heading, boolean caseInsensitive) {
}
