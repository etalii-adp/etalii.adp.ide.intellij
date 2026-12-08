package etalii.adp.fbl.document;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

import etalii.adp.fbl.family.json.JsonMember;
import etalii.adp.fbl.family.json.JsonValue;

/** Maps a binding's JSON onto the typed records, reporting what it cannot map. */
public final class BindingReader {

    private BindingReader() {
    }

    /** The binding, or null when it lacks a part without which nothing else can be read. */
    static FblBinding read(String name, JsonValue json, String pointer, List<Problem> problems) {
        if (!json.isObject()) {
            problems.add(new Problem(pointer, ProblemSeverity.ERROR, "A binding is an object."));
            return null;
        }
        JsonValue claims = json.get("claims");
        JsonValue body = json.get("body");
        JsonValue reader = json.get("reader");
        if (claims == null) {
            problems.add(new Problem(pointer + "/claims", ProblemSeverity.ERROR, "A binding has claims."));
        }
        if (body == null) {
            problems.add(new Problem(pointer + "/body", ProblemSeverity.ERROR, "A binding has a body."));
        }
        if (reader == null) {
            problems.add(new Problem(pointer + "/reader", ProblemSeverity.ERROR, "A binding has a reader."));
        }
        if (problems.stream().anyMatch(p -> p.severity() == ProblemSeverity.ERROR && p.pointer().startsWith(pointer))) {
            return null;
        }

        PluginReader plugin = null;
        if (reader.isObject()) {
            plugin = new PluginReader(Objects.requireNonNullElse(reader.string("plugin"), ""), reader.string("version"), reader.get("args"));
        } else if (!reader.isString() || !reader.text().equals("declared")) {
            problems.add(new Problem(pointer + "/reader", ProblemSeverity.ERROR, "The reader is \"declared\" or a plugin."));
        }

        JsonValue header = json.get("header");
        JsonValue template = json.get("template");
        List<BlockRule> blocks = new ArrayList<>();
        for (JsonValue block : array(json, "blocks")) {
            blocks.add(new BlockRule(orEmpty(block.string("name")), orEmpty(block.string("line")), optionalStrings(block, "within"),
                    block.isTrue("caseInsensitive"), block.string("view")));
        }
        return new FblBinding(
                name,
                localized(json, "title"),
                readClaims(claims),
                readBody(body, pointer + "/body", problems),
                plugin,
                readOnly(json),
                readText(json),
                header == null ? null : new HeaderSettings(header.string("key"), header.get("value"), header.string("line"), header.isTrue("required")),
                json.string("comment"),
                "report".equals(json.string("unmatched")),
                blocks,
                array(json, "sections").stream()
                        .map(section -> new SectionRule(orEmpty(section.string("name")), orEmpty(section.string("heading")), section.isTrue("caseInsensitive"))).toList(),
                array(json, "elements").stream().map(e -> readRule(e, false)).toList(),
                array(json, "relations").stream().map(e -> readRule(e, true)).toList(),
                readRegistration(json),
                template == null ? null : new TemplateSettings(orEmpty(template.string("text")), stringMap(template.get("byOrigin"), "")),
                documentIdSlot(json));
    }

    /** Where a body holds its document id (FBL 0.23 §17.2): {@code document.id}'s key or attribute; null when it names neither. */
    private static DocumentIdSlot documentIdSlot(JsonValue json) {
        JsonValue document = json.get("document");
        JsonValue id = document == null ? null : document.get("id");
        if (id == null || !id.isObject()) {
            return null;
        }
        String key = id.string("key");
        String attribute = id.string("attribute");
        return key != null ? new DocumentIdSlot(key, null) : attribute != null ? new DocumentIdSlot(null, attribute) : null;
    }

    private static Claims readClaims(JsonValue json) {
        Marker marker = null;
        JsonValue m = json.get("marker");
        if (m != null) {
            Integer lines = int32(m.get("lines"));
            marker = new Marker(m.string("rootKey"), m.get("value"), m.string("firstLine"), m.string("pattern"), lines != null ? lines : 20);
        }
        Map<String, ReadingClaim> readings = new LinkedHashMap<>();
        JsonValue r = json.get("readings");
        if (r != null && r.isObject()) {
            for (JsonMember p : r.members()) {
                JsonValue suggest = p.value().get("suggest");
                readings.put(p.name(), new ReadingClaim(p.value().isTrue("bare"), suggest != null ? strings(suggest, "contains") : List.of()));
            }
        }
        JsonValue suggest = json.get("suggest");
        return new Claims(
                strings(json, "extensions"),
                strings(json, "names"),
                json.isTrue("shared"),
                json.isTrue("registrationOnly"),
                marker,
                suggest != null ? strings(suggest, "contains") : List.of(),
                strings(json, "origins"),
                readings);
    }

    private static BodySettings readBody(JsonValue json, String pointer, List<Problem> problems) {
        String kind = json.string("kind");
        if (!"file".equals(kind) && !"folder".equals(kind)) {
            problems.add(new Problem(pointer + "/kind", ProblemSeverity.ERROR, "A body's kind is \"file\" or \"folder\"."));
        }
        JsonValue recognise = json.get("recognise");
        boolean recognises = recognise != null && recognise.isObject();
        List<FileRule> files = new ArrayList<>();
        for (JsonValue f : array(json, "files")) {
            files.add(new FileRule(f.string("name"), orEmpty(f.string("glob")), Family.parse(f.string("family")), f.isTrue("readOnly")));
        }
        Integer settle = int32(json.get("settle"));
        String stream = json.string("stream");
        Family family = Family.parse(json.string("family"));
        if (stream != null && (family != Family.YAML || !("first".equals(stream) || "documents".equals(stream)))) {
            problems.add(new Problem(pointer + "/stream", ProblemSeverity.ERROR, "A body's stream is \"first\" or \"documents\", and only a body of the yaml family has one."));
        }
        return new BodySettings(
                "folder".equals(kind),
                Family.parse(json.string("family")),
                strings(json, "alsoRead").stream().map(Family::parse).filter(Objects::nonNull).toList(),
                recognises ? strings(recognise, "all") : List.of(),
                recognises ? strings(recognise, "any") : List.of(),
                recognises ? strings(recognise, "none") : List.of(),
                files,
                strings(json, "ignore"),
                settle != null ? settle : BodySettings.DEFAULT_SETTLE,
                "documents".equals(stream) && family == Family.YAML,
                "folder".equals(kind) && json.isTrue("listing"));
    }

    private static TextDefaults readText(JsonValue json) {
        JsonValue t = json.get("text");
        if (t == null) {
            return TextDefaults.DEFAULT;
        }
        int indent = 2;
        JsonValue i = t.get("indent");
        if (i != null) {
            Integer spaces = int32(i);
            indent = spaces != null ? spaces : 0;
        }
        String newline = t.string("newline");
        JsonValue finalNewline = t.get("finalNewline");
        return new TextDefaults(
                "crlf".equals(newline) ? "\r\n" : "cr".equals(newline) ? "\r" : "\n",
                indent,
                "flush".equals(t.string("sequenceIndent")),
                finalNewline == null || finalNewline.kind() != JsonValue.Kind.FALSE,
                Objects.requireNonNullElse(t.string("quote"), "double"),
                t.get("keepStyle") == null || t.get("keepStyle").kind() != JsonValue.Kind.FALSE);
    }

    /** An insert's constant (FBL 0.8 §6.2), its members in order, a member that is not a scalar as {@link InsertSettings#NOT_A_SCALAR}. */
    private static Map<String, Object> constant(JsonValue json) {
        if (json == null || !json.isObject()) {
            return null;
        }
        Map<String, Object> constant = new LinkedHashMap<>();
        for (JsonMember member : json.members()) {
            JsonValue value = member.value();
            constant.put(member.name(), value.isObject() || value.isArray() ? InsertSettings.NOT_A_SCALAR : value.typed());
        }
        return constant;
    }

    private static Rule readRule(JsonValue json, boolean relation) {
        IdBinding id = null;
        JsonValue idJson = json.get("id");
        if (idJson != null) {
            JsonValue from = idJson.get("from");
            JsonValue sidecar = idJson.get("sidecar");
            id = new IdBinding(from != null ? readSlot(from) : null, sidecar != null ? sidecar.string("key") : null);
        }
        ParentBinding parent = null;
        JsonValue p = json.get("parent");
        if (p != null) {
            parent = new ParentBinding(strings(p, "rules"), p.string("slot"));
        }
        Map<String, AttributeBinding> attributes = new LinkedHashMap<>();
        JsonValue attrs = json.get("attributes");
        if (attrs != null && attrs.isObject()) {
            for (JsonMember a : attrs.members()) {
                attributes.put(a.name(), readAttribute(a.value()));
            }
        }
        InsertSettings insert = null;
        JsonValue ins = json.get("insert");
        if (ins != null) {
            String place;
            String before = null;
            JsonValue pl = ins.get("place");
            if (pl != null && pl.isObject()) {
                place = "before";
                before = pl.string("before");
            } else {
                place = pl != null && pl.isString() ? pl.text() : "end";
            }
            CreateContainer create = null;
            JsonValue c = ins.get("create");
            if (c != null) {
                JsonValue at = c.get("at");
                if (at != null && at.isString()) {
                    create = new CreateContainer(at.text(), null, c.string("text"));
                } else if (at != null && at.isObject() && !at.members().isEmpty()) {
                    JsonMember first = at.members().get(0);
                    create = new CreateContainer(first.name(), first.value().isString() ? first.value().text() : null, c.string("text"));
                }
            }
            insert = new InsertSettings(place, before, ins.string("container"), create, strings(ins, "keys"), ins.string("emit"), ins.string("skeleton"),
                    ins.string("when"), constant(ins.get("constant")), refusals(ins), "after-first".equals(ins.string("newKeys")));
        }
        RemoveSettings remove = null;
        JsonValue rem = json.get("remove");
        if (rem != null) {
            String container = rem.string("container");
            remove = new RemoveSettings(strings(rem, "cascade"), "remove-when-empty".equals(container) || "remove-empty-levels".equals(container),
                    "remove-empty-levels".equals(container), "keep".equals(rem.string("leadingComments")));
        }
        JsonValue source = json.get("source");
        JsonValue target = json.get("target");
        return new Rule(
                orEmpty(json.string("name")),
                orEmpty(json.string("type")),
                relation,
                json.string("at"),
                json.string("line"),
                optionalStrings(json, "within"),
                json.isTrue("opens"),
                json.isTrue("caseInsensitive"),
                strings(json, "files"),
                json.string("when"),
                id,
                parent,
                attributes,
                source != null ? readAttribute(source) : null,
                target != null ? readAttribute(target) : null,
                insert,
                remove,
                "snapshot".equals(json.string("undo")),
                readOnly(json),
                optionalStrings(json, "origins"));
    }

    static Slot readSlot(JsonValue json) {
        return new Slot(json.string("key"), json.string("attribute"), json.isTrue("text"), json.string("child"), json.string("group"), json.string("parent"),
                json.string("capture"), json.string("value"), json.string("word"), json.isTrue("flag"), json.isTrue("continuation"));
    }

    private static AttributeBinding readAttribute(JsonValue json) {
        Integer decimals = null;
        JsonValue n = json.get("number");
        if (n != null && n.isObject()) {
            decimals = int32(n.get("decimals"));
        }
        Map<String, String> map = null;
        JsonValue m = json.get("map");
        if (m != null && m.isObject()) {
            map = new LinkedHashMap<>();
            for (JsonMember p : m.members()) {
                map.put(p.name(), scalarText(p.value()));
            }
        }
        CreateChild create = null;
        JsonValue c = json.get("create");
        if (c != null) {
            JsonValue pl = c.get("place");
            create = "end".equals(c.string("at")) ? new CreateChild("", "last", null, true)
                    : pl != null && pl.isObject()
                    ? new CreateChild(orEmpty(c.string("emit")), "before", pl.string("before"))
                    : new CreateChild(orEmpty(c.string("emit")), pl != null && pl.isString() ? pl.text() : "last", null);
        }
        ReferenceBinding reference = null;
        JsonValue r = json.get("reference");
        if (r != null) {
            reference = new ReferenceBinding(strings(r, "to"), orEmpty(r.string("by")));
        }
        JsonValue override = json.get("override");
        JsonValue secondary = json.get("secondary");
        return new AttributeBinding(
                readSlot(json),
                json.string("empty"),
                stringMap(json.get("absent"), "insert"),
                json.get("default"),
                decimals,
                "keep-precision".equals(json.string("time")),
                json.string("style"),
                reference,
                map,
                override != null ? readSlot(override) : null,
                "html-paragraphs".equals(json.string("content")),
                create,
                readOnly(json),
                scalarReading(json),
                refusals(json),
                secondary != null && secondary.isObject() ? readSlot(secondary) : null);
    }

    /** A binding's {@code refusals} (FBL 0.10 §5.2): each a string or a map of strings by language. */
    private static Refusals refusals(JsonValue json) {
        JsonValue refusals = json.get("refusals");
        if (refusals == null || !refusals.isObject()) {
            return Refusals.NONE;
        }
        Map<String, String> sentences = new LinkedHashMap<>();
        for (JsonMember member : refusals.members()) {
            String sentence = member.value().isString() ? member.value().text() : member.value().isObject() ? localizedValue(member.value()) : null;
            if (sentence != null) {
                sentences.put(member.name(), sentence);
            }
        }
        return new Refusals(sentences);
    }

    /** {@code read}, {@code fallback} and {@code quoted} (FBL 0.5 §5.2). */
    private static ScalarReading scalarReading(JsonValue json) {
        JsonValue fallback = json.get("fallback");
        JsonValue value = fallback != null && fallback.isObject() ? fallback.get("value") : null;
        JsonValue report = fallback != null && fallback.isObject() ? fallback.get("report") : null;
        return new ScalarReading(json.string("read"), fallback != null, value, report == null || report.kind() != JsonValue.Kind.FALSE,
                "convert".equals(json.string("quoted")));
    }

    /** A declared block's name: a Name (FBL §8.1). */
    private static final Pattern BLOCK_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_.-]*");

    private static RegistrationSettings readRegistration(JsonValue json) {
        JsonValue r = json.get("registration");
        if (r == null) {
            return RegistrationSettings.DEFAULT;
        }
        JsonValue headers = r.get("headers");
        JsonValue resource = r.get("resource");
        return new RegistrationSettings(
                headers != null && headers.isObject() ? headers.members().stream().map(JsonMember::name).toList() : List.of(),
                r.isTrue("createOnFirstPlacement"),
                resource != null ? resource.string("capture") : null,
                r.string("legacyLayout"),
                r.string("legacyIdentities"),
                resource != null ? byOrigin(resource.get("byOrigin")) : null,
                blocks(r.get("blocks")),
                "anchor".equals(r.string("layoutPoint")),
                "crlf".equals(r.string("newline")) ? "\r\n" : "lf".equals(r.string("newline")) ? "\n" : null);
    }

    /**
     * {@code registration.blocks} (FBL 0.7 §8.1): each block's order ({@code ordinal} by default), its keys
     * ({@code names} by default) and whether its writes are steps of the history (they are by default). A block named
     * {@code layout} or {@code identities}, or not a Name, is left out: FBL §8.1 lets no declared block be called so.
     */
    private static List<RegistrationBlockDeclaration> blocks(JsonValue blocks) {
        List<RegistrationBlockDeclaration> declared = new ArrayList<>();
        if (blocks == null || !blocks.isObject()) {
            return declared;
        }
        for (JsonMember block : blocks.members()) {
            if (!block.value().isObject() || !BLOCK_NAME.matcher(block.name()).matches() || block.name().equals("layout") || block.name().equals("identities")) {
                continue;
            }
            JsonValue history = block.value().get("history");
            declared.add(new RegistrationBlockDeclaration(block.name(), "kept".equals(block.value().string("order")), "ids".equals(block.value().string("keys")),
                    history == null || history.kind() != JsonValue.Kind.FALSE));
        }
        return declared;
    }

    /**
     * {@code registration.resource.byOrigin} (FBL 0.10 §8.2): per origin, the capture its reading selects by, or null for
     * one that selects none; null when the resource gives no {@code byOrigin}.
     */
    private static Map<String, String> byOrigin(JsonValue byOrigin) {
        if (byOrigin == null || !byOrigin.isObject()) {
            return null;
        }
        Map<String, String> captures = new LinkedHashMap<>();
        for (JsonMember origin : byOrigin.members()) {
            captures.put(origin.name(), origin.value().isObject() ? origin.value().string("capture") : null);
        }
        return captures;
    }

    /** A scalar as the text a body would hold: a string's value, a literal as written, nothing for null. */
    public static String scalarText(JsonValue value) {
        return switch (value.kind()) {
            case STRING, TRUE, FALSE, NUMBER -> value.text();
            case NULL -> "";
            case OBJECT, ARRAY -> "";
        };
    }

    private static String readOnly(JsonValue json) {
        JsonValue r = json.get("readOnly");
        if (r == null) {
            return null;
        }
        return switch (r.kind()) {
            case TRUE -> "";
            case STRING -> r.text();
            case OBJECT -> localizedValue(r);
            default -> null;
        };
    }

    private static String localized(JsonValue json, String name) {
        JsonValue v = json.get(name);
        return v == null ? null : v.isString() ? v.text() : localizedValue(v);
    }

    /** The English text of a localized value, or the first there is. */
    private static String localizedValue(JsonValue value) {
        String en = value.string("en");
        if (en != null) {
            return en;
        }
        return value.members().stream().map(JsonMember::value).filter(JsonValue::isString).map(JsonValue::text).findFirst().orElse(null);
    }

    private static String orEmpty(String text) {
        return text == null ? "" : text;
    }

    /** A number that is written as an integer and fits an int, or null. */
    private static Integer int32(JsonValue value) {
        if (value != null && value.typed() instanceof Long number && number >= Integer.MIN_VALUE && number <= Integer.MAX_VALUE) {
            return number.intValue();
        }
        return null;
    }

    private static List<String> strings(JsonValue json, String name) {
        JsonValue v = json.get(name);
        if (v == null || !v.isArray()) {
            return List.of();
        }
        return v.members().stream().map(JsonMember::value).filter(JsonValue::isString).map(JsonValue::text).toList();
    }

    private static List<String> optionalStrings(JsonValue json, String name) {
        return json.get(name) != null ? strings(json, name) : null;
    }

    private static List<JsonValue> array(JsonValue json, String name) {
        JsonValue v = json.get(name);
        return v != null && v.isArray() ? v.members().stream().map(JsonMember::value).toList() : List.of();
    }

    /** An object's members as text, in document order; a member that is not a string takes the fallback. */
    private static Map<String, String> stringMap(JsonValue json, String fallback) {
        Map<String, String> map = new LinkedHashMap<>();
        if (json != null && json.isObject()) {
            for (JsonMember p : json.members()) {
                map.put(p.name(), p.value().isString() ? p.value().text() : fallback);
            }
        }
        return map;
    }
}
