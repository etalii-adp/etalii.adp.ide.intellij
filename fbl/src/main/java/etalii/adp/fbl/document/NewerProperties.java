package etalii.adp.fbl.document;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import etalii.adp.fbl.family.json.JsonMember;
import etalii.adp.fbl.family.json.JsonParser;
import etalii.adp.fbl.family.json.JsonSyntaxException;
import etalii.adp.fbl.family.json.JsonValue;

/**
 * The properties a binding of a newer FBL writes that FBL {@link Constructs#SUPPORTED} does not define (FBL 2.7: a host
 * reads a newer minor version "ignoring what it does not know, with a warning"). They are found by walking the document
 * beside FBL's JSON Schema, which the library carries as {@code fbl.schema.json}, a copy of the corpus's: a member is
 * unknown where a schema the object meets closes it ({@code additionalProperties: false}) and no schema it meets names
 * it, matches it or admits other members. Where no schema closes a place, nothing is reported there.
 */
final class NewerProperties {

    private static final String SCHEMA = "fbl.schema.json";

    private static JsonValue schema;

    private NewerProperties() {
    }

    /** Each property the document writes beyond the schema, once per name, at its first place: name to pointer. */
    static Map<String, String> find(JsonValue document) {
        Map<String, String> found = new LinkedHashMap<>();
        JsonValue root = schema();
        walk(document, List.of(root), "", found, root);
        return found;
    }

    private static synchronized JsonValue schema() {
        if (schema == null) {
            try (InputStream in = NewerProperties.class.getResourceAsStream(SCHEMA)) {
                if (in == null) {
                    throw new IllegalStateException("The library's copy of " + SCHEMA + " is missing.");
                }
                schema = JsonParser.parseStrict(in.readAllBytes(), 0);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            } catch (JsonSyntaxException e) {
                throw new IllegalStateException("The library's copy of " + SCHEMA + " is not JSON.", e);
            }
        }
        return schema;
    }

    private static void walk(JsonValue value, List<JsonValue> schemas, String pointer, Map<String, String> found, JsonValue root) {
        List<JsonValue> expanded = new ArrayList<>();
        for (JsonValue s : schemas) {
            expand(s, expanded, root, 0);
        }
        if (value.isObject()) {
            List<JsonValue> speaking = expanded.stream().filter(NewerProperties::speaksOfMembers).toList();
            if (speaking.stream().noneMatch(NewerProperties::closed)) {
                // No schema closes the object: every member is known, and the schemas that name one still lead into it.
                for (JsonMember member : value.members()) {
                    List<JsonValue> children = new ArrayList<>();
                    speaking.forEach(s -> allows(s, member.name(), children));
                    walk(member.value(), children, pointer + "/" + FblDocumentLoader.escape(member.name()), found, root);
                }
                return;
            }
            for (JsonMember member : value.members()) {
                String here = pointer + "/" + FblDocumentLoader.escape(member.name());
                List<JsonValue> children = new ArrayList<>();
                boolean known = false;
                for (JsonValue s : speaking) {
                    known |= allows(s, member.name(), children);
                }
                if (!known) {
                    found.putIfAbsent(member.name(), here);
                    continue;
                }
                walk(member.value(), children, here, found, root);
            }
        } else if (value.isArray()) {
            List<JsonValue> items = new ArrayList<>();
            for (JsonValue s : expanded) {
                JsonValue item = s.get("items");
                if (item != null && item.isObject()) {
                    items.add(item);
                }
            }
            if (items.isEmpty()) {
                return;
            }
            int index = 0;
            for (JsonMember member : value.members()) {
                walk(member.value(), items, pointer + "/" + index++, found, root);
            }
        }
    }

    /** The schema with its references followed and its branches taken, every one a schema the value may meet. */
    private static void expand(JsonValue schema, List<JsonValue> into, JsonValue root, int depth) {
        if (schema == null || !schema.isObject() || depth > 32) {
            return;
        }
        into.add(schema);
        String reference = schema.string("$ref");
        if (reference != null && reference.startsWith("#/")) {
            JsonValue target = root;
            for (String part : reference.substring(2).split("/")) {
                target = target == null ? null : target.get(part.replace("~1", "/").replace("~0", "~"));
            }
            expand(target, into, root, depth + 1);
        }
        for (String branches : List.of("allOf", "anyOf", "oneOf")) {
            JsonValue list = schema.get(branches);
            if (list != null && list.isArray()) {
                for (JsonMember branch : list.members()) {
                    expand(branch.value(), into, root, depth + 1);
                }
            }
        }
        expand(schema.get("then"), into, root, depth + 1);
        expand(schema.get("else"), into, root, depth + 1);
        JsonValue dependent = schema.get("dependentSchemas");
        if (dependent != null && dependent.isObject()) {
            for (JsonMember branch : dependent.members()) {
                expand(branch.value(), into, root, depth + 1);
            }
        }
    }

    private static boolean speaksOfMembers(JsonValue schema) {
        return schema.get("properties") != null || schema.get("patternProperties") != null || schema.get("additionalProperties") != null;
    }

    /** Whether the schema lets an object have the member, adding the schemas its value meets. */
    private static boolean allows(JsonValue schema, String name, List<JsonValue> children) {
        boolean named = false;
        JsonValue properties = schema.get("properties");
        if (properties != null && properties.isObject() && properties.get(name) != null) {
            named = true;
            children.add(properties.get(name));
        }
        JsonValue patterns = schema.get("patternProperties");
        if (patterns != null && patterns.isObject()) {
            for (JsonMember pattern : patterns.members()) {
                if (matches(pattern.name(), name)) {
                    named = true;
                    children.add(pattern.value());
                }
            }
        }
        if (named) {
            return true;
        }
        // A schema without additionalProperties only constrains the members it names, as a branch of if/then does; it
        // lets no other member be known, so only a closed schema's silence makes a member unknown.
        JsonValue additional = schema.get("additionalProperties");
        if (additional == null) {
            return false;
        }
        if (additional.isObject()) {
            children.add(additional);
            return true;
        }
        return !"false".equals(additional.text());
    }

    private static boolean closed(JsonValue schema) {
        JsonValue additional = schema.get("additionalProperties");
        return additional != null && "false".equals(additional.text());
    }

    private static boolean matches(String pattern, String name) {
        try {
            return Pattern.compile(pattern).matcher(name).find();
        } catch (PatternSyntaxException e) {
            return true;
        }
    }
}
