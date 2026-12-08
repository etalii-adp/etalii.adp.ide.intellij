package etalii.adp.fbl.support;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import etalii.adp.fbl.FblElement;
import etalii.adp.fbl.FblOptions;
import etalii.adp.fbl.Finding;
import etalii.adp.fbl.document.FblBinding;
import etalii.adp.fbl.history.OpenBody;
import etalii.adp.fbl.history.UndoResult;
import etalii.adp.fbl.plan.ChangePosition;
import etalii.adp.fbl.plan.ModelChange;
import etalii.adp.fbl.plan.PlanResult;
import etalii.adp.fbl.plan.SettingPosition;
import etalii.adp.fbl.registration.BlockMember;
import etalii.adp.fbl.registration.OpenRegistration;

/**
 * A requirement document as the Hierarchical Requirement Designer sees it, standing in for DESL in the fixture run as
 * {@link NaturalIds} stands in for DISL: a port of the other hosts' {@code HierarchicalRequirementDocument}. The input
 * is a body, or a registration with its body beside it (FBL 0.7 §8.1). What it adds to the library is what
 * {@code definitions/designers/hierarchical-requirement.des} says and FBL does not: the attributes' types and which hold
 * many values, the binding types it maps as unreadable, the counter ids with their placeholders and marks (DESL 0.2
 * §5.3.5), the assessments' ids by place, the enumerations' keys, and the members of the lists (DESL 0.2 §5.5, §7.7.2).
 * Of a fixture's findings the run compares those the library reports: the FBL codes and {@code std.unparseable},
 * {@code std.unreadableEntry} and {@code std.duplicateId}. The others are DESL's.
 */
public final class HierarchicalRequirement {

    /** An attribute of the specification's metamodel: its type and whether it holds many values. */
    private record Attribute(String type, boolean many) {
    }

    /** A list the registration keeps: its block, the type and id prefix of its members, and the attribute of an entry that implies one. */
    private record ListBlock(String block, String type, String prefix, String attribute) {
    }

    /** An entry of the body with the id the designer gives it, and whether it was a placeholder. */
    private record Entry(FblElement element, String id, boolean placeholder) {
    }

    /** An element of a requirement document as the designer holds it. */
    public record DesignerElement(String id, String type, String parentId, Map<String, Object> attributes) {
    }

    /** A file beside a registration: its name and its bytes. */
    public record BesideFile(String name, byte[] bytes) {
    }

    // ---- the specification, as hierarchical-requirement.des gives it ----

    private static final Map<String, Map<String, Attribute>> TYPES = new LinkedHashMap<>();
    private static final Map<String, Map<String, String>> ENUMS = new LinkedHashMap<>();
    private static final Set<String> UNREADABLE_TYPES = Set.of("Unreadable");
    private static final Map<String, List<BlockMember>> INITIAL = Map.of(
            "tags", List.of(),
            "categories", List.of(new BlockMember("functional", "blue"), new BlockMember("non-functional", "purple"), new BlockMember("technical", "brown")),
            "states", List.of(new BlockMember("proposed", "gray"), new BlockMember("accepted", "green"), new BlockMember("rejected", "red"),
                    new BlockMember("done", "blue")));
    private static final List<ListBlock> LISTS = List.of(
            new ListBlock("tags", "Tag", "tag/", "tags"),
            new ListBlock("categories", "Category", "category/", "category"),
            new ListBlock("states", "State", "state/", "state"));

    static {
        type("Item", "title", "string", "description", "text", "tags", "string*", "collapsed", "bool");
        type("Requirement", "title", "string", "description", "text", "tags", "string*", "category", "string", "state", "string", "collapsed", "bool");
        type("Assessment", "kind", "AssessmentKind", "about", "string", "text", "string", "detail", "text", "resolved", "bool");
        type("Tag", "name", "string", "colour", "Colour");
        type("Category", "name", "string", "colour", "Colour");
        type("State", "name", "string", "colour", "Colour");
        type("Filter", "name", "string", "query", "string");
        type("Column", "level", "string", "width", "int");
        Map<String, String> colour = new LinkedHashMap<>();
        for (String name : List.of("default", "gray", "brown", "orange", "yellow", "green", "blue", "purple", "pink", "red")) {
            colour.put(name, name);
        }
        ENUMS.put("Colour", colour);
        Map<String, String> kind = new LinkedHashMap<>();
        kind.put("question", "Question");
        kind.put("remark", "Remark");
        kind.put("warning", "Warning");
        kind.put("idea", "Idea");
        ENUMS.put("AssessmentKind", kind);
    }

    /** Adds a type of the metamodel: attribute names and types in pairs, a type ending in {@code *} holding many values. */
    private static void type(String name, String... pairs) {
        Map<String, Attribute> attributes = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            String type = pairs[i + 1];
            boolean many = type.endsWith("*");
            attributes.put(pairs[i], new Attribute(many ? type.substring(0, type.length() - 1) : type, many));
        }
        TYPES.put(name, attributes);
    }

    private static Attribute definitionOf(String type, String attribute) {
        Map<String, Attribute> attributes = TYPES.get(type);
        return attributes == null ? null : attributes.get(attribute);
    }

    public static String typeOf(String type, String attribute) {
        Attribute definition = definitionOf(type, attribute);
        return definition == null ? null : definition.type();
    }

    public static boolean many(String type, String attribute) {
        Attribute definition = definitionOf(type, attribute);
        return definition != null && definition.many();
    }

    /** Whether the binding under test is the Hierarchical Requirement Designer's. */
    public static boolean isHierarchicalRequirement(String bindingReference) {
        String file = bindingReference.substring(0, bindingReference.lastIndexOf('#'));
        return file.endsWith("hierarchical-requirement.fbl");
    }

    /** The reading's options for a body named {@code fileName}: the types, the many attributes and the unreadable types. */
    public static FblOptions options(String fileName) {
        return FblOptions.DEFAULT.withFileName(fileName).withAttributeType(HierarchicalRequirement::typeOf).withMany(HierarchicalRequirement::many)
                .withUnreadableTypes(UNREADABLE_TYPES);
    }

    // ---- the document ----

    private static final String ITEM = "Item";
    private static final String REQUIREMENT = "Requirement";
    private static final Set<String> LIBRARY_CODES = Set.of("std.unparseable", "std.unreadableEntry", "std.duplicateId");
    private static final Pattern WRITTEN_ID = Pattern.compile("^[ \\t]*[-*+][ \\t]+(\\S+)");
    private static final Pattern COUNTER_ID = Pattern.compile("^(?:ITEM|REQ)-(\\d+)$");

    private final OpenBody body;
    private final OpenRegistration registration;

    private HierarchicalRequirement(OpenBody body, OpenRegistration registration) {
        this.body = body;
        this.registration = registration;
        if (registration == null) {
            return;
        }
        registration.setAbsentMembers(block -> {
            if (LISTS.stream().noneMatch(list -> list.block().equals(block))) {
                return null;
            }
            List<BlockMember> members = members(block);
            return members.isEmpty() ? null : members;
        });
        if (body != null) {
            Set<String> ids = new HashSet<>();
            for (Entry entry : entries()) {
                ids.add(entry.id());
            }
            registration.setKnownIds(ids);
        }
    }

    /** The input of a fixture: a body, or a registration (an {@code .adp} input) with the body {@code bodyOf} finds beside it, when there is one. */
    public static HierarchicalRequirement open(byte[] input, String inputName, FblBinding binding, Function<OpenRegistration, BesideFile> bodyOf) {
        if (!inputName.toLowerCase().endsWith(".adp")) {
            return new HierarchicalRequirement(OpenBody.open(input, binding, options(inputName)), null);
        }
        OpenRegistration registration = OpenRegistration.open(input, binding.registration());
        BesideFile beside = bodyOf.apply(registration);
        return new HierarchicalRequirement(beside == null ? null : OpenBody.open(beside.bytes(), binding, options(beside.name())), registration);
    }

    /** The bytes a step changes: the registration's when the input is one, else the body's. */
    public byte[] bytes() {
        return registration != null ? registration.bytes() : body.bytes();
    }

    public boolean unreadable() {
        return body != null && body.model().unreadable();
    }

    private static String prefix(String type) {
        return type.equals(ITEM) ? "ITEM-" : "REQ-";
    }

    private static String counter(String type, int number) {
        return prefix(type) + String.format("%04d", number);
    }

    private static int numberOf(Object id) {
        if (!(id instanceof String text)) {
            return 0;
        }
        Matcher matcher = COUNTER_ID.matcher(text);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : 0;
    }

    private static String markOf(String type) {
        return type.equals(ITEM) ? "lastItem" : "lastRequirement";
    }

    private FblElement marks() {
        return body.model().elements().stream().filter(element -> element.type().equals("Marks")).findFirst().orElse(null);
    }

    /**
     * The findings of the reading: the body's and the registration's. A placeholder is no duplicate to DESL, which numbers
     * it before ids are compared, so a duplicate the library reports at a placeholder is left out.
     */
    public List<Finding> findings(String inputName) {
        List<Finding> findings = new ArrayList<>();
        if (body != null) {
            Set<Integer> placeholders = new HashSet<>();
            for (Entry entry : entries()) {
                if (entry.placeholder()) {
                    placeholders.add(entry.element().line());
                }
            }
            for (Finding finding : body.model().findings()) {
                if (!(finding.code().equals("std.duplicateId") && finding.location() != null && placeholders.contains(finding.location().line()))) {
                    findings.add(finding);
                }
            }
        }
        if (registration != null) {
            findings.addAll(registration.findings(inputName));
        }
        return findings;
    }

    /** The document's elements as the designer has them: its entries by their ids, their values as it holds them, then the members of its lists and the stored filters. */
    public List<DesignerElement> elements() {
        if (body == null) {
            return List.of();
        }
        List<Entry> entries = entries();
        Map<String, String> ids = new HashMap<>();
        for (Entry entry : entries) {
            ids.put(entry.element().id(), entry.id());
        }
        Set<String> collapsed = new HashSet<>();
        List<BlockMember> stored = registration == null ? null : registration.blockEntries("collapsed");
        for (BlockMember member : stored == null ? List.<BlockMember>of() : stored) {
            if (member.value().equals("yes")) {
                collapsed.add(member.key());
            }
        }
        List<DesignerElement> elements = new ArrayList<>();
        for (Entry entry : entries) {
            FblElement element = entry.element();
            Map<String, Object> attributes = new LinkedHashMap<>();
            for (Map.Entry<String, Object> attribute : element.attributes().entrySet()) {
                attributes.put(attribute.getKey(), view(element.type(), attribute.getKey(), attribute.getValue()));
            }
            Map<String, Attribute> declared = TYPES.getOrDefault(element.type(), Map.of());
            for (Map.Entry<String, Attribute> attribute : declared.entrySet()) {
                if (attributes.get(attribute.getKey()) != null) {
                    continue;
                }
                String type = attribute.getValue().type();
                attributes.put(attribute.getKey(), attribute.getValue().many() ? List.of()
                        : type.equals("bool") ? Boolean.FALSE : type.equals("string") || type.equals("text") ? "" : null);
            }
            // Without a registration nothing is collapsed (DESL 0.2 §7.7.1).
            if (element.type().equals(ITEM) || element.type().equals(REQUIREMENT)) {
                attributes.put("collapsed", collapsed.contains(entry.id()));
            }
            String parentId = element.parentId() == null ? null : ids.getOrDefault(element.parentId(), element.parentId());
            elements.add(new DesignerElement(entry.id(), element.type(), parentId, attributes));
        }
        for (ListBlock list : LISTS) {
            for (BlockMember member : members(list.block())) {
                Map<String, Object> attributes = new LinkedHashMap<>();
                attributes.put("name", member.key());
                attributes.put("colour", member.value());
                elements.add(new DesignerElement(list.prefix() + lowerAscii(member.key()), list.type(), null, attributes));
            }
        }
        List<BlockMember> filters = registration == null ? null : registration.blockEntries("filters");
        for (BlockMember filter : filters == null ? List.<BlockMember>of() : filters) {
            Map<String, Object> attributes = new LinkedHashMap<>();
            attributes.put("name", filter.key());
            attributes.put("query", filter.value());
            elements.add(new DesignerElement("filter/" + filter.key(), "Filter", null, attributes));
        }
        return elements;
    }

    /**
     * Plans and applies a fixture's edit, one change or a list of them, as one edit (FBL §6.4). A setting goes to the
     * registration. The first change that is no save also numbers the placeholders and sets the marks (DESL 0.2 §5.3.5).
     */
    public PlanResult change(JsonElement edit) {
        if (edit.isJsonObject() && edit.getAsJsonObject().has("setting")) {
            return registration.change(settingOf(edit.getAsJsonObject().getAsJsonObject("setting")));
        }
        if (body == null) {
            throw new IllegalStateException("The fixture changes a body it does not have.");
        }
        if (edit.isJsonObject() && edit.getAsJsonObject().has("save")) {
            return body.change(new ModelChange.Save());
        }
        List<Entry> entries = entries();
        List<ModelChange> changes = new ArrayList<>();
        Map<String, Map<String, Object>> sets = new LinkedHashMap<>();
        List<String> added = new ArrayList<>();
        List<JsonElement> parts = new ArrayList<>();
        if (edit.isJsonArray()) {
            edit.getAsJsonArray().forEach(parts::add);
        } else {
            parts.add(edit);
        }
        for (JsonElement element : parts) {
            JsonObject part = element.getAsJsonObject();
            if (part.has("set")) {
                JsonObject set = part.getAsJsonObject("set");
                int occurrence = set.has("occurrence") ? set.get("occurrence").getAsInt() : 1;
                Entry entry = find(entries, set.get("element").getAsString(), occurrence);
                if (entry == null) {
                    continue;
                }
                Map<String, Object> attributes = sets.computeIfAbsent(entry.element().id(), key -> new LinkedHashMap<>());
                for (Map.Entry<String, JsonElement> value : set.getAsJsonObject("attributes").entrySet()) {
                    attributes.put(value.getKey(), stored(entry.element().type(), value.getKey(), valueOf(value.getValue())));
                }
                if (attributes.get("id") instanceof String id) {
                    added.add(id);
                }
            } else if (part.has("add")) {
                JsonObject add = part.getAsJsonObject("add");
                String type = add.get("type").getAsString();
                if (!type.equals(ITEM) && !type.equals(REQUIREMENT) && !type.equals("Assessment")) {
                    continue;
                }
                Map<String, Object> attributes = new LinkedHashMap<>();
                if (add.has("attributes")) {
                    for (Map.Entry<String, JsonElement> value : add.getAsJsonObject("attributes").entrySet()) {
                        attributes.put(value.getKey(), stored(type, value.getKey(), valueOf(value.getValue())));
                    }
                }
                if (type.equals("Assessment")) {
                    attributes.putIfAbsent("resolved", "false");
                }
                String id = type.equals("Assessment") || !add.has("id") ? null : add.get("id").getAsString();
                if (id != null) {
                    added.add(id);
                }
                changes.add(new ModelChange.Add(type, id, attributes, library(entries, add.get("parent")), null, positionOf(entries, add.get("position"))));
            } else if (part.has("remove")) {
                Entry entry = find(entries, part.getAsJsonObject("remove").get("element").getAsString(), 1);
                if (entry != null) {
                    changes.add(new ModelChange.Remove(entry.element().id()));
                }
            } else if (part.has("move")) {
                JsonObject move = part.getAsJsonObject("move");
                Entry moved = find(entries, move.get("element").getAsString(), 1);
                changes.add(new ModelChange.Move(moved.element().id(), library(entries, move.get("parent")), positionOf(entries, move.get("position"))));
            } else {
                throw new IllegalStateException("Unknown fixture edit: " + part + ".");
            }
        }
        numbering(entries, sets, changes, added);
        List<ModelChange> all = new ArrayList<>();
        for (Map.Entry<String, Map<String, Object>> set : sets.entrySet()) {
            all.add(new ModelChange.Set(set.getKey(), set.getValue()));
        }
        all.addAll(changes);
        return body.changeAll(all);
    }

    /** The bytes of the body beside a registration, or of the body that is the input; null when there is none. */
    public byte[] bodyBytes() {
        return body == null ? null : body.bytes();
    }

    public UndoResult undo() {
        return registration != null ? registration.undo(null) : body.undo(null);
    }

    public UndoResult redo() {
        return registration != null ? registration.redo(null) : body.redo(null);
    }

    /**
     * What the first edit writes besides itself (DESL 0.2 §5.3.5): a number for every placeholder, the next of its kind
     * in reading order, and the marks, set to the last number given of each kind, by setting the mark line or, when there
     * is none, adding it. Only the mark of a kind this edit gives a number to is set; the other is left as it is.
     */
    private void numbering(List<Entry> entries, Map<String, Map<String, Object>> sets, List<ModelChange> changes, List<String> added) {
        FblElement marks = marks();
        Map<String, Integer> given = new LinkedHashMap<>();
        for (Entry entry : entries) {
            if (!entry.placeholder()) {
                continue;
            }
            sets.computeIfAbsent(entry.element().id(), key -> new LinkedHashMap<>()).put("id", entry.id());
            given.merge(entry.element().type(), numberOf(entry.id()), Math::max);
        }
        for (String id : added) {
            given.merge(id.startsWith(prefix(ITEM)) ? ITEM : REQUIREMENT, numberOf(id), Math::max);
        }
        if (given.isEmpty()) {
            return;
        }
        Map<String, Object> update = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> kind : given.entrySet()) {
            String type = kind.getKey();
            String mark = markOf(type);
            Object written = marks == null ? null : marks.attributes().get(mark);
            int last = Math.max(kind.getValue(), numberOf(written));
            for (Entry entry : entries) {
                if (entry.element().type().equals(type)) {
                    last = Math.max(last, numberOf(entry.id()));
                }
            }
            if (!counter(type, last).equals(written)) {
                update.put(mark, counter(type, last));
            }
        }
        if (update.isEmpty()) {
            return;
        }
        if (marks == null) {
            changes.add(0, new ModelChange.Add("Marks", null, update));
        } else {
            sets.put(marks.id(), update);
        }
    }

    /**
     * The body's entries by the designer's ids: an item or a requirement by the id written on its line, a placeholder by
     * the number it is given, the next of its kind after the mark and every number the document holds, in reading order;
     * an assessment by its place.
     */
    private List<Entry> entries() {
        List<FblElement> elements = body.model().elements();
        String[] lines = new String(body.bytes(), UTF_8).split("\n", -1);
        FblElement marks = marks();
        Map<FblElement, String> written = new LinkedHashMap<>();
        for (FblElement element : elements) {
            if (!element.type().equals(ITEM) && !element.type().equals(REQUIREMENT)) {
                continue;
            }
            String line = element.line() > 0 && element.line() <= lines.length ? lines[element.line() - 1] : "";
            Matcher matcher = WRITTEN_ID.matcher(line);
            written.put(element, matcher.find() ? matcher.group(1) : element.id());
        }
        Map<String, Integer> next = new HashMap<>();
        for (String type : List.of(ITEM, REQUIREMENT)) {
            int highest = marks == null ? 0 : numberOf(marks.attributes().get(markOf(type)));
            for (Map.Entry<FblElement, String> entry : written.entrySet()) {
                if (entry.getKey().type().equals(type)) {
                    highest = Math.max(highest, numberOf(entry.getValue()));
                }
            }
            next.put(type, highest);
        }
        List<Entry> entries = new ArrayList<>();
        int assessments = 0;
        for (FblElement element : elements) {
            if (element.type().equals(ITEM) || element.type().equals(REQUIREMENT)) {
                String id = written.get(element);
                if (!id.equals(prefix(element.type()) + "NEW")) {
                    entries.add(new Entry(element, id, false));
                    continue;
                }
                int number = next.get(element.type()) + 1;
                next.put(element.type(), number);
                entries.add(new Entry(element, counter(element.type(), number), true));
            } else if (element.type().equals("Assessment")) {
                entries.add(new Entry(element, "assessment/" + assessments++, false));
            }
        }
        return entries;
    }

    /** The members of a list (DESL 0.2 §5.5, §7.7.2): its block when there is one, else its initial members and then those the body implies, in their order. */
    private List<BlockMember> members(String block) {
        List<BlockMember> kept = registration == null ? null : registration.blockEntries(block);
        if (kept != null) {
            return kept;
        }
        List<BlockMember> members = new ArrayList<>(INITIAL.getOrDefault(block, List.of()));
        String attribute = LISTS.stream().filter(list -> list.block().equals(block)).findFirst().orElseThrow().attribute();
        if (body == null) {
            return members;
        }
        for (FblElement element : body.model().elements()) {
            if (!element.type().equals(ITEM) && !element.type().equals(REQUIREMENT)) {
                continue;
            }
            Object value = element.attributes().get(attribute);
            List<String> names = new ArrayList<>();
            if (value instanceof List<?> list) {
                for (Object name : list) {
                    if (name instanceof String text) {
                        names.add(text);
                    }
                }
            } else if (value instanceof String text) {
                names.add(text);
            }
            for (String name : names) {
                if (members.stream().noneMatch(member -> lowerAscii(member.key()).equals(lowerAscii(name)))) {
                    members.add(new BlockMember(name, "default"));
                }
            }
        }
        return members;
    }

    private static String lowerAscii(String text) {
        StringBuilder output = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            output.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return output.toString();
    }

    /** A fixture's {@code setting} edit as the model change it names (FBL 0.7 §15.3). */
    private static ModelChange settingOf(JsonObject setting) {
        JsonObject position = setting.has("position") && setting.get("position").isJsonObject() ? setting.getAsJsonObject("position") : null;
        return new ModelChange.Setting(setting.get("block").getAsString(), setting.get("key").getAsString(), text(setting.get("value")),
                position == null ? null : new SettingPosition(position.has("index") ? position.get("index").getAsInt() : null, text(position.get("after")),
                        text(position.get("before"))),
                text(setting.get("rename")), setting.has("remove") && setting.get("remove").getAsBoolean());
    }

    private static String text(JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : null;
    }

    private static Entry find(List<Entry> entries, String id, int occurrence) {
        int seen = 0;
        for (Entry entry : entries) {
            if (entry.id().equals(id) && ++seen == occurrence) {
                return entry;
            }
        }
        return null;
    }

    /** The library's id of the element the designer knows as {@code id}; null for the top level. */
    private static String library(List<Entry> entries, JsonElement id) {
        String text = text(id);
        if (text == null) {
            return null;
        }
        Entry entry = find(entries, text, 1);
        return entry != null ? entry.element().id() : text;
    }

    /** A fixture's position, its sibling named by the library's id (FBL §11.2). */
    private static ChangePosition positionOf(List<Entry> entries, JsonElement value) {
        if (value == null || !value.isJsonObject()) {
            return null;
        }
        JsonObject position = value.getAsJsonObject();
        if (position.has("index")) {
            return ChangePosition.at(position.get("index").getAsInt());
        }
        if (position.has("after")) {
            return new ChangePosition(null, library(entries, position.get("after")), null);
        }
        if (position.has("before")) {
            return new ChangePosition(null, null, library(entries, position.get("before")));
        }
        throw new IllegalStateException("Unknown fixture position: " + position + ".");
    }

    /** A fixture's value as the model has it: a whole number is a long, any other number a double. */
    private static Object valueOf(JsonElement value) {
        if (value.isJsonArray()) {
            List<Object> items = new ArrayList<>();
            value.getAsJsonArray().forEach(item -> items.add(valueOf(item)));
            return items;
        }
        if (!value.isJsonPrimitive()) {
            return null;
        }
        JsonPrimitive primitive = value.getAsJsonPrimitive();
        if (primitive.isString()) {
            return primitive.getAsString();
        }
        if (primitive.isBoolean()) {
            return primitive.getAsBoolean();
        }
        try {
            return Long.parseLong(primitive.getAsString());
        } catch (NumberFormatException e) {
            return primitive.getAsDouble();
        }
    }

    /** A value as the designer holds it: an enumeration by its key, a bool as a bool. */
    private static Object view(String type, String attribute, Object value) {
        String declared = typeOf(type, attribute);
        if (declared == null || !(value instanceof String text)) {
            return value;
        }
        Map<String, String> values = ENUMS.get(declared);
        if (values != null) {
            for (Map.Entry<String, String> entry : values.entrySet()) {
                if (entry.getValue().equals(text)) {
                    return entry.getKey();
                }
            }
            return text;
        }
        return declared.equals("bool") ? Boolean.valueOf(text.equals("true")) : text;
    }

    /** A value as the file stores it: an enumeration by its stored form, a bool as its text. */
    private static Object stored(String type, String attribute, Object value) {
        String declared = typeOf(type, attribute);
        if (value instanceof Boolean flag && "bool".equals(declared)) {
            return flag ? "true" : "false";
        }
        Map<String, String> values = declared == null ? null : ENUMS.get(declared);
        return values != null && value instanceof String text ? values.getOrDefault(text, text) : value;
    }

    // ---- the run's reading ----

    private static boolean isLibrarys(String code) {
        return code.startsWith("fbl.") || LIBRARY_CODES.contains(code);
    }

    /** Whether a value the designer holds is the one a fixture lists, in value and in JSON type; a list member by member. */
    private static boolean same(JsonElement expected, Object actual) {
        if (expected == null || expected.isJsonNull()) {
            return actual == null;
        }
        if (expected.isJsonArray()) {
            if (!(actual instanceof List<?> list) || list.size() != expected.getAsJsonArray().size()) {
                return false;
            }
            for (int i = 0; i < list.size(); i++) {
                if (!same(expected.getAsJsonArray().get(i), list.get(i))) {
                    return false;
                }
            }
            return true;
        }
        JsonPrimitive primitive = expected.getAsJsonPrimitive();
        if (primitive.isNumber()) {
            return actual instanceof Number number && number.doubleValue() == primitive.getAsDouble();
        }
        if (primitive.isBoolean()) {
            return actual instanceof Boolean flag && flag == primitive.getAsBoolean();
        }
        return primitive.getAsString().equals(actual);
    }

    /**
     * Holds a requirement document's reading to what a fixture's {@code read} lists: each element, the n-th of its id for
     * the n-th time the fixture lists it, with its type, parent and attributes; and the findings the library reports,
     * exactly. Returns the first difference, or null.
     */
    public String differences(JsonObject read, String name, String inputName) {
        if (read.has("unreadable") && read.get("unreadable").getAsBoolean() != unreadable()) {
            return name + ": unreadable is " + unreadable();
        }
        List<DesignerElement> elements = elements();
        Map<String, Integer> seen = new HashMap<>();
        if (read.has("elements")) {
            for (JsonElement item : read.getAsJsonArray("elements")) {
                JsonObject expected = item.getAsJsonObject();
                String id = expected.get("id").getAsString();
                int occurrence = seen.merge(id, 1, Integer::sum);
                List<DesignerElement> matching = elements.stream().filter(element -> element.id().equals(id)).toList();
                if (matching.size() < occurrence) {
                    return name + ": no element '" + id + "' (occurrence " + occurrence + ") was read; read: "
                            + String.join(", ", elements.stream().map(element -> element.id() + " (" + element.type() + ")").toList());
                }
                DesignerElement found = matching.get(occurrence - 1);
                if (!found.type().equals(expected.get("type").getAsString())) {
                    return name + ": the type of '" + id + "' is " + found.type();
                }
                if (expected.has("parent")) {
                    String parent = text(expected.get("parent"));
                    if (!java.util.Objects.equals(parent, found.parentId())) {
                        return name + ": the parent of '" + id + "' is " + found.parentId() + ", where the fixture reads " + parent;
                    }
                }
                if (expected.has("attributes")) {
                    for (Map.Entry<String, JsonElement> attribute : expected.getAsJsonObject("attributes").entrySet()) {
                        if (!found.attributes().containsKey(attribute.getKey())) {
                            return name + ": '" + attribute.getKey() + "' of '" + id + "' was not read";
                        }
                        if (!same(attribute.getValue(), found.attributes().get(attribute.getKey()))) {
                            return name + ": '" + attribute.getKey() + "' of '" + id + "' is " + found.attributes().get(attribute.getKey())
                                    + ", where the fixture reads " + attribute.getValue();
                        }
                    }
                }
            }
        }
        if (!read.has("findings")) {
            return null;
        }
        List<String> wanted = new ArrayList<>();
        for (JsonElement item : read.getAsJsonArray("findings")) {
            JsonObject finding = item.getAsJsonObject();
            String code = finding.get("rule").getAsString();
            if (isLibrarys(code)) {
                wanted.add(code + " on line " + (finding.has("line") ? finding.get("line").getAsInt() : 0));
            }
        }
        List<String> actual = new ArrayList<>();
        for (Finding finding : findings(inputName)) {
            if (isLibrarys(finding.code())) {
                actual.add(finding.code() + " on line " + (finding.location() == null ? 0 : finding.location().line()));
            }
        }
        wanted.sort(null);
        actual.sort(null);
        return wanted.equals(actual) ? null : name + ": the findings the library reports are " + actual + ", where the fixture lists " + wanted;
    }
}
