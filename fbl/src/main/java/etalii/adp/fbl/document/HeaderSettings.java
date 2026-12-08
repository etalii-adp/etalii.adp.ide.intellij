package etalii.adp.fbl.document;

import java.util.List;

import etalii.adp.fbl.family.json.JsonMember;
import etalii.adp.fbl.family.json.JsonValue;

/**
 * The header a body carries (FBL §4.1.3): a key with its value in a tree, or a line. The other is null.
 *
 * @param value the value the key must have, or null when its presence is enough; a list accepts any of its values (FBL 0.23 §5.6)
 */
public record HeaderSettings(String key, JsonValue value, String line, boolean required) {

    /** The values the key may have: the value's own text, each item of a list, or none when any value will do. */
    public List<String> accepted() {
        if (value == null) {
            return List.of();
        }
        if (value.isArray()) {
            return value.members().stream().map(JsonMember::value).map(BindingReader::scalarText).toList();
        }
        return List.of(BindingReader.scalarText(value));
    }

    /** Whether a key's written value is one the header accepts. */
    public boolean accepts(String written) {
        return value == null || accepted().contains(written);
    }
}
