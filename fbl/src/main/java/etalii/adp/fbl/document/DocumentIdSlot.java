package etalii.adp.fbl.document;

/**
 * Where a body holds its document id (FBL 0.23 §17.2): a key of its root mapping, or an attribute of its root element.
 * Exactly one of the two is not null.
 *
 * @param key the root key of a yaml or json body; or null
 * @param attribute the root element's attribute of an xml body; or null
 */
public record DocumentIdSlot(String key, String attribute) {
}
