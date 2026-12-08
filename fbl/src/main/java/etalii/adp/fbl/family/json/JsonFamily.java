package etalii.adp.fbl.family.json;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

import etalii.adp.fbl.FblOptions;
import etalii.adp.fbl.FindingCodes;
import etalii.adp.fbl.FindingSeverity;
import etalii.adp.fbl.SpliceOperation;
import etalii.adp.fbl.document.AttributeBinding;
import etalii.adp.fbl.document.CreateContainer;
import etalii.adp.fbl.document.FblBinding;
import etalii.adp.fbl.document.InsertSettings;
import etalii.adp.fbl.document.Rule;
import etalii.adp.fbl.plan.NewText;
import etalii.adp.fbl.plan.Plan;
import etalii.adp.fbl.rule.Entry;
import etalii.adp.fbl.rule.InsertRequest;
import etalii.adp.fbl.rule.ReadElement;
import etalii.adp.fbl.rule.SlotChange;
import etalii.adp.fbl.rule.SlotRead;
import etalii.adp.fbl.rule.TreeEntry;
import etalii.adp.fbl.rule.TreeFamily;
import etalii.adp.fbl.rule.TreeValue;
import etalii.adp.fbl.rule.Unreadable;
import etalii.adp.fbl.rule.ValueKind;
import etalii.adp.fbl.rule.ValueStyle;
import etalii.adp.fbl.text.BodyText;
import etalii.adp.fbl.text.Span;
import etalii.adp.fbl.text.TextLine;

/**
 * The {@code json} family (FBL §4.4): an RFC 8259 text read byte for byte, members and items with
 * their own spans and the separator after each, comments refused, duplicate names reported.
 */
public final class JsonFamily extends TreeFamily {

    private final List<Span> leaves = new ArrayList<>();

    public JsonFamily(BodyText text, FblBinding binding, FblOptions options) {
        super(text, binding, options);
    }

    @Override
    public String familyName() {
        return "json";
    }

    @Override
    public List<Span> leaves() {
        return Collections.unmodifiableList(leaves);
    }

    @Override
    public boolean isTrivia(Span gap) {
        byte[] bytes = text().bytes();
        for (int i = gap.start(); i < gap.end(); i++) {
            byte b = bytes[i];
            if (!(b == ' ' || b == '\t' || b == '\r' || b == '\n' || b == '{' || b == '}' || b == '[' || b == ']' || b == ',' || b == ':')) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void parse() {
        JsonValue parsed;
        try {
            parsed = JsonParser.parse(text().bytes(), text().bomLength());
        } catch (JsonSyntaxException error) {
            setUnreadable(new Unreadable(error.offset(), error.getMessage()));
            return;
        }
        TreeValue value = value(parsed);
        TreeEntry root = TreeEntry.root(value.span(), column(value.span().start()), value);
        setRoot(root);
        index(root);
        for (Entry entry : allEntries) {
            if (entry instanceof TreeEntry tree && !tree.isRoot()) {
                tree.setLineSpan(lineSpanOf(tree));
            }
        }
    }

    private int column(int offset) {
        int index = text().lineIndexAt(offset);
        TextLine line = text().lines().get(index);
        return offset - Math.max(line.start(), index == 0 ? text().bomLength() : 0);
    }

    /**
     * The value as the tree keeps it, its strings and literals added to the leaves in the order
     * they are written. A repeated member name is reported once its value is read, and left out.
     */
    private TreeValue value(JsonValue parsed) {
        switch (parsed.kind()) {
            case OBJECT -> {
                TreeValue value = new TreeValue(ValueKind.MAPPING, ValueStyle.BLOCK, parsed.span());
                for (JsonMember each : parsed.members()) {
                    Span keySpan = each.keySpan();
                    leaves.add(keySpan);
                    TreeValue inner = value(each.value());
                    TreeEntry member = TreeEntry.member(each.name(), keySpan, new Span(keySpan.start(), inner.span().end()), column(keySpan.start()), inner);
                    if (!each.duplicate()) {
                        value.entries().add(member);
                    } else {
                        report(FindingCodes.DUPLICATE_KEY, FindingSeverity.WARNING,
                                "The member \"" + each.name() + "\" appears again in this object; only the first is read.", keySpan);
                    }
                    member.setSeparator(each.separator());
                }
                return value;
            }
            case ARRAY -> {
                TreeValue value = new TreeValue(ValueKind.SEQUENCE, ValueStyle.BLOCK, parsed.span());
                for (JsonMember each : parsed.members()) {
                    TreeValue inner = value(each.value());
                    TreeEntry item = TreeEntry.item(inner.span(), column(inner.span().start()), inner);
                    value.entries().add(item);
                    item.setSeparator(each.separator());
                }
                return value;
            }
            case STRING -> {
                leaves.add(parsed.span());
                return new TreeValue(ValueKind.SCALAR, ValueStyle.JSON_STRING, parsed.span(), parsed.text(), parsed.text());
            }
            default -> {
                leaves.add(parsed.span());
                return new TreeValue(ValueKind.SCALAR, ValueStyle.JSON_OTHER, parsed.span(), parsed.text(), parsed.typed());
            }
        }
    }

    /**
     * An entry starts its line when only whitespace precedes it, and ends it when only its
     * separator and whitespace follow; its line span then takes the separator with it.
     * Null when the entry shares a line.
     */
    private Span lineSpanOf(TreeEntry entry) {
        if (!onlyWhitespaceBefore(entry.own().start())) {
            return null;
        }
        byte[] bytes = text().bytes();
        int i = entry.own().end();
        TextLine line = text().lines().get(text().lineIndexAt(Math.max(entry.own().start(), i - 1)));
        while (i < line.contentEnd() && (bytes[i] == ' ' || bytes[i] == '\t')) {
            i++;
        }
        if (i < line.contentEnd() && bytes[i] == ',') {
            i++;
        }
        while (i < line.contentEnd() && (bytes[i] == ' ' || bytes[i] == '\t')) {
            i++;
        }
        if (i != line.contentEnd()) {
            return null;
        }
        return new Span(text().lines().get(text().lineIndexAt(entry.own().start())).start(), line.end());
    }

    // ---- writing ----

    @Override
    public String format(SlotRead read, AttributeBinding binding, Object value) {
        String wire = binding == null ? null : NewText.wire(binding, value, read.wire());
        return wire != null ? quote(wire) : write(value, binding);
    }

    /**
     * A model value as JSON text: a string quoted, a number by the rule of FBL §6.3, a list in one line.
     *
     * @param value the model value, or null
     * @param binding the attribute's binding, or null
     */
    public static String write(Object value, AttributeBinding binding) {
        if (value == null) {
            return "null";
        }
        if (value instanceof String s) {
            return quote(s);
        }
        if (value instanceof Boolean b) {
            return b ? "true" : "false";
        }
        Double n = NewText.tryNumber(value);
        if (n != null) {
            return NewText.number(n, binding == null ? null : binding.decimals());
        }
        if (value instanceof Iterable<?> list) {
            StringBuilder builder = new StringBuilder("[");
            boolean first = true;
            for (Object v : list) {
                if (!first) {
                    builder.append(", ");
                }
                first = false;
                builder.append(write(v, binding));
            }
            return builder.append(']').toString();
        }
        return quote(String.valueOf(value));
    }

    /** A JSON string with the escapes RFC 8785 uses (FBL §6.3). */
    public static String quote(String value) {
        return "\"" + escape(value) + "\"";
    }

    /** The text between the quotes of a JSON string, with the escapes RFC 8785 uses (FBL §6.3). */
    public static String escape(String value) {
        StringBuilder builder = new StringBuilder(value.length() + 2);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> builder.append("\\\"");
                case '\\' -> builder.append("\\\\");
                case '\b' -> builder.append("\\b");
                case '\f' -> builder.append("\\f");
                case '\n' -> builder.append("\\n");
                case '\r' -> builder.append("\\r");
                case '\t' -> builder.append("\\t");
                default -> {
                    if (c < 0x20) {
                        String hex = Integer.toHexString(c);
                        builder.append("\\u").repeat('0', 4 - hex.length()).append(hex);
                    } else {
                        builder.append(c);
                    }
                }
            }
        }
        return builder.toString();
    }

    @Override
    public void write(Plan plan, ReadElement element, List<SlotChange> changes) {
        for (SlotChange change : changes) {
            SlotRead read = change.read();
            if (change.isEmpty() && "remove".equals(change.binding().empty())) {
                if (read.node() instanceof TreeEntry member) {
                    plan.add(SpliceOperation.REMOVE_KEY, removalSpan(member), "");
                }
                continue;
            }
            if (read.present() && read.span() != null) {
                Span span = read.span();
                String written = format(read, change.binding(), change.value());
                if (!written.equals(text().text(span))) {
                    plan.add(SpliceOperation.REPLACE_VALUE, span, written);
                }
                continue;
            }
            TreeValue mapping = mapping((TreeEntry) element.entry(), change.binding().child());
            String key = change.binding().key();
            if (mapping == null || key == null) {
                Plan.refuse("The " + binding().name() + " file has no object to write \"" + (key == null ? "" : key) + "\" in.");
                return;
            }
            String member = quote(key) + ": " + format(read, change.binding(), change.value());
            TreeEntry before = memberBefore(mapping, key, change.rule().wireOrder());
            NewMember added = before == null ? newMember(mapping, member)
                    : new NewMember(before.own().end(), (before.lineSpan() != null ? "," + newlineAt(before.own().end()) + indentation(before.indent()) : ", ") + member);
            plan.add(SpliceOperation.INSERT_KEY, added.offset(), added.offset(), added.text());
        }
    }

    private record NewMember(int offset, String text) {
    }

    private record NewContainer(int offset, String opening) {
    }

    /**
     * Where a missing container is created and how it opens (FBL §6.2 {@code create}): a list under the selector's last
     * name, right after the member {@code create.at.after} names in the parent entry's object, or after that object's
     * last member for {@code create.at: "end"} (FBL 0.4). Null when the rule creates no container, or creates it in a way
     * this family does not write: anywhere but after a member that stands on one line with its siblings.
     */
    private static NewContainer newContainer(InsertSettings settings, TreeEntry parent) {
        String selector = settings.container();
        CreateContainer create = settings.create();
        if (selector == null || create == null || !("after".equals(create.at()) || "end".equals(create.at())) || create.text() != null || selector.startsWith("/")) {
            return null;
        }
        TreeValue mapping = parent == null ? null : parent.value();
        if (mapping == null || mapping.kind() != ValueKind.MAPPING || mapping.entries().isEmpty()) {
            return null;
        }
        List<TreeEntry> entries = mapping.entries();
        TreeEntry member = "end".equals(create.at()) ? entries.get(entries.size() - 1) : create.argument() != null ? mapping.member(create.argument()) : null;
        if (member == null || member.lineSpan() != null) {
            return null;
        }
        String trimmed = selector.replaceAll("/+$", "");
        return new NewContainer(member.own().end(), ", " + quote(trimmed.substring(trimmed.lastIndexOf('/') + 1)) + ": [");
    }

    /**
     * The member a new {@code key} is written right after: the nearest one before it in the rule's key order (FBL §6.1).
     * Null when the order does not place the key, or places it after every member, and it goes last.
     */
    private static TreeEntry memberBefore(TreeValue mapping, String key, List<String> order) {
        int position = order.indexOf(key);
        if (position < 0) {
            return null;
        }
        TreeEntry before = null;
        for (TreeEntry entry : mapping.entries()) {
            int at = entry.name() == null ? -1 : order.indexOf(entry.name());
            if (at >= 0 && at < position) {
                before = entry;
            }
        }
        List<TreeEntry> entries = mapping.entries();
        return before == null || before == entries.get(entries.size() - 1) ? null : before;
    }

    /**
     * A new object entry with its members (FBL §6.3): one member on each line, indented as the members of the entry it is
     * written beside, when that entry is an object written so; else on one line. The layout standalone's library and the
     * Visual Studio Code one write (standalone spec 025, B-12), which the json fixture of FBL 0.8's insert constant states.
     */
    private String newObject(List<String> members, TreeEntry beside) {
        TreeEntry model = beside != null && beside.value().kind() == ValueKind.MAPPING && !beside.value().entries().isEmpty() ? beside.value().entries().get(0) : null;
        if (model == null || model.lineSpan() == null || members.isEmpty()) {
            return "{ " + String.join(", ", members) + " }";
        }
        String newline = newlineAt(beside.own().end());
        StringBuilder text = new StringBuilder("{").append(newline);
        for (int i = 0; i < members.size(); i++) {
            text.append(indentation(model.indent())).append(members.get(i)).append(i < members.size() - 1 ? "," + newline : newline);
        }
        return text.append(indentation(beside.indent())).append('}').toString();
    }

    /** A new member or item after a container's last entry, with the previous entry's separator (FBL §6.3). */
    private NewMember newMember(TreeValue container, String text) {
        if (container.entries().isEmpty()) {
            return new NewMember(container.span().start() + 1, text);
        }
        TreeEntry last = container.entries().get(container.entries().size() - 1);
        if (last.lineSpan() != null) {
            return new NewMember(last.own().end(), "," + newlineAt(last.own().end()) + indentation(last.indent()) + text);
        }
        return new NewMember(last.own().end(), ", " + text);
    }

    @Override
    public void insert(Plan plan, InsertRequest request) {
        InsertSettings insert = request.rule().insert();
        TreeEntry container = insert.container() == null ? null
                : container(insert.container(), request.parent() == null ? null : request.parent().entry(), capturesOf(plan));
        String member = memberKey(request);
        if (member != null) {
            insertMember(plan, request, container, member);
            return;
        }
        NewContainer created = container == null ? newContainer(insert, request.parent() == null ? null : (TreeEntry) request.parent().entry()) : null;
        if (container == null && created == null || container != null && container.value().kind() == ValueKind.SCALAR) {
            Plan.refuse(insert.refusals().or("container", "The " + binding().name() + " file has no " + (insert.container() != null ? insert.container() : "container")
                    + " to add the " + request.rule().type() + " to."));
            return;
        }
        String text;
        if (insert.emit() != null) {
            text = NewText.render(insert.emit(), name -> switch (name) {
                case "id" -> request.id() == null ? null : escape(request.id());
                case "source" -> request.sourceKey() == null ? null : escape(request.sourceKey());
                case "target" -> request.targetKey() == null ? null : escape(request.targetKey());
                default -> {
                    Object v = request.values().get(name);
                    yield v != null ? escape(NewText.plain(v, request.rule().attribute(name))) : null;
                }
            });
        } else {
            List<String> members = members(request);
            List<TreeEntry> entries = container == null ? List.of() : container.value().entries();
            TreeEntry beside = entries.isEmpty() ? null : "start".equals(insert.place()) ? entries.get(0) : entries.get(entries.size() - 1);
            text = newObject(members, beside);
        }
        if (container == null) {
            // A container that encloses its entries on one line cannot be written before an entry that goes inside it, so
            // it is created as its opening and its closing with the entry between them, all three at one offset (FBL §6.2).
            plan.add(SpliceOperation.ENSURE_CONTAINER, created.offset(), created.offset(), created.opening());
            plan.add(SpliceOperation.INSERT_ENTRY, created.offset(), created.offset(), text);
            plan.add(SpliceOperation.ENSURE_CONTAINER, created.offset(), created.offset(), "]");
            return;
        }
        if ("start".equals(insert.place()) && !container.value().entries().isEmpty()) {
            TreeEntry first = container.value().entries().get(0);
            boolean newline = first.lineSpan() != null;
            plan.add(SpliceOperation.INSERT_ENTRY, first.own().start(), first.own().start(),
                    text + (newline ? "," + newlineAt(first.own().start()) + indentation(first.indent()) : ", "));
            return;
        }
        NewMember added = newMember(container.value(), text);
        plan.add(SpliceOperation.INSERT_ENTRY, added.offset(), added.offset(), added.text());
    }

    /**
     * The members of a new entry's object. A constant is written as it is, as its JSON type: at its place in
     * insert.keys when they name it, else after the other keys, in the constant's member order (FBL 0.8 §6.2).
     */
    private List<String> members(InsertRequest request) {
        InsertSettings insert = request.rule().insert();
        List<String> members = new ArrayList<>();
        Map<String, Object> constant = insert.constant() == null ? Map.of() : insert.constant();
        for (String key : insert.keys()) {
            String value = constant.containsKey(key) ? write(constant.get(key), null) : wireValue(request, key);
            if (value != null) {
                members.add(quote(key) + ": " + value);
            }
        }
        // FBL 0.10 §6.2: the levels of child that keys names in their order there, every other after the entry's
        // other keys, and both before its constants.
        List<ChildLevel> levels = childLevels(request);
        for (String key : insert.keys()) {
            for (ChildLevel level : levels) {
                if (level.key().equals(key)) {
                    members.add(member(level));
                }
            }
        }
        for (ChildLevel level : levels) {
            if (!insert.keys().contains(level.key())) {
                members.add(member(level));
            }
        }
        for (Map.Entry<String, Object> member : constant.entrySet()) {
            if (!insert.keys().contains(member.getKey())) {
                members.add(quote(member.getKey()) + ": " + write(member.getValue(), null));
            }
        }
        return members;
    }

    /** A level of child of a new entry as a member: its key and an object of what it holds, on one line (FBL 0.10 §6.2). */
    private static String member(ChildLevel level) {
        return level.members() != null
                ? quote(level.key()) + ": { " + String.join(", ", level.members().stream().map(JsonFamily::member).toList()) + " }"
                : quote(level.key()) + ": " + write(level.value(), level.binding());
    }

    /**
     * A new member of an object, named by its key (FBL 0.14 §6.2): the key as a json string, {@code : } and an object of
     * the entry's keys, one member per line as its siblings' are, after the rule's last member for {@code after-last},
     * else after the last member or before the first, with the separator its place needs. A missing container is not
     * created, and an insert with a skeleton, which is text of another family, is refused.
     */
    private void insertMember(Plan plan, InsertRequest request, TreeEntry container, String key) {
        InsertSettings insert = request.rule().insert();
        if (container == null) {
            Plan.refuse(insert.refusals().or("container", "The " + binding().name() + " file has no " + insert.container() + " to add the " + request.rule().type() + " to."));
            return;
        }
        if (container.value().kind() != ValueKind.MAPPING) {
            Plan.refuse("The " + insert.container() + " of this file is not an object a " + request.rule().type() + " can be added to.");
        }
        if (insert.skeleton() != null) {
            Plan.refuse("A new " + request.rule().type() + " is written with a skeleton, which a " + familyName() + " file cannot hold.");
        }
        refuseDuplicate(request, container.value(), key);
        List<TreeEntry> siblings = container.value().entries();
        TreeEntry previous = null;
        if (!siblings.isEmpty() && !"start".equals(insert.place())) {
            previous = siblings.get(siblings.size() - 1);
            if ("after-last".equals(insert.place())) {
                for (int i = siblings.size() - 1; i >= 0; i--) {
                    if (request.rule().name().equals(plan.reading().claimedBy(siblings.get(i)))) {
                        previous = siblings.get(i);
                        break;
                    }
                }
            }
        }
        String text = quote(key) + ": " + newObject(members(request), previous != null ? previous : siblings.isEmpty() ? null : siblings.get(0));
        if (previous == null && !siblings.isEmpty()) {
            TreeEntry first = siblings.get(0);
            plan.add(SpliceOperation.INSERT_ENTRY, first.own().start(), first.own().start(),
                    text + (first.lineSpan() != null ? "," + newlineAt(first.own().start()) + indentation(first.indent()) : ", "));
            return;
        }
        if (previous == null) {
            int offset = container.value().span().start() + 1;
            plan.add(SpliceOperation.INSERT_ENTRY, offset, offset, text);
            return;
        }
        String separator = previous.lineSpan() != null ? "," + newlineAt(previous.own().end()) + indentation(previous.indent()) : ", ";
        plan.add(SpliceOperation.INSERT_ENTRY, previous.own().end(), previous.own().end(), separator + text);
    }

    /** The JSON text of the value a new entry's {@code key} gets, or null when the request has none for it. */
    private static String wireValue(InsertRequest request, String key) {
        Rule rule = request.rule();
        if (rule.id() != null && rule.id().from() != null && key.equals(rule.id().from().key()) && request.id() != null) {
            return quote(request.id());
        }
        if (rule.source() != null && key.equals(rule.source().key()) && request.sourceKey() != null) {
            return quote(request.sourceKey());
        }
        if (rule.target() != null && key.equals(rule.target().key()) && request.targetKey() != null) {
            return quote(request.targetKey());
        }
        for (Map.Entry<String, AttributeBinding> each : rule.attributes().entrySet()) {
            AttributeBinding binding = each.getValue();
            if (key.equals(binding.key()) && binding.child() == null) {
                Object value = request.values().get(each.getKey());
                // An empty value the empty rule removes is left out (FBL 0.6).
                if (value != null && !(NewText.isEmpty(value) && "remove".equals(binding.empty()))) {
                    return write(value, binding);
                }
            }
        }
        return null;
    }

    /**
     * What removing an entry takes (FBL §6.2): its line span when it has one and is not the last of
     * several, else its own span with one separator: the one after it, or, for the last entry, the
     * one before it and the whitespace in between.
     */
    private Span removalSpan(TreeEntry entry) {
        List<TreeEntry> siblings = ((TreeEntry) entry.parent()).value().entries();
        int index = siblings.indexOf(entry);
        boolean isLast = index == siblings.size() - 1;
        if (isLast && index > 0) {
            TreeEntry previous = siblings.get(index - 1);
            return new Span(previous.separator(), entry.own().end());
        }
        if (entry.lineSpan() != null) {
            return entry.lineSpan();
        }
        if (!isLast) {
            return new Span(entry.own().start(), siblings.get(index + 1).own().start());
        }
        return entry.own();
    }

    /**
     * A move among siblings in json (FBL §5.5): the entry is removed with the one separator a removal takes, and its own
     * bytes are inserted with the separator its new place needs: after it when another entry follows, before it when
     * it becomes the last.
     */
    @Override
    public void move(Plan plan, ReadElement element, ReadElement before, ReadElement last) {
        TreeEntry entry = (TreeEntry) element.entry();
        String own = text().text(entry.own());
        plan.add(SpliceOperation.REMOVE_ENTRY, removalSpan(entry), "");
        if (before != null) {
            TreeEntry next = (TreeEntry) before.entry();
            if (next.lineSpan() != null) {
                int start = next.lineSpan().start();
                plan.add(SpliceOperation.INSERT_ENTRY, start, start, indentation(next.indent()) + own + "," + newlineAt(start));
                return;
            }
            plan.add(SpliceOperation.INSERT_ENTRY, next.own().start(), next.own().start(), own + ", ");
            return;
        }
        TreeEntry tail = (TreeEntry) last.entry();
        String inserted = tail.lineSpan() != null ? "," + newlineAt(tail.own().end()) + indentation(tail.indent()) + own : ", " + own;
        plan.add(SpliceOperation.INSERT_ENTRY, tail.own().end(), tail.own().end(), inserted);
    }

    @Override
    public void remove(Plan plan, ReadElement element, Set<ReadElement> removed) {
        TreeEntry entry = (TreeEntry) element.entry();
        if (entry.isRoot()) {
            Plan.refuse("The whole " + binding().name() + " file cannot be removed.");
            return;
        }
        // The only entry of a container that goes when it is left empty (FBL §6.2): the container goes with it, as what
        // is before the entry, the entry itself, and what is after it. It goes as it was created: with the separator
        // before it where a member stands before it, so that removing what an insert created leaves the bytes the insert
        // started from; only a first member takes the separator after it instead.
        if (element.rule().remove() != null && element.rule().remove().removeContainerWhenEmpty() && entry.parent() instanceof TreeEntry container
                && !container.isRoot() && container.parent() instanceof TreeEntry holder && container.value().entries().size() == 1) {
            List<TreeEntry> members = holder.value().entries();
            int at = members.indexOf(container);
            int start = at > 0 ? members.get(at - 1).own().end() : container.own().start();
            int end = at == 0 && members.size() > 1 ? members.get(1).own().start() : container.own().end();
            plan.add(SpliceOperation.REMOVE_CONTAINER, start, entry.own().start(), "");
            plan.add(SpliceOperation.REMOVE_ENTRY, entry.own(), "");
            plan.add(SpliceOperation.REMOVE_CONTAINER, entry.own().end(), end, "");
            return;
        }
        plan.add(SpliceOperation.REMOVE_ENTRY, removalSpan(entry), "");
    }
}
