package etalii.adp.fbl.family.yaml;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

import etalii.adp.fbl.FblOptions;
import etalii.adp.fbl.FindingCodes;
import etalii.adp.fbl.FindingSeverity;
import etalii.adp.fbl.SpliceOperation;
import etalii.adp.fbl.document.AttributeBinding;
import etalii.adp.fbl.document.CreateContainer;
import etalii.adp.fbl.document.DocumentIdSlot;
import etalii.adp.fbl.document.FblBinding;
import etalii.adp.fbl.document.InsertSettings;
import etalii.adp.fbl.document.RemoveSettings;
import etalii.adp.fbl.document.Rule;
import etalii.adp.fbl.document.Slot;
import etalii.adp.fbl.expression.CelMap;
import etalii.adp.fbl.plan.NewText;
import etalii.adp.fbl.plan.Plan;
import etalii.adp.fbl.rule.Candidate;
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
 * The {@code yaml} family (FBL §4.3): the {@link YamlParser} decides whether the first document is
 * well-formed and reads its structure and spans, and writing keeps each replaced scalar's style and
 * the body's indentation (FBL §6.3).
 */
public final class YamlFamily extends TreeFamily {

    private List<Span> leaves = new ArrayList<>();

    // The attribute bindings the host says hold a date or a date-time, found once by reference.
    private final Set<AttributeBinding> timeTypedBindings = Collections.newSetFromMap(new IdentityHashMap<>());

    public YamlFamily(BodyText text, FblBinding binding, FblOptions options) {
        super(text, binding, options);
        for (Rule rule : binding.allRules()) {
            for (Map.Entry<String, AttributeBinding> attribute : rule.attributes().entrySet()) {
                if (options.timeAttributes().contains(rule.name() + "." + attribute.getKey())) {
                    timeTypedBindings.add(attribute.getValue());
                }
            }
        }
    }

    private static final String IN_FLOW_MAPPING = "The value stands in a flow mapping, which is written only as a whole, so it is read-only here.";

    /** A key slot of an entry written as a flow mapping reads its member, read-only (FBL 0.28 §4.3). */
    @Override
    public SlotRead read(Candidate candidate, Slot slot) {
        TreeEntry entry = (TreeEntry) candidate.entry();
        if (slot.capture() == null && slot.key() != null && slot.child() == null && isBareFlowMapping(entry.value())) {
            return readFlowMember(entry.value(), slot.key());
        }
        return super.read(candidate, slot);
    }

    @Override
    public SlotRead readRaw(Entry entry, String name) {
        if (entry instanceof TreeEntry tree && isBareFlowMapping(tree.value())) {
            return readFlowMember(tree.value(), name);
        }
        return super.readRaw(entry, name);
    }

    /** A flow mapping whose members are not entries of their own, as an item of a flow sequence's are (FBL 0.10 §4.3). */
    private static boolean isBareFlowMapping(TreeValue value) {
        return value.style() == ValueStyle.FLOW_MAPPING && value.entries().isEmpty();
    }

    /**
     * A member of an entry written as a flow mapping ({@code - { id: s2, name: Fix }}): readable, with its written text,
     * while the mapping's only writable span is the whole of it (FBL §4.3), so the member is read-only and a key it
     * lacks takes no insert (FBL §6.2).
     */
    private static SlotRead readFlowMember(TreeValue mapping, String name) {
        if (!(mapping.flow() instanceof CelMap typed) || !typed.containsKey(name)) {
            return SlotRead.readOnlyAbsent(IN_FLOW_MAPPING);
        }
        Object value = typed.get(name);
        Object written = new FlowReader(mapping.text(), true).read() instanceof CelMap texts ? texts.get(name) : null;
        boolean scalar = !(value instanceof CelMap) && !(value instanceof List<?>);
        String wire = written instanceof String text ? text : null;
        return new SlotRead(value, mapping.span(), true, false, IN_FLOW_MAPPING, null, null, null, wire, scalar && wire != null, "plain");
    }

    @Override
    public String familyName() {
        return "yaml";
    }

    @Override
    public List<Span> leaves() {
        return Collections.unmodifiableList(leaves);
    }

    @Override
    public void parse() {
        YamlParser parser = new YamlParser(text());
        try {
            TreeValue value = isStream() ? parser.parseStream() : parser.parseDocument();
            TreeEntry root = TreeEntry.root(value.span(), 0, value);
            setRoot(root);
            index(root);
        } catch (YamlParser.YamlError error) {
            // A body that is not YAML where the parser stopped is unreadable (FBL §4.3, §7.5).
            setUnreadable(new Unreadable(error.offset(), error.malformed() ? "The body is not well-formed YAML: " + error.getMessage() : error.getMessage()));
            return;
        }
        leaves = parser.leaves();
        for (YamlParser.Duplicate duplicate : parser.duplicates()) {
            report(FindingCodes.DUPLICATE_KEY, FindingSeverity.WARNING, "The key '" + duplicate.name() + "' appears again in this mapping; only the first is read.",
                    duplicate.span());
        }
        List<TreeEntry> documents = isStream() ? root().value().entries() : List.of();
        for (Entry entry : allEntries) {
            if (entry instanceof TreeEntry tree && !tree.isRoot() && documents.stream().noneMatch(document -> document == tree)) {
                tree.setLineSpan(lineSpanOf(tree));
            }
        }
    }

    /** Whether every document of the stream is bound, as the items of the root (FBL 0.22 §4.3). */
    private boolean isStream() {
        return binding().body().stream();
    }

    /** Between leaves there is only whitespace, comments, indicators, anchors, tags and document markers. */
    @Override
    public boolean isTrivia(Span gap) {
        byte[] bytes = text().bytes();
        for (int i = gap.start(); i < gap.end(); i++) {
            byte b = bytes[i];
            if (b == ' ' || b == '\t' || b == '\r' || b == '\n' || b == ':' || b == '-' || b == '?' || b == ',' || b == '.') {
                continue;
            }
            if (b == '#' || b == '%') {
                while (i < gap.end() && !(bytes[i] == '\r' || bytes[i] == '\n')) {
                    i++;
                }
                continue;
            }
            if (b == '&' || b == '!') {
                while (i < gap.end() && !(bytes[i] == ' ' || bytes[i] == '\t' || bytes[i] == '\r' || bytes[i] == '\n')) {
                    i++;
                }
                continue;
            }
            return false;
        }
        return true;
    }

    /**
     * An entry's line span (FBL §4.1.1) when it starts and ends its lines: from its first line,
     * extended over the comment lines directly above it at its indentation, to the end of its last
     * line's ending, a trailing comment included. Null when the entry shares a line.
     */
    private Span lineSpanOf(TreeEntry entry) {
        if (!onlyWhitespaceBefore(entry.own().start())) {
            return null;
        }
        if (!onlyTriviaAfter(entry.own().end(), Byte.valueOf((byte) '#'))) {
            return null;
        }
        byte[] bytes = text().bytes();
        List<TextLine> lines = text().lines();
        int first = text().lineIndexAt(entry.own().start());
        int last = text().lineIndexAt(Math.max(entry.own().start(), entry.own().end() - 1));
        int start = lines.get(first).start();
        for (int above = first - 1; above >= 0; above--) {
            TextLine line = lines.get(above);
            int p = line.start();
            while (p < line.contentEnd() && bytes[p] == ' ') {
                p++;
            }
            if (p >= line.contentEnd() || bytes[p] != '#' || p - line.start() != entry.indent()) {
                break;
            }
            start = line.start();
        }
        return new Span(start, lines.get(last).end());
    }

    private int lineEndAfter(TreeEntry entry) {
        if (entry.lineSpan() != null) {
            return entry.lineSpan().end();
        }
        return text().lines().get(text().lineIndexAt(Math.max(entry.own().start(), entry.own().end() - 1))).end();
    }

    // ---- new text (FBL §6.3) ----

    @Override
    public String format(SlotRead read, AttributeBinding binding, Object value) {
        TreeEntry node = read.node() instanceof TreeEntry tree ? tree : null;
        TreeValue old = node == null ? null : node.value();
        String wire = binding == null ? null : NewText.wire(binding, value, read.wire());
        Object writes = wire != null ? wire : value;
        String written = scalar(writes, old, binding, node == null ? 0 : node.indent());
        // A number or a bool read from a quoted scalar (FBL 0.5 quoted: convert) keeps its quotes.
        if (binding != null && binding.scalar().quoted() && old != null && (old.style() == ValueStyle.SINGLE || old.style() == ValueStyle.DOUBLE)
                && (writes instanceof Boolean || writes instanceof Number)) {
            written = old.style() == ValueStyle.SINGLE ? YamlScalars.singleQuoted(written) : YamlScalars.doubleQuoted(written);
        }
        return old != null && old.style() == ValueStyle.EMPTY ? " " + written : written;
    }

    private String scalar(Object value, TreeValue old, AttributeBinding binding, int keyIndent) {
        if (value == null) {
            return "null";
        }
        if (value instanceof Boolean b) {
            return b ? "true" : "false";
        }
        if (value instanceof String s) {
            return string(s, old, binding, keyIndent);
        }
        if (value instanceof Iterable<?> list) {
            List<String> items = new ArrayList<>();
            for (Object item : list) {
                items.add(scalar(item, null, binding, keyIndent));
            }
            return "[" + String.join(", ", items) + "]";
        }
        Double number = NewText.tryNumber(value);
        return number != null ? NewText.number(number, binding == null ? null : binding.decimals()) : string(NewText.plain(value, binding), old, binding, keyIndent);
    }

    private String string(String value, TreeValue old, AttributeBinding binding, int keyIndent) {
        boolean timeTyped = binding != null && (binding.keepTimePrecision() || timeTypedBindings.contains(binding));
        if (binding != null && binding.keepTimePrecision() && old != null && old.kind() == ValueKind.SCALAR && old.text().length() > 0) {
            String kept = NewText.keepPrecision(old.text(), value);
            if (kept != null) {
                value = kept;
            }
        }
        boolean multiline = value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0;
        // FBL 0.25: with text.keepStyle false a replaced value is written as a new value is.
        ValueStyle oldStyle = old == null || !binding().text().keepStyle() ? null : old.style();
        if (oldStyle == ValueStyle.PLAIN && YamlScalars.isPlainSafe(value, timeTyped)) {
            return value;
        }
        if (oldStyle == ValueStyle.SINGLE && !multiline) {
            return YamlScalars.singleQuoted(value);
        }
        if (oldStyle == ValueStyle.DOUBLE) {
            return YamlScalars.doubleQuoted(value);
        }
        if (oldStyle == ValueStyle.LITERAL && multiline) {
            return literal(value, keyIndent);
        }
        String style = binding == null ? null : binding.style();
        if ("single".equals(style) && !multiline) {
            return YamlScalars.singleQuoted(value);
        }
        if ("double".equals(style)) {
            return YamlScalars.doubleQuoted(value);
        }
        if ("literal".equals(style) && !value.isEmpty()) {
            // FBL 0.27: a one-line string too, as the style is chosen before plain.
            return literal(value, keyIndent);
        }
        if ("plain".equals(style) && YamlScalars.isPlainSafe(value, timeTyped)) {
            return value;
        }
        if (YamlScalars.isPlainSafe(value, timeTyped)) {
            return value;
        }
        return "single".equals(binding().text().quote()) && !multiline ? YamlScalars.singleQuoted(value) : YamlScalars.doubleQuoted(value);
    }

    /** A multi-line string written {@code |-}, its lines one step deeper than its key (FBL §6.3). */
    private String literal(String value, int keyIndent) {
        String dominant = text().dominantEnding();
        String newline = dominant != null ? dominant : binding().text().newline();
        String indent = indentation(keyIndent + step());
        StringBuilder builder = new StringBuilder("|-");
        for (String line : value.replace("\r\n", "\n").split("\n", -1)) {
            builder.append(newline);
            if (!line.isEmpty()) {
                builder.append(indent).append(line);
            }
        }
        return builder.toString();
    }

    // ---- writing ----

    @Override
    public void write(Plan plan, ReadElement element, List<SlotChange> changes) {
        for (SlotChange change : changes) {
            SlotRead read = change.read();
            TreeEntry member = read.node() instanceof TreeEntry tree ? tree : null;
            if (change.isEmpty() && "remove".equals(change.binding().empty())) {
                if (member != null) {
                    // FBL 0.4, section 5.2: the levels the key leaves empty go with it, up to the entry itself.
                    if (change.binding().create() != null && change.binding().create().atEnd() && change.binding().child() != null) {
                        removeEmptiedLevels(plan, member, trim(change.binding().child(), true, true).split("/", -1).length, entry -> entry == member);
                    }
                    plan.add(SpliceOperation.REMOVE_KEY, member.lineSpan() != null ? member.lineSpan() : member.own(), "");
                }
                continue;
            }
            if (read.present() && member != null) {
                String written = format(read, change.binding(), change.value());
                if (!written.equals(text().text(member.value().span()))) {
                    plan.add(SpliceOperation.REPLACE_VALUE, member.value().span(), written);
                }
                continue;
            }
            TreeValue mapping = read.node() instanceof TreeValue tree ? tree : mapping((TreeEntry) element.entry(), change.binding().child());
            String key = change.binding().key();
            if (mapping == null && change.binding().create() != null && change.binding().create().atEnd() && change.binding().child() != null && key != null) {
                // FBL 0.4, section 5.2: every missing level of the child mapping, then the key, at one offset.
                MissingLevels missing = missingLevels((TreeEntry) element.entry(), trim(change.binding().child(), true, true).split("/", -1));
                if (missing == null) {
                    Plan.refuse("The " + binding().name() + " file has no place to create " + change.binding().child() + " in.");
                    return;
                }
                for (String level : missing.lines()) {
                    plan.add(SpliceOperation.ENSURE_CONTAINER, missing.offset(), missing.offset(), newLine(missing.offset(), List.of(level)));
                }
                plan.add(SpliceOperation.INSERT_KEY, missing.offset(), missing.offset(), newLine(missing.offset(),
                        List.of(indentation(missing.inside()) + key + ": " + scalar(change.value(), null, change.binding(), missing.inside()))));
                continue;
            }
            if (mapping == null || mapping.kind() != ValueKind.MAPPING || key == null) {
                Plan.refuse("The " + binding().name() + " file has no mapping to write '" + (key == null ? "" : key) + "' in.");
                return;
            }
            insertKey(plan, mapping, key, change);
        }
    }

    /**
     * (FBL 0.23) The document id written into the root mapping (FBL §17.2), which no rule need bind: its value replaced
     * where the key is present, else a new line after the root's first key when that holds a scalar, as a schema marker
     * such as {@code <type>: 1} does, and before the first key otherwise.
     */
    @Override
    public void writeDocumentId(Plan plan, DocumentIdSlot slot, String id) {
        String key = slot.key();
        TreeValue mapping = root() == null ? null : root().value();
        if (key == null || mapping == null || mapping.kind() != ValueKind.MAPPING || mapping.entries().isEmpty() || mapping.style() == ValueStyle.FLOW_MAPPING) {
            Plan.refuse("The " + binding().name() + " file has no mapping to write '" + (key == null ? "" : key) + "' in.");
            return;
        }
        TreeEntry member = mapping.member(key);
        if (member != null) {
            String written = scalar(id, member.value(), null, member.indent());
            if (!written.equals(text().text(member.value().span()))) {
                plan.add(SpliceOperation.REPLACE_VALUE, member.value().span(), written);
            }
            return;
        }
        TreeEntry first = mapping.entries().get(0);
        int offset = first.value().kind() == ValueKind.SCALAR ? lineEndAfter(first) : first.lineSpan() != null ? first.lineSpan().start() : first.own().start();
        plan.add(SpliceOperation.INSERT_KEY, offset, offset, newLine(offset, List.of(indentation(first.indent()) + key + ": " + scalar(id, null, null, first.indent()))));
    }

    /** A key the entry lacks goes at its place in the rule's key order: after the nearest present key before it, else before the nearest after it. */
    private void insertKey(Plan plan, TreeValue mapping, String key, SlotChange change) {
        List<String> order = keyOrder(change.rule(), change.binding().child());
        int index = order.indexOf(key);
        int offset;
        TreeEntry before = null;
        for (int i = index - 1; i >= 0 && before == null; i--) {
            before = mapping.member(order.get(i));
        }
        List<TreeEntry> members = mapping.entries();
        if (change.binding().child() == null && change.rule().insert() != null && change.rule().insert().keysAfterFirst()) {
            // FBL 0.24, newKeys after-first: right after the entry's first key, whatever the key.
            offset = lineEndAfter(members.get(0));
        } else if (before != null) {
            offset = lineEndAfter(before);
        } else if (change.binding().create() != null && change.binding().create().atEnd()) {
            // FBL 0.4, section 5.2: with no key of the rule before it, the mapping's first key.
            offset = members.get(0).lineSpan() != null ? members.get(0).lineSpan().start() : members.get(0).own().start();
        } else {
            TreeEntry after = null;
            for (int i = index + 1; i < order.size() && after == null; i++) {
                after = mapping.member(order.get(i));
            }
            offset = after != null && after.lineSpan() != null ? after.lineSpan().start() : lineEndAfter(members.get(members.size() - 1));
        }
        String indent = indentation(members.get(0).indent());
        String line = indent + key + ": " + scalar(change.value(), null, change.binding(), members.get(0).indent());
        plan.add(SpliceOperation.INSERT_KEY, offset, offset, newLine(offset, List.of(line)));
    }

    /**
     * The order keys are written in: the rule's {@code insert.keys}, then its bindings' keys in binding order.
     *
     * @param child the selector of the child the keys are written in, or null for the entry itself
     */
    private static List<String> keyOrder(Rule rule, String child) {
        List<String> order = new ArrayList<>();
        if (child == null && rule.insert() != null) {
            order.addAll(rule.insert().keys());
        }
        addKey(order, rule.id() == null ? null : rule.id().from(), child);
        addKey(order, rule.source(), child);
        addKey(order, rule.target(), child);
        for (AttributeBinding binding : rule.attributes().values()) {
            addKey(order, binding, child);
        }
        return order;
    }

    private static void addKey(List<String> order, Slot slot, String child) {
        if (slot != null && slot.key() != null && Objects.equals(slot.child(), child) && !order.contains(slot.key())) {
            order.add(slot.key());
        }
    }

    /**
     * A new document of a stream (FBL 0.22 §6.2): after the last one, as one insert at the end of the body, a
     * {@code ---} line and then the keys at indentation 0; into an empty body without the {@code ---} line. It cannot
     * be placed before another document.
     */
    private void insertDocument(Plan plan, String place, List<String> keys) {
        if ("start".equals(place) || "next-sibling".equals(place)) {
            Plan.refuse("A " + familyName() + " body cannot place a new entry '" + place + "'.");
            return;
        }
        int offset = text().length();
        List<String> lines = new ArrayList<>();
        if (!root().value().entries().isEmpty()) {
            lines.add("---");
        }
        lines.addAll(keys);
        plan.add(SpliceOperation.INSERT_ENTRY, offset, offset, newLine(offset, lines));
    }

    /**
     * The text of new lines inserted at {@code offset}, a line start: each line with the ending of
     * the line the insertion point is on. At the end of a body without a final newline the break
     * goes before the text and none after it (FBL §6.3).
     */
    private String newLine(int offset, List<String> lines) {
        String newline = offset > 0 ? newlineAt(offset - 1) : newlineAt(0);
        List<TextLine> bodyLines = text().lines();
        boolean breakFirst = offset == text().length() && text().length() > 0 && bodyLines.get(bodyLines.size() - 1).ending().isEmpty();
        StringBuilder builder = new StringBuilder();
        for (String line : lines) {
            if (breakFirst) {
                builder.append(newline).append(line);
            } else {
                builder.append(line).append(newline);
            }
        }
        return builder.toString();
    }

    /** The columns between a key and the {@code -} of its sequence's items, as the body shows it, else {@code text.sequenceIndent}. */
    private int sequenceOffset() {
        for (Entry entry : allEntries) {
            if (entry instanceof TreeEntry tree && tree.keySpan() != null && tree.lineSpan() != null && tree.value().kind() == ValueKind.SEQUENCE
                    && tree.value().entries().size() > 0) {
                return tree.value().entries().get(0).indent() - tree.indent();
            }
        }
        return binding().text().sequenceFlush() ? 0 : step();
    }

    @Override
    public void insert(Plan plan, InsertRequest request) {
        Rule rule = request.rule();
        InsertSettings insert = rule.insert();
        Entry parent = request.parent() != null ? request.parent().entry() : endParent(request);
        Map<String, String> captures = request.parent() != null ? request.parent().candidate().captures() : null;
        if (captures == null && parent != null) {
            ReadElement enclosing = plan.reading().elementOf(parent);
            captures = enclosing == null ? null : enclosing.candidate().captures();
        }
        if (captures == null) {
            captures = capturesOf(plan);
        }
        String selector = insert.container() != null ? insert.container() : containerOf(rule.at());
        TreeEntry container = container(selector, parent, captures);
        String member = memberKey(request);
        List<String> keys = itemLines(request);
        if (keys.isEmpty()) {
            Plan.refuse("A new " + nothingForNull(rule.type()) + " would have no keys to write.");
            return;
        }
        if (container == null) {
            ensureContainer(plan, insert, selector, parent, keys, member);
            return;
        }
        if (member != null) {
            insertMember(plan, request, container, selector, member, keys);
            return;
        }
        if (container.isRoot() && isStream()) {
            insertDocument(plan, insert.place(), keys);
            return;
        }
        TreeValue value = container.value();
        boolean emptyFlow = value.style() == ValueStyle.FLOW_SEQUENCE && value.flow() instanceof List<?> none && none.isEmpty() && container.keySpan() != null;
        if ((value.style() == ValueStyle.FLOW_SEQUENCE || value.style() == ValueStyle.FLOW_MAPPING) && !emptyFlow) {
            insertIntoFlow(plan, request, container, selector);
            return;
        }
        if (value.kind() == ValueKind.SEQUENCE) {
            List<TreeEntry> siblings = value.entries();
            TreeEntry previous = siblings.isEmpty() ? null : siblings.get(siblings.size() - 1);
            if ("start".equals(insert.place())) {
                previous = null;
            } else if ("after-last".equals(insert.place())) {
                for (int i = siblings.size() - 1; i >= 0; i--) {
                    if (Objects.equals(plan.reading().claimedBy(siblings.get(i)), rule.name())) {
                        previous = siblings.get(i);
                        break;
                    }
                }
            }
            TreeEntry model = previous != null ? previous : siblings.get(0);
            int dash = model.indent();
            int keyIndent = model.value().kind() == ValueKind.MAPPING && model.value().entries().size() > 0 ? model.value().entries().get(0).indent() : dash + 2;
            int offset;
            if (previous == null) {
                TreeEntry first = siblings.get(0);
                offset = first.lineSpan() != null ? first.lineSpan().start() : first.own().start();
            } else {
                offset = lineEndAfter(previous);
            }
            plan.add(SpliceOperation.INSERT_ENTRY, offset, offset, newLine(offset, item(keys, dash, keyIndent)));
            return;
        }
        if (value.style() == ValueStyle.EMPTY) {
            int offset = lineEndAfter(container);
            int dash = container.indent() + sequenceOffset();
            plan.add(SpliceOperation.INSERT_ENTRY, offset, offset, newLine(offset, item(keys, dash, dash + 2)));
            return;
        }
        Span keySpan = container.keySpan();
        if (value.style() == ValueStyle.FLOW_SEQUENCE && value.flow() instanceof List<?> members && members.isEmpty() && keySpan != null) {
            // An empty flow sequence ("elements: []", the template's) becomes a block sequence: the
            // flow value goes and the item follows on its own line.
            int colon = text().text(keySpan.end(), value.span().start()).indexOf(':');
            plan.add(SpliceOperation.REPLACE_VALUE, keySpan.end() + colon + 1, value.span().end(), "");
            int offset = lineEndAfter(container);
            int dash = container.indent() + sequenceOffset();
            plan.add(SpliceOperation.INSERT_ENTRY, offset, offset, newLine(offset, item(keys, dash, dash + 2)));
            return;
        }
        Plan.refuse("The " + selector + " of this file is not a list a " + nothingForNull(rule.type()) + " can be added to.");
    }

    /**
     * A new item of a one-line flow sequence, written in flow form after {@code , } before its {@code ]} (FBL 0.10
     * §6.2, Flow sequences). A flow mapping, a flow sequence written over several lines, and an item with a skeleton
     * take no insert.
     */
    private void insertIntoFlow(Plan plan, InsertRequest request, TreeEntry container, String selector) {
        TreeValue value = container.value();
        String trimmed = trim(selector, false, true);
        String name = trimmed.substring(trimmed.lastIndexOf('/') + 1);
        if (value.style() == ValueStyle.FLOW_MAPPING) {
            Plan.refuse("The " + name + " are written as a flow mapping, which takes no insert.");
        }
        if (text().lineIndexAt(value.span().start()) != text().lineIndexAt(value.span().end() - 1)) {
            Plan.refuse("The " + name + " list is written over several lines, so nothing can be added inside it.");
        }
        if (request.rule().insert().skeleton() != null) {
            Plan.refuse("A new " + nothingForNull(request.rule().type()) + " has a skeleton, which cannot be written inside the one-line " + name + " list.");
        }
        String item = "{" + String.join(", ", insertValues(request).stream().map(this::flowMember).toList()) + "}";
        List<TreeEntry> items = value.entries();
        int offset = items.isEmpty() ? value.span().end() - 1 : items.get(items.size() - 1).own().end();
        plan.add(SpliceOperation.INSERT_ENTRY, offset, offset, (items.isEmpty() ? "" : ", ") + item);
    }

    /**
     * An item taken out of a flow sequence (FBL 0.10 §6.2): with the separator after it, or for the last item the one
     * before it and the white space between; the only item alone, or its whole line when the container goes with it.
     */
    private void removeFromFlow(Plan plan, ReadElement element, TreeEntry entry) {
        if (!(entry.parent() instanceof TreeEntry container) || container.value().style() != ValueStyle.FLOW_SEQUENCE) {
            Plan.refuse("This " + nothingForNull(element.rule().type()) + " is written inside a flow collection it cannot be taken out of.");
            return;
        }
        List<TreeEntry> siblings = container.value().entries();
        int index = siblings.indexOf(entry);
        if (siblings.size() == 1) {
            RemoveSettings remove = element.rule().remove();
            if (remove != null && remove.removeContainerWhenEmpty() && container.lineSpan() != null) {
                Span line = container.lineSpan();
                plan.add(SpliceOperation.REMOVE_CONTAINER, line.start(), entry.own().start(), "");
                plan.add(SpliceOperation.REMOVE_ENTRY, entry.own(), "");
                plan.add(SpliceOperation.REMOVE_CONTAINER, entry.own().end(), line.end(), "");
                return;
            }
            plan.add(SpliceOperation.REMOVE_ENTRY, entry.own(), "");
            return;
        }
        Span span = index == siblings.size() - 1
                ? new Span(siblings.get(index - 1).separator(), entry.own().end())
                : new Span(entry.own().start(), siblings.get(index + 1).own().start());
        plan.add(SpliceOperation.REMOVE_ENTRY, span, "");
    }

    /** @param at a rule's selector, or null */
    private static String containerOf(String at) {
        if (at == null) {
            return "/";
        }
        int cut = at.lastIndexOf('/');
        return cut <= 0 ? "/" : at.substring(0, cut);
    }

    /** The entry a relation is written inside when one of its ends is its enclosing entry (a dependency written inside the entry that depends). Null when neither is. */
    private static Entry endParent(InsertRequest request) {
        if (request.rule().target() != null && request.rule().target().parent() != null) {
            return request.target() == null ? null : request.target().entry();
        }
        if (request.rule().source() != null && request.rule().source().parent() != null) {
            return request.source() == null ? null : request.source().entry();
        }
        return null;
    }

    private void ensureContainer(Plan plan, InsertSettings insert, String selector, Entry parent, List<String> keys, String member) {
        CreateContainer create = insert.create();
        if (create == null) {
            Plan.refuse(insert.refusals().or("container", "The file has no " + trim(selector, true, false) + " to add to."));
            return;
        }
        String trimmed = trim(selector, false, true);
        String name = trimmed.substring(trimmed.lastIndexOf('/') + 1);
        TreeEntry owner = selector.startsWith("/") ? root() : parent instanceof TreeEntry tree ? tree : null;
        if (selector.startsWith("/") && trim(selector, true, true).contains("/")) {
            owner = container(containerOf(selector), parent, Map.of());
        }
        TreeValue mapping = owner == null ? null : owner.value();
        String at = create.at() == null ? "" : create.at();
        if (at.equals("end")) {
            // FBL 0.4, section 6.2, Missing levels: outermost first, then the entry, all at one offset.
            TreeEntry from = selector.startsWith("/") ? root() : parent instanceof TreeEntry tree ? tree : null;
            MissingLevels missing = from == null ? null : missingLevels(from, trim(selector, true, true).split("/", -1));
            if (missing == null) {
                Plan.refuse("The file has no place to create " + name + " in.");
                return;
            }
            List<String> levels = new ArrayList<>(missing.lines());
            if (create.text() != null && !levels.isEmpty()) {
                levels.set(levels.size() - 1, create.text());
            }
            for (String level : levels) {
                plan.add(SpliceOperation.ENSURE_CONTAINER, missing.offset(), missing.offset(), newLine(missing.offset(), List.of(level)));
            }
            int first = missing.inside() - step() + sequenceOffset();
            plan.add(SpliceOperation.INSERT_ENTRY, missing.offset(), missing.offset(), newLine(missing.offset(),
                    member == null ? item(keys, first, first + 2) : memberLines(member, keys, missing.inside())));
            return;
        }
        String argument = create.argument();
        TreeEntry named = mapping == null || argument == null ? null : mapping.member(argument);
        int offset;
        int indent;
        if (at.equals("end-of-document")) {
            offset = text().length();
            indent = mapping != null && mapping.kind() == ValueKind.MAPPING && mapping.entries().size() > 0 ? mapping.entries().get(0).indent() : 0;
        } else if (at.equals("after") && named != null) {
            offset = lineEndAfter(named);
            indent = named.indent();
        } else if (at.equals("before") && named != null) {
            offset = named.lineSpan() != null ? named.lineSpan().start() : named.own().start();
            indent = named.indent();
        } else {
            TreeEntry holder = at.equals("under") && argument != null ? container(argument, parent, Map.of()) : null;
            if (holder == null || holder.value().kind() != ValueKind.MAPPING || holder.value().entries().isEmpty()) {
                Plan.refuse("The file has no place to create " + name + " in.");
                return;
            }
            List<TreeEntry> under = holder.value().entries();
            offset = lineEndAfter(under.get(under.size() - 1));
            indent = under.get(0).indent();
        }
        String containerText = create.text() != null ? create.text() : indentation(indent) + name + ":";
        plan.add(SpliceOperation.ENSURE_CONTAINER, offset, offset, newLine(offset, List.of(containerText)));
        int dash = indent + sequenceOffset();
        plan.add(SpliceOperation.INSERT_ENTRY, offset, offset, newLine(offset, member == null ? item(keys, dash, dash + 2) : memberLines(member, keys, indent + step())));
    }

    /**
     * A new member of a mapping, named by its key (FBL 0.14 §6.2): the key, then the entry's keys and skeleton one step
     * deeper, placed among the container's members by {@code place} and indented like the member it follows, else like
     * the one it precedes, else one step deeper than the container's key. A container written as its key alone takes it
     * as the first member of a block mapping; one written in flow form, or that is not a mapping, takes none.
     */
    private void insertMember(Plan plan, InsertRequest request, TreeEntry container, String selector, String key, List<String> lines) {
        TreeValue value = container.value();
        String trimmed = trim(selector, false, true);
        String name = trimmed.substring(trimmed.lastIndexOf('/') + 1);
        if (value.style() == ValueStyle.FLOW_MAPPING) {
            Plan.refuse("The " + name + " are written as a flow mapping, which takes no insert.");
        }
        if (value.style() == ValueStyle.EMPTY) {
            int at = container.isRoot() ? text().length() : lineEndAfter(container);
            plan.add(SpliceOperation.INSERT_ENTRY, at, at, newLine(at, memberLines(key, lines, container.isRoot() ? 0 : container.indent() + step())));
            return;
        }
        if (value.kind() != ValueKind.MAPPING || value.entries().isEmpty()) {
            Plan.refuse("The " + selector + " of this file is not a mapping a " + request.rule().type() + " can be added to.");
        }
        refuseDuplicate(request, value, key);
        List<TreeEntry> siblings = value.entries();
        String place = request.rule().insert().place();
        TreeEntry previous = "start".equals(place) ? null : siblings.get(siblings.size() - 1);
        if ("after-last".equals(place)) {
            for (int i = siblings.size() - 1; i >= 0; i--) {
                if (request.rule().name().equals(plan.reading().claimedBy(siblings.get(i)))) {
                    previous = siblings.get(i);
                    break;
                }
            }
        }
        TreeEntry first = siblings.get(0);
        int offset = previous == null ? (first.lineSpan() != null ? first.lineSpan().start() : first.own().start()) : lineEndAfter(previous);
        plan.add(SpliceOperation.INSERT_ENTRY, offset, offset, newLine(offset, memberLines(key, lines, (previous != null ? previous : first).indent())));
    }

    /**
     * The lines of a new member (FBL 0.14 §6.2): its key at {@code indent}, written as a new string value is, plain when
     * it is plain-safe and else in {@code text.quote}, then {@code lines} one step deeper.
     */
    private List<String> memberLines(String key, List<String> lines, int indent) {
        int inside = indent + step();
        List<String> member = new ArrayList<>(lines.size() + 1);
        member.add(indentation(indent) + string(key, null, null, indent) + ":");
        for (String line : lines) {
            member.add(indentation(inside) + line);
        }
        return member;
    }

    /** The key lines that create the missing levels, outermost first; where they go; and the indentation inside the innermost. */
    private record MissingLevels(int offset, List<String> lines, int inside) {
    }

    /**
     * The levels of {@code segments} that {@code from} does not reach (FBL 0.4, section 6.2), or null when a missing
     * level is named by {@code *} or a capture, which gives no key to write, or when the level to write in is not a
     * block mapping.
     */
    private MissingLevels missingLevels(TreeEntry from, String[] segments) {
        TreeEntry level = from;
        int reached = 0;
        while (reached < segments.length && level.value().kind() == ValueKind.MAPPING && level.value().member(segments[reached]) != null) {
            level = level.value().member(segments[reached]);
            reached++;
        }
        int offset;
        int indent;
        if (level.value().kind() == ValueKind.MAPPING && !level.value().entries().isEmpty()) {
            List<TreeEntry> entries = level.value().entries();
            offset = level.isRoot() ? text().length() : lineEndAfter(entries.get(entries.size() - 1));
            indent = entries.get(0).indent();
        } else if (level.value().style() == ValueStyle.EMPTY) {
            offset = level.isRoot() ? text().length() : lineEndAfter(level);
            indent = level.isRoot() ? 0 : level.indent() + step();
        } else {
            return null;
        }
        List<String> lines = new ArrayList<>();
        for (int i = reached; i < segments.length; i++) {
            if (segments[i].equals("*") || segments[i].startsWith("{")) {
                return null;
            }
            lines.add(indentation(indent) + segments[i] + ":");
            indent += step();
        }
        return new MissingLevels(offset, lines, indent);
    }

    private List<String> item(List<String> lines, int dash, int keyIndent) {
        List<String> item = new ArrayList<>(lines.size());
        for (int i = 0; i < lines.size(); i++) {
            item.add(i == 0 ? indentation(dash) + "-" + " ".repeat(Math.max(1, keyIndent - dash - 1)) + lines.get(i) : indentation(keyIndent) + lines.get(i));
        }
        return item;
    }

    /**
     * The key lines of a new item in {@code insert.keys} order, then the skeleton's lines. A constant is written as
     * it is: at its place in {@code insert.keys} when they name it, else after the other keys, in the constant's
     * member order (FBL 0.8 §6.2).
     */
    private List<String> itemLines(InsertRequest request) {
        Rule rule = request.rule();
        InsertSettings insert = rule.insert();
        List<String> lines = new ArrayList<>();
        for (ChildLevel value : insertValues(request)) {
            addLines(lines, value, 0);
        }
        String skeleton = insert.skeleton();
        if (skeleton != null) {
            String rendered = NewText.render(skeleton, name -> {
                Object v = request.values().get(name);
                return v != null ? NewText.plain(v, rule.attribute(name)) : name.equals("id") ? request.id() : null;
            });
            lines.addAll(List.of(trim(rendered.replace("\r\n", "\n"), '\n', false, true).split("\n", -1)));
        }
        return lines;
    }

    /**
     * The keys of a new item and their values, in {@code insert.keys} order: the id, the source, the target or an
     * attribute; then the levels of child that keys names in their order there, every other after the item's other
     * keys (FBL 0.10 §6.2); then a constant that keys does not name, in the constant's member order (FBL 0.8 §6.2).
     */
    private List<ChildLevel> insertValues(InsertRequest request) {
        Rule rule = request.rule();
        InsertSettings insert = rule.insert();
        Map<String, Object> constant = insert.constant() == null ? Map.of() : insert.constant();
        List<ChildLevel> values = new ArrayList<>();
        for (String key : keyOrder(rule, null)) {
            if (insert.keys().size() > 0 && !insert.keys().contains(key)) {
                continue;
            }
            if (constant.containsKey(key)) {
                if (insert.keys().contains(key)) {
                    values.add(new ChildLevel(key, constant.get(key), null, null));
                }
                continue;
            }
            ChildLevel value = insertValue(request, key);
            if (value != null) {
                values.add(value);
            }
        }
        List<ChildLevel> levels = childLevels(request);
        for (String key : insert.keys()) {
            for (ChildLevel level : levels) {
                if (level.key().equals(key)) {
                    values.add(level);
                }
            }
        }
        for (ChildLevel level : levels) {
            if (!insert.keys().contains(level.key())) {
                values.add(level);
            }
        }
        for (Map.Entry<String, Object> member : constant.entrySet()) {
            if (!insert.keys().contains(member.getKey())) {
                values.add(new ChildLevel(member.getKey(), member.getValue(), null, null));
            }
        }
        return values;
    }

    /** A key of a new item of a flow sequence and its value in flow form: a level of child as a flow mapping of its members (FBL 0.10 §6.2). */
    private String flowMember(ChildLevel value) {
        if (value.members() != null) {
            return flowItem(value.key()) + ": {" + String.join(", ", value.members().stream().map(this::flowMember).toList()) + "}";
        }
        String wire = value.binding() == null ? null : NewText.wire(value.binding(), value.value(), null);
        Object written = wire != null ? wire : value.value();
        return flowItem(value.key()) + ": " + (written instanceof String text ? flowItem(text) : scalar(written, null, value.binding(), 0));
    }

    private static String flowItem(String value) {
        return YamlScalars.isPlainSafe(value, false) && value.chars().noneMatch(c -> ",[]{}:".indexOf(c) >= 0) ? value : YamlScalars.doubleQuoted(value);
    }

    /** The lines of a level of child, {@code depth} steps under the entry's keys: its key, then what its mapping holds one step deeper (FBL 0.10 §6.2). */
    private void addLines(List<String> lines, ChildLevel level, int depth) {
        String indent = indentation(depth * step());
        if (level.members() != null) {
            lines.add(indent + level.key() + ":");
            for (ChildLevel member : level.members()) {
                addLines(lines, member, depth + 1);
            }
            return;
        }
        String wire = level.binding() == null ? null : NewText.wire(level.binding(), level.value(), null);
        lines.add(indent + level.key() + ": " + scalar(wire != null ? wire : level.value(), null, level.binding(), depth * step()));
    }

    /** The value a new item's key is written with, with the binding it comes from; null when the request holds none for it. */
    private static ChildLevel insertValue(InsertRequest request, String key) {
        Rule rule = request.rule();
        if (rule.id() != null && rule.id().from() != null && key.equals(rule.id().from().key()) && request.id() != null) {
            return new ChildLevel(key, request.id(), null, null);
        }
        if (rule.source() != null && key.equals(rule.source().key()) && request.sourceKey() != null) {
            return new ChildLevel(key, request.sourceKey(), null, null);
        }
        if (rule.target() != null && key.equals(rule.target().key()) && request.targetKey() != null) {
            return new ChildLevel(key, request.targetKey(), null, null);
        }
        for (Map.Entry<String, AttributeBinding> attribute : rule.attributes().entrySet()) {
            AttributeBinding binding = attribute.getValue();
            if (!key.equals(binding.key()) || binding.child() != null || binding.isComputed()) {
                continue;
            }
            Object value = request.values().get(attribute.getKey());
            // Left out when the add gives no value, or gives an empty one the empty rule removes (FBL 0.6).
            if (value == null || (NewText.isEmpty(value) && "remove".equals(binding.empty()))) {
                continue;
            }
            return new ChildLevel(key, value, binding, null);
        }
        return null;
    }

    @Override
    public void remove(Plan plan, ReadElement element, Set<ReadElement> removed) {
        TreeEntry entry = (TreeEntry) element.entry();
        if (entry.isRoot()) {
            Plan.refuse("The whole " + binding().name() + " file cannot be removed.");
            return;
        }
        if (entry.inFlow()) {
            removeFromFlow(plan, element, entry);
            return;
        }
        Span span = entry.lineSpan() != null ? entry.lineSpan() : entry.own();
        RemoveSettings remove = element.rule().remove();
        if (remove != null && remove.keepLeadingComments() && entry.lineSpan() != null) {
            // FBL 0.28, leadingComments keep: the comments above stay, the entry goes from its own first line on.
            span = new Span(text().lines().get(text().lineIndexAt(entry.own().start())).start(), entry.lineSpan().end());
        }
        if (remove != null && remove.removeContainerWhenEmpty()) {
            // The container alone, or with remove-empty-levels every level of its selector that a key
            // names, counted from the container up to the first level a * or a capture names (FBL 0.4).
            int levels = 1;
            if (remove.removeEmptyLevels()) {
                String selector = element.rule().insert() != null && element.rule().insert().container() != null
                        ? element.rule().insert().container() : containerOf(element.rule().at());
                String[] segments = trim(selector, true, true).split("/", -1);
                levels = 0;
                for (int i = segments.length - 1; i >= 0 && !segments[i].isEmpty() && !segments[i].equals("*") && !segments[i].startsWith("{"); i--) {
                    levels++;
                }
            }
            Set<Entry> gone = Collections.newSetFromMap(new IdentityHashMap<>());
            Set<Entry> removedEntries = Collections.newSetFromMap(new IdentityHashMap<>());
            for (ReadElement r : removed) {
                removedEntries.add(r.entry());
                if (r.rule().remove() != null && r.rule().remove().removeContainerWhenEmpty()) {
                    gone.add(r.entry());
                }
            }
            // A sibling container goes too when this edit removes everything in it.
            removeEmptiedLevels(plan, entry, levels, other -> removedEntries.contains(other)
                    || (!other.value().entries().isEmpty() && gone.containsAll(other.value().entries())));
        }
        plan.add(SpliceOperation.REMOVE_ENTRY, span, "");
    }

    /** Removes the head line of each level above {@code start}, up to {@code most}, that the removal empties. */
    private static void removeEmptiedLevels(Plan plan, TreeEntry start, int most, Predicate<TreeEntry> going) {
        List<Span> heads = new ArrayList<>();
        TreeEntry emptied = null;
        TreeEntry level = start.parent() instanceof TreeEntry parent ? parent : null;
        while (heads.size() < most && level != null && !level.isRoot() && level.lineSpan() != null) {
            TreeEntry skipped = emptied;
            if (!level.value().entries().stream().allMatch(e -> e == skipped || going.test(e))) {
                break;
            }
            TreeEntry first = level.value().entries().get(0);
            heads.add(0, new Span(level.lineSpan().start(), (first.lineSpan() != null ? first.lineSpan() : first.own()).start()));
            emptied = level;
            level = level.parent() instanceof TreeEntry parent ? parent : null;
        }
        for (Span head : heads) {
            if (!plan.touches(head)) {
                plan.add(SpliceOperation.REMOVE_CONTAINER, head, "");
            }
        }
    }

    private static String nothingForNull(String value) {
        return value == null ? "" : value;
    }

    /** The selector without the slashes at its start, at its end, or both. */
    private static String trim(String selector, boolean start, boolean end) {
        return trim(selector, '/', start, end);
    }

    private static String trim(String value, char c, boolean start, boolean end) {
        int from = 0;
        int to = value.length();
        while (start && from < to && value.charAt(from) == c) {
            from++;
        }
        while (end && to > from && value.charAt(to - 1) == c) {
            to--;
        }
        return value.substring(from, to);
    }
}
