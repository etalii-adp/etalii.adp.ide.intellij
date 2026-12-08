package etalii.adp.fbl.rule;

import etalii.adp.fbl.text.Span;

/**
 * One item of a word slot of an attribute with {@code many} (FBL 0.7 §4.6): its value, where the value is written, and
 * the word that holds it.
 */
public record WordItem(String value, Span valueSpan, Word word) {
}
