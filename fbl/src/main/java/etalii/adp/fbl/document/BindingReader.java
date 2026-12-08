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

        // FBL 0.15 and 0.16 §14.1: the refusals that need no reading of the constructs they concern.
        boolean grammar = body.isObject() && Family.GRAMMAR.fblName().equals(body.string("family"));
        if (grammar) {
            GrammarRefusals.check(json, body, pointer, problems);
        }
        JsonValue header = json.get("header");
        JsonValue template = json.get("template");
        List<BlockRule> blocks = new ArrayList<>();
        int blockIndex = 0;
        for (JsonValue block : array(json, "blocks")) {
            String at = pointer + "/blocks/" + blockIndex++;
            JsonValue view = block.get("view");
            JsonValue insert = block.get("insert");
            blocks.add(new BlockRule(orEmpty(block.string("name")), orEmpty(block.string("line")), optionalStrings(block, "within"),
                    block.isTrue("caseInsensitive"), view != null && view.isString() ? view.text() : null, block.string("at"),
                    view != null && view.isObject() ? readSlot(view, at + "/view", problems) : null,
                    insert != null && insert.isObject() ? readInsert(insert, at + "/insert", problems) : null, optionalStrings(block, "origins")));
        }
        List<Rule> elements = new ArrayList<>();
        List<Rule> relations = new ArrayList<>();
        int index = 0;
        for (JsonValue rule : array(json, "elements")) {
            elements.add(readRule(rule, false, grammar, pointer + "/elements/" + index++, problems));
        }
        index = 0;
        for (JsonValue rule : array(json, "relations")) {
            relations.add(readRule(rule, true, grammar, pointer + "/relations/" + index++, problems));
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
                elements,
                relations,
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
                "folder".equals(kind) && json.isTrue("listing"),
                readGrammar(json, pointer, problems));
    }

    /**
     * {@code body.grammar}, {@code body.start} and {@code body.recover} (FBL 0.9 §3.2, §4.9); null when the body has no
     * grammar. The grammar is built once the binding is read.
     */
    private static GrammarBody readGrammar(JsonValue json, String pointer, List<Problem> problems) {
        JsonValue grammar = json.get("grammar");
        if (grammar == null) {
            return null;
        }
        String text = null;
        String file = null;
        if (grammar.isString()) {
            text = grammar.text();
        } else if (grammar.isObject() && grammar.string("file") != null) {
            file = grammar.string("file");
        } else {
            problems.add(new Problem(pointer + "/grammar", ProblemSeverity.ERROR,
                    "A body's grammar is its text, or {\"file\": \"<name>.lark\"} beside the FBL document (FBL 0.9 4.9)."));
        }
        GrammarBody.Recover recover = null;
        JsonValue r = object(json, "recover", pointer, "A body's recover", problems);
        if (r != null) {
            String unit = r.string("unit");
            if (unit != null) {
                JsonValue nested = object(r, "nested", pointer + "/recover", "A recover's nested", problems);
                GrammarBody.Nested blocks = null;
                if (nested != null) {
                    String open = nested.string("open");
                    String close = nested.string("close");
                    if (open != null && !open.isEmpty() && close != null && !close.isEmpty()) {
                        blocks = new GrammarBody.Nested(open, close);
                    } else {
                        problems.add(new Problem(pointer + "/recover/nested", ProblemSeverity.ERROR, "A recover's nested names its open and its close (FBL 0.11 4.9)."));
                    }
                }
                JsonValue unclosed = object(r, "unclosed", pointer + "/recover", "A recover's unclosed", problems);
                recover = new GrammarBody.Recover(unit, strings(r, "sync"), blocks, unclosed == null ? null : stringMap(unclosed, ""));
            } else {
                problems.add(new Problem(pointer + "/recover/unit", ProblemSeverity.ERROR, "A body's recover names its unit (FBL 0.9 4.9)."));
            }
        }
        String order = json.string("order");
        if (json.get("order") != null && !"closed".equals(order) && !"document".equals(order)) {
            problems.add(new Problem(pointer + "/order", ProblemSeverity.ERROR, "A body's order is \"document\" or \"closed\" (FBL 0.15 4.9)."));
        }
        return new GrammarBody(text, file, json.string("start"), recover, order, readPrefixes(json, pointer, problems), readOrdinals(json, pointer, problems));
    }

    /** {@code body.prefixes} (FBL 0.15 §4.9); null without. */
    private static GrammarBody.Prefixes readPrefixes(JsonValue json, String pointer, List<Problem> problems) {
        JsonValue prefixes = object(json, "prefixes", pointer, "A body's prefixes", problems);
        if (prefixes == null) {
            return null;
        }
        String at = pointer + "/prefixes";
        return new GrammarBody.Prefixes(readDirectives(prefixes, "declarations", true, at, problems), readDirectives(prefixes, "bases", false, at, problems),
                orEmpty(prefixes.string("absolute")), orEmpty(prefixes.string("prefixed")), orEmpty(prefixes.string("local")), strings(prefixes, "terminals"));
    }

    private static List<GrammarBody.Directive> readDirectives(JsonValue prefixes, String name, boolean named, String pointer, List<Problem> problems) {
        List<GrammarBody.Directive> directives = new ArrayList<>();
        int index = 0;
        for (JsonValue directive : array(prefixes, name)) {
            String at = pointer + "/" + name + "/" + index++;
            JsonValue iri = directive.get("iri");
            JsonValue prefix = directive.get("name");
            if (!directive.isObject() || directive.string("at") == null || iri == null || !iri.isObject() || (named && (prefix == null || !prefix.isObject()))) {
                problems.add(new Problem(at, ProblemSeverity.ERROR, "A directive of prefixes names its 'at' and the slots of its " + (named ? "name and its " : "") + "iri (FBL 0.15 4.9)."));
                continue;
            }
            directives.add(new GrammarBody.Directive(directive.string("at"), prefix != null && prefix.isObject() ? readSlot(prefix, at + "/name", problems) : null,
                    readSlot(iri, at + "/iri", problems)));
        }
        return directives;
    }

    /** {@code body.ordinals} (FBL 0.15 §4.9), by name; null without. */
    private static Map<String, GrammarBody.Ordinal> readOrdinals(JsonValue json, String pointer, List<Problem> problems) {
        JsonValue ordinals = object(json, "ordinals", pointer, "A body's ordinals", problems);
        if (ordinals == null) {
            return null;
        }
        Map<String, GrammarBody.Ordinal> read = new LinkedHashMap<>();
        for (JsonMember ordinal : ordinals.members()) {
            if (!ordinal.value().isObject()) {
                problems.add(new Problem(pointer + "/ordinals/" + FblDocumentLoader.escape(ordinal.name()), ProblemSeverity.ERROR, "An ordinal is an object with its 'at' (FBL 0.15 4.9)."));
                continue;
            }
            JsonValue at = ordinal.value().get("at");
            List<String> selectors = at != null && at.isString() ? List.of(at.text()) : strings(ordinal.value(), "at");
            read.put(ordinal.name(), new GrammarBody.Ordinal(selectors, ordinal.value().string("same")));
        }
        return read;
    }

    /** The member {@code name} of {@code json} when it is an object; null when absent, and a problem when it is not an object. */
    private static JsonValue object(JsonValue json, String name, String pointer, String what, List<Problem> problems) {
        JsonValue value = json.get(name);
        if (value == null) {
            return null;
        }
        if (!value.isObject()) {
            problems.add(new Problem(pointer + "/" + name, ProblemSeverity.ERROR, what + " is an object."));
            return null;
        }
        return value;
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

    private static Rule readRule(JsonValue json, boolean relation, boolean grammar, String pointer, List<Problem> problems) {
        String type = orEmpty(json.string("type"));
        IdBinding id = null;
        JsonValue idJson = json.get("id");
        if (idJson != null) {
            JsonValue from = idJson.get("from");
            JsonValue sidecar = idJson.get("sidecar");
            id = new IdBinding(from != null ? readSlot(from, pointer + "/id/from", problems) : null, sidecar != null ? sidecar.string("key") : null,
                    sidecar != null ? sidecar.string("kind") : null, sidecar != null ? sidecar.string("ordinal") : null);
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
                attributes.put(a.name(), readAttribute(a.value(), pointer + "/attributes/" + FblDocumentLoader.escape(a.name()), problems));
            }
        }
        JsonValue ins = json.get("insert");
        InsertSettings insert = ins != null ? readInsert(ins, pointer + "/insert", problems) : null;
        RemoveSettings remove = null;
        JsonValue rem = json.get("remove");
        if (rem != null) {
            String container = rem.string("container");
            List<RemoveSettings.Part> parts = new ArrayList<>();
            int index = 0;
            for (JsonValue part : array(rem, "parts")) {
                String at = pointer + "/remove/parts/" + index++;
                if (!part.isObject() || part.string("item") == null || part.string("separator") == null) {
                    problems.add(new Problem(at, ProblemSeverity.ERROR, "A part of a remove names its item and its separator (FBL 0.16 6.2)."));
                    continue;
                }
                parts.add(new RemoveSettings.Part(part.string("item"), part.string("separator")));
            }
            remove = new RemoveSettings(strings(rem, "cascade"), "remove-when-empty".equals(container) || "remove-empty-levels".equals(container),
                    "remove-empty-levels".equals(container), "keep".equals(rem.string("leadingComments")), parts, rem.string("whole"));
        }
        JsonValue source = json.get("source");
        JsonValue target = json.get("target");
        // The grammar family's object form (FBL 0.11 §4.9) says the entry may open a block too, and how one is written.
        JsonValue opens = json.get("opens");
        Rule.Opens opensWith = null;
        if (opens != null && opens.isObject()) {
            String open = opens.string("open");
            String close = opens.string("close");
            if (open != null && !open.isEmpty() && close != null && !close.isEmpty()) {
                opensWith = new Rule.Opens(open, close);
            } else {
                problems.add(new Problem(pointer + "/opens", ProblemSeverity.ERROR, "A rule's opens gives its open and its close, each a text (FBL 0.11 4.9)."));
            }
        }
        return new Rule(
                orEmpty(json.string("name")),
                type,
                relation,
                json.string("at"),
                json.string("line"),
                optionalStrings(json, "within"),
                json.isTrue("opens") || (opens != null && opens.isObject()),
                json.isTrue("caseInsensitive"),
                strings(json, "files"),
                json.string("when"),
                id,
                parent,
                attributes,
                source != null ? readAttribute(source, pointer + "/source", problems) : null,
                target != null ? readAttribute(target, pointer + "/target", problems) : null,
                insert,
                remove,
                "snapshot".equals(json.string("undo")),
                readOnly(json),
                optionalStrings(json, "origins"),
                opensWith,
                json.isTrue("selectedView"),
                null);
    }

    /** A rule's or a block's {@code insert} (FBL §6.2). */
    private static InsertSettings readInsert(JsonValue ins, String pointer, List<Problem> problems) {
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
        return new InsertSettings(place, before, ins.string("container"), create, strings(ins, "keys"), ins.string("emit"), ins.string("skeleton"),
                ins.string("when"), constant(ins.get("constant")), refusals(ins), "after-first".equals(ins.string("newKeys")), readContinues(ins, pointer, problems));
    }

    /** An insert's {@code continues} (FBL 0.16 §6.2); null without. */
    private static InsertSettings.Continues readContinues(JsonValue ins, String pointer, List<Problem> problems) {
        JsonValue continues = object(ins, "continues", pointer, "An insert's continues", problems);
        if (continues == null) {
            return null;
        }
        String at = pointer + "/continues";
        Map<String, Slot> same = new LinkedHashMap<>();
        JsonValue s = object(continues, "same", at, "A continues' same", problems);
        if (s != null) {
            for (JsonMember key : s.members()) {
                if (key.value().isObject()) {
                    same.put(key.name(), readSlot(key.value(), at + "/same/" + FblDocumentLoader.escape(key.name()), problems));
                } else {
                    problems.add(new Problem(at + "/same/" + FblDocumentLoader.escape(key.name()), ProblemSeverity.ERROR, "A slot of continues' same is an object."));
                }
            }
        }
        if (continues.string("at") == null || continues.string("separator") == null || continues.string("emit") == null) {
            problems.add(new Problem(at, ProblemSeverity.ERROR, "An insert's continues names its at, its separator and its emit (FBL 0.16 6.2)."));
            return null;
        }
        return new InsertSettings.Continues(continues.string("at"), same, continues.string("separator"), continues.string("emit"));
    }

    static Slot readSlot(JsonValue json, String pointer, List<Problem> problems) {
        return new Slot(json.string("key"), json.string("attribute"), json.isTrue("text"), json.string("child"), json.string("group"), json.string("parent"),
                json.string("capture"), json.string("value"), json.string("word"), json.isTrue("flag"), json.isTrue("continuation"),
                new GrammarSlot(json.string("node"), json.string("match"), readEscape(json, pointer, problems), null, readSplit(json, pointer, problems), null,
                        null, null, null, json.isTrue("name"), json.string("ordinal"), readExpand(json, pointer, problems)));
    }

    /** A slot's {@code expand} (FBL 0.15 §4.9): {@code true}, or an object whose {@code keywords} map texts to the IRIs they stand for; null without. */
    private static GrammarSlot.Expand readExpand(JsonValue json, String pointer, List<Problem> problems) {
        JsonValue expand = json.get("expand");
        if (expand == null || expand.kind() == JsonValue.Kind.FALSE) {
            return null;
        }
        if (expand.kind() == JsonValue.Kind.TRUE) {
            return new GrammarSlot.Expand(null);
        }
        if (!expand.isObject()) {
            problems.add(new Problem(pointer + "/expand", ProblemSeverity.ERROR, "A slot's expand is true, or an object with its keywords (FBL 0.15 4.9)."));
            return null;
        }
        JsonValue keywords = object(expand, "keywords", pointer + "/expand", "An expand's keywords", problems);
        return new GrammarSlot.Expand(keywords == null ? null : stringMap(keywords, pointer + "/expand/keywords"));
    }

    /** What an attribute binding adds of the grammar family to its slot (FBL 0.9 to 0.18, §5.2). */
    private static Slot readAttributeSlot(JsonValue json, String pointer, List<Problem> problems) {
        String holds = json.string("holds");
        return new Slot(json.string("key"), json.string("attribute"), json.isTrue("text"), json.string("child"), json.string("group"), json.string("parent"),
                json.string("capture"), json.string("value"), json.string("word"), json.isTrue("flag") || holds != null, json.isTrue("continuation"),
                new GrammarSlot(json.string("node"), json.string("match"), readEscape(json, pointer, problems), holds, readSplit(json, pointer, problems),
                        json.string("separator"), readItems(json, pointer, problems), readSlots(json, "gather", pointer, "An attribute's gather is a list of slots (FBL 0.11 5.2).",
                                "A gathered slot is an object.", problems),
                        readSlots(json, "or", pointer, "An attribute's or is a list of slots (FBL 0.15 4.9).", "A further slot is an object.", problems),
                        json.isTrue("name"), json.string("ordinal"), readExpand(json, pointer, problems)));
    }

    /** An attribute's {@code gather} (FBL 0.11 §5.2) or {@code or} (FBL 0.15 §4.9): further slots of the same entry. */
    private static List<Slot> readSlots(JsonValue json, String name, String pointer, String notAList, String notAnObject, List<Problem> problems) {
        List<Slot> slots = new ArrayList<>();
        JsonValue list = json.get(name);
        if (list == null) {
            return slots;
        }
        if (!list.isArray()) {
            problems.add(new Problem(pointer + "/" + name, ProblemSeverity.ERROR, notAList));
            return slots;
        }
        int index = 0;
        for (JsonMember member : list.members()) {
            String at = pointer + "/" + name + "/" + index++;
            if (!member.value().isObject()) {
                problems.add(new Problem(at, ProblemSeverity.ERROR, notAnObject));
            } else {
                slots.add(readSlot(member.value(), at, problems));
            }
        }
        return slots;
    }

    /** A slot's {@code items} (FBL 0.12 §5.2): per item attribute, its {@code {node}} slot; null without. */
    private static Map<String, Slot> readItems(JsonValue json, String pointer, List<Problem> problems) {
        JsonValue items = json.get("items");
        if (items == null) {
            return null;
        }
        Map<String, Slot> read = new LinkedHashMap<>();
        if (!items.isObject()) {
            problems.add(new Problem(pointer + "/items", ProblemSeverity.ERROR, "A slot's items is an object from each item attribute to its slot (FBL 0.12 5.2)."));
            return read;
        }
        for (JsonMember item : items.members()) {
            String at = pointer + "/items/" + FblDocumentLoader.escape(item.name());
            if (!item.value().isObject()) {
                problems.add(new Problem(at, ProblemSeverity.ERROR, "An item attribute's slot is an object."));
            } else {
                read.put(item.name(), readSlot(item.value(), at, problems));
            }
        }
        return read;
    }

    /**
     * A slot's {@code escape} (FBL 0.11 §5.2), {@code {"with": "\\", "quote": "\""}}, one character each, and its
     * {@code requote} (FBL 0.15 §5.2), one character too when it is given.
     */
    private static SlotEscape readEscape(JsonValue json, String pointer, List<Problem> problems) {
        JsonValue escape = object(json, "escape", pointer, "A slot's escape", problems);
        if (escape == null) {
            return null;
        }
        String with = escape.string("with");
        String quote = escape.string("quote");
        if (with == null || with.length() != 1 || quote == null || quote.length() != 1) {
            problems.add(new Problem(pointer + "/escape", ProblemSeverity.ERROR, "A slot's escape gives 'with' and 'quote', one character each (FBL 0.11 5.2)."));
            return null;
        }
        Character requote = null;
        if (escape.get("requote") != null) {
            String text = escape.string("requote");
            if (text == null || text.length() != 1) {
                problems.add(new Problem(pointer + "/escape", ProblemSeverity.ERROR, "A slot's escape gives 'requote' as one character (FBL 0.15 5.2)."));
                return null;
            }
            requote = text.charAt(0);
        }
        Map<Character, Character> sequences = new LinkedHashMap<>();
        JsonValue s = object(escape, "sequences", pointer + "/escape", "An escape's sequences", problems);
        if (s != null) {
            for (JsonMember sequence : s.members()) {
                String stands = sequence.value().isString() ? sequence.value().text() : null;
                if (sequence.name().length() != 1 || stands == null || stands.length() != 1) {
                    problems.add(new Problem(pointer + "/escape/sequences/" + FblDocumentLoader.escape(sequence.name()), ProblemSeverity.ERROR,
                            "A sequence is one character after 'with', standing for one character (FBL 0.15 5.2)."));
                    continue;
                }
                sequences.put(sequence.name().charAt(0), stands.charAt(0));
            }
        }
        Map<Character, Integer> unicode = new LinkedHashMap<>();
        JsonValue u = object(escape, "unicode", pointer + "/escape", "An escape's unicode", problems);
        if (u != null) {
            for (JsonMember sequence : u.members()) {
                Integer digits = sequence.value().typed() instanceof Long number && number >= 1 && number <= 8 ? number.intValue() : null;
                if (sequence.name().length() != 1 || digits == null) {
                    problems.add(new Problem(pointer + "/escape/unicode/" + FblDocumentLoader.escape(sequence.name()), ProblemSeverity.ERROR,
                            "A unicode sequence is one letter after 'with', with the number of hexadecimal digits that follow it (FBL 0.15 5.2)."));
                    continue;
                }
                unicode.put(sequence.name().charAt(0), digits);
            }
        }
        List<Character> writes = new ArrayList<>();
        for (String written : strings(escape, "writes")) {
            if (written.length() == 1) {
                writes.add(written.charAt(0));
            } else {
                problems.add(new Problem(pointer + "/escape/writes", ProblemSeverity.ERROR, "An escape writes single characters by their sequence (FBL 0.15 5.2)."));
            }
        }
        return new SlotEscape(with.charAt(0), quote.charAt(0), requote, sequences, unicode, writes);
    }

    /** A slot's {@code split} (FBL 0.13 §4.9): a text of one character or more. */
    private static String readSplit(JsonValue json, String pointer, List<Problem> problems) {
        JsonValue split = json.get("split");
        if (split == null) {
            return null;
        }
        if (!split.isString() || split.text().isEmpty()) {
            problems.add(new Problem(pointer + "/split", ProblemSeverity.ERROR, "A slot's split is a text of one character or more (FBL 0.13 4.9)."));
            return null;
        }
        if (json.get("items") != null) {
            problems.add(new Problem(pointer + "/split", ProblemSeverity.ERROR, "A slot's split never stands beside items (FBL 0.13 14.1)."));
        }
        return split.text();
    }

    private static AttributeBinding readAttribute(JsonValue json, String pointer, List<Problem> problems) {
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
            JsonValue after = c.get("after");
            List<String> afterNames = after != null && after.isArray() ? strings(c, "after") : null;
            create = "end".equals(c.string("at")) ? new CreateChild("", "last", null, true)
                    : pl != null && pl.isObject()
                    ? new CreateChild(orEmpty(c.string("emit")), "before", pl.string("before"), false, afterNames, c.isTrue("pad"))
                    : new CreateChild(orEmpty(c.string("emit")), pl != null && pl.isString() ? pl.text() : "last", null, false, afterNames, c.isTrue("pad"));
        }
        ReferenceBinding reference = null;
        JsonValue r = json.get("reference");
        if (r != null) {
            reference = new ReferenceBinding(strings(r, "to"), orEmpty(r.string("by")));
        }
        JsonValue override = json.get("override");
        JsonValue secondary = json.get("secondary");
        return new AttributeBinding(
                readAttributeSlot(json, pointer, problems),
                json.string("empty"),
                stringMap(json.get("absent"), "insert"),
                json.get("default"),
                decimals,
                "keep-precision".equals(json.string("time")),
                json.string("style"),
                reference,
                map,
                override != null ? readSlot(override, pointer + "/override", problems) : null,
                "html-paragraphs".equals(json.string("content")),
                create,
                readOnly(json),
                scalarReading(json),
                refusals(json),
                secondary != null && secondary.isObject() ? readSlot(secondary, pointer + "/secondary", problems) : null);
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
