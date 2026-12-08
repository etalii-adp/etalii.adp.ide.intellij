package etalii.adp.fbl.rule;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import etalii.adp.fbl.FblOptions;
import etalii.adp.fbl.document.AttributeBinding;
import etalii.adp.fbl.document.BindingReader;
import etalii.adp.fbl.document.FblBinding;
import etalii.adp.fbl.document.HeaderSettings;
import etalii.adp.fbl.document.Rule;
import etalii.adp.fbl.document.Slot;
import etalii.adp.fbl.expression.CelMap;
import etalii.adp.fbl.family.json.JsonValue;
import etalii.adp.fbl.plan.NewText;
import etalii.adp.fbl.plan.Plan;
import etalii.adp.fbl.text.BodyText;
import etalii.adp.fbl.text.Span;

/** What yaml and json share: selectors, CEL values and reading keys (FBL §4.2, §4.1.4, §5.2). */
public abstract class TreeFamily extends FamilyReader {

    /** Every entry in document order, the root first; filled by {@link #index}. */
    protected final List<Entry> allEntries = new ArrayList<>();

    private TreeEntry root;

    protected TreeFamily(BodyText text, FblBinding binding, FblOptions options) {
        super(text, binding, options);
    }

    /** The document root, or null before the body is parsed and when it is unreadable. */
    public final TreeEntry root() {
        return root;
    }

    protected final void setRoot(TreeEntry value) {
        root = value;
    }

    @Override
    public List<Entry> entries() {
        return Collections.unmodifiableList(allEntries);
    }

    @Override
    public List<Candidate> candidates(Rule rule) {
        List<Candidate> candidates = new ArrayList<>();
        if (rule.at() == null || root == null) {
            return candidates;
        }
        for (Selector.Match match : Selector.match(root, rule.at())) {
            candidates.add(new Candidate(rule, null, match.entry(), match.captures()));
        }
        return candidates;
    }

    @Override
    public List<Entry> enclosing(Entry entry) {
        List<Entry> enclosing = new ArrayList<>();
        for (Entry parent = entry.parent(); parent != null; parent = parent.parent()) {
            if (parent instanceof TreeEntry tree && tree.isRoot()) {
                break;
            }
            enclosing.add(parent);
        }
        return enclosing;
    }

    @Override
    public Object celValue(Candidate candidate) {
        return cel(((TreeEntry) candidate.entry()).value());
    }

    @Override
    public CelExtra celExtra(Candidate candidate) {
        CelMap path = new CelMap();
        path.putAll(candidate.captures());
        return new CelExtra("path", path);
    }

    @Override
    public Object celText(Candidate candidate) {
        return walk(((TreeEntry) candidate.entry()).value(), scalar -> scalar.flow() != null ? scalar.flow() : scalar.text());
    }

    @Override
    public Object celStyle(Candidate candidate) {
        return walk(((TreeEntry) candidate.entry()).value(), scalar -> scalar.flow() != null ? scalar.flow() : styleName(scalar.style()));
    }

    /**
     * The value as CEL sees it (FBL §4.1.4): a {@link CelMap} for a mapping, a list for a sequence,
     * and for a scalar a String, a Long, a Double, a Boolean or null.
     */
    public static Object cel(TreeValue value) {
        return walk(value, scalar -> scalar.flow() != null ? scalar.flow() : scalar.typed());
    }

    private static Object walk(TreeValue value, java.util.function.Function<TreeValue, Object> scalar) {
        switch (value.kind()) {
            case MAPPING -> {
                CelMap map = new CelMap();
                for (TreeValue merged : value.merged()) {
                    if (walk(merged, scalar) instanceof CelMap inherited) {
                        map.putAll(inherited);
                    }
                }
                for (TreeEntry member : value.entries()) {
                    if (member.name() != null && !member.name().equals("<<")) {
                        map.put(member.name(), walk(member.value(), scalar));
                    }
                }
                return map;
            }
            case SEQUENCE -> {
                List<Object> list = new ArrayList<>();
                for (TreeEntry item : value.entries()) {
                    list.add(walk(item.value(), scalar));
                }
                return list;
            }
            default -> {
                return scalar.apply(value);
            }
        }
    }

    /**
     * FBL 0.5 §2.4's names: a yaml scalar's style, a json string {@code double} and every other json
     * scalar {@code plain}. A key with no value is written as nothing, which reads as plain.
     */
    static String styleName(ValueStyle style) {
        return switch (style) {
            case SINGLE -> "single";
            case DOUBLE, JSON_STRING -> "double";
            case LITERAL -> "literal";
            case FOLDED -> "folded";
            default -> "plain";
        };
    }

    /** A scalar whose text is what was written: not a flow collection, nor an alias of a collection. */
    private static boolean isWrittenScalar(TreeValue value) {
        return value.kind() == ValueKind.SCALAR && value.flow() == null && value.style() != ValueStyle.FLOW_SEQUENCE && value.style() != ValueStyle.FLOW_MAPPING;
    }

    @Override
    public boolean headerHolds(HeaderSettings header) {
        if (header.key() == null) {
            return true;
        }
        TreeEntry member = root == null ? null : root.value().member(header.key());
        if (member == null) {
            return false;
        }
        JsonValue expected = header.value();
        if (expected == null) {
            return true;
        }
        return BindingReader.scalarText(expected).equals(member.value().text());
    }

    /**
     * The mapping a slot is read in: the entry's own, or the one {@code child} reaches from it. Null when there is none.
     *
     * @param child the selector of the slot's {@code child}, or null
     */
    protected final TreeValue mapping(TreeEntry entry, String child) {
        if (child == null) {
            return entry.value().kind() == ValueKind.MAPPING ? entry.value() : null;
        }
        List<Selector.Match> matches = Selector.match(entry, child);
        if (!matches.isEmpty() && matches.get(0).entry() instanceof TreeEntry reached && reached.value().kind() == ValueKind.MAPPING) {
            return reached.value();
        }
        return null;
    }

    @Override
    public SlotRead read(Candidate candidate, Slot slot) {
        TreeEntry entry = (TreeEntry) candidate.entry();
        String capture = slot.capture();
        if (capture != null) {
            String key = candidate.captures().get(capture);
            if (key == null) {
                return SlotRead.ABSENT;
            }
            for (Entry e = entry; e instanceof TreeEntry tree; e = e.parent()) {
                if (key.equals(tree.name()) && tree.keySpan() != null) {
                    return new SlotRead(key, tree.keySpan(), true, true).withNode(tree);
                }
            }
            return new SlotRead(key, null, true, false, "The captured key cannot be found to rewrite.");
        }
        String name = slot.key();
        if (name == null) {
            return SlotRead.readOnlyAbsent("A " + familyName() + " entry has no " + slot + ".");
        }
        TreeValue mapping = mapping(entry, slot.child());
        if (mapping == null) {
            return SlotRead.ABSENT;
        }
        return readMember(mapping, name);
    }

    protected static SlotRead readMember(TreeValue mapping, String name) {
        TreeEntry member = mapping.member(name);
        if (member != null) {
            TreeValue value = member.value();
            boolean writable = !value.viaAlias() && value.kind() == ValueKind.SCALAR;
            String reason = value.viaAlias() ? "The value is reached through an alias, so it is read-only."
                    : writable ? null : "The value is a block collection, which a slot does not write.";
            return new SlotRead(cel(value), value.span(), true, writable, reason, member, null, null, value.kind() == ValueKind.SCALAR ? value.text() : null,
                    isWrittenScalar(value), styleName(value.style()));
        }
        for (TreeValue merged : mapping.merged()) {
            TreeEntry inherited = merged.member(name);
            if (inherited != null) {
                return new SlotRead(cel(inherited.value()), inherited.value().span(), true, false, "The value is reached through a merge key, so it is read-only.")
                        .withNode(inherited).withWire(inherited.value().kind() == ValueKind.SCALAR ? inherited.value().text() : null)
                        .withWritten(isWrittenScalar(inherited.value()), styleName(inherited.value().style()));
            }
        }
        return SlotRead.ABSENT.withNode(mapping);
    }

    @Override
    public SlotRead readRaw(Entry entry, String name) {
        return entry instanceof TreeEntry tree && tree.value().kind() == ValueKind.MAPPING ? readMember(tree.value(), name) : SlotRead.ABSENT;
    }

    /**
     * The container entry an insert's {@code container} selector names, from the root or the parent entry. Null when there is none.
     *
     * @param parent the entry a relative selector starts from, or null
     * @param captures the captures that resolve the selector's {@code {capture}} segments
     */
    protected final TreeEntry container(String selector, Entry parent, Map<String, String> captures) {
        if (root == null) {
            return null;
        }
        String[] segments = selector.split("/", -1);
        for (int i = 0; i < segments.length; i++) {
            String s = segments[i];
            if (s.startsWith("{") && s.endsWith("}")) {
                String v = captures.get(s.substring(1, s.length() - 1));
                if (v != null) {
                    segments[i] = v;
                }
            }
        }
        String resolved = String.join("/", segments);
        if (resolved.startsWith("/") && resolved.chars().allMatch(c -> c == '/')) {
            return root;
        }
        Entry start = Selector.start(resolved, root, parent);
        List<Selector.Match> matches = Selector.match(start, resolved);
        return !matches.isEmpty() && matches.get(0).entry() instanceof TreeEntry tree ? tree : null;
    }

    /**
     * The key of the member an insert adds (FBL 0.14 §6.2), from the attribute bound to the capture its rule's
     * {@code at} ends in; null when the rule adds no member. A missing or empty key is refused, with
     * {@code refusals.key}.
     */
    protected static String memberKey(InsertRequest request) {
        Rule rule = request.rule();
        String name = rule.memberKeyAttribute();
        if (name == null) {
            return null;
        }
        Object value = request.values().get(name);
        String key = value == null ? "" : NewText.plain(value, rule.attribute(name));
        if (key.isEmpty()) {
            Plan.refuse(rule.insert().refusals().or("key", "A new " + rule.type() + " needs a key."));
        }
        return key;
    }

    /** Refuses a new member whose key {@code mapping} already holds, with {@code refusals.duplicate} (FBL 0.14 §6.2). */
    protected static void refuseDuplicate(InsertRequest request, TreeValue mapping, String key) {
        for (TreeEntry entry : mapping.entries()) {
            if (key.equals(entry.name())) {
                Plan.refuse(request.rule().insert().refusals().or("duplicate", "A " + request.rule().type() + " named '" + key + "' is already there."));
            }
        }
    }

    /**
     * A level of {@code child} a new entry gets (FBL 0.10 §6.2): its key and what its mapping holds, in order; or, in
     * {@code members} of a level, a key with the value an attribute bound under it gives.
     */
    public record ChildLevel(String key, Object value, AttributeBinding binding, List<ChildLevel> members) {
    }

    /**
     * The levels of {@code child} a new entry gets for the attributes bound under them that the add gives a value
     * (FBL 0.10 §6.2), outermost first, in the order of the attributes' bindings. An empty value under
     * {@code empty: "remove"} gives none, as at the top level, and a level a {@code *} or a capture names cannot be
     * written, so the add is refused.
     */
    protected static List<ChildLevel> childLevels(InsertRequest request) {
        Rule rule = request.rule();
        List<ChildLevel> levels = new ArrayList<>();
        for (Map.Entry<String, AttributeBinding> attribute : rule.attributes().entrySet()) {
            AttributeBinding binding = attribute.getValue();
            if (binding.child() == null || binding.key() == null || binding.isComputed()) {
                continue;
            }
            Object value = request.values().get(attribute.getKey());
            if (value == null || (NewText.isEmpty(value) && "remove".equals(binding.empty()))) {
                continue;
            }
            List<ChildLevel> members = levels;
            for (String segment : binding.child().replaceAll("^/+|/+$", "").split("/", -1)) {
                if (segment.isEmpty() || segment.contains("*") || segment.startsWith("{")) {
                    Plan.refuse("A new " + rule.type() + " cannot write its " + attribute.getKey() + " under " + binding.child() + ".");
                }
                ChildLevel level = null;
                for (ChildLevel existing : members) {
                    if (existing.key().equals(segment) && existing.members() != null) {
                        level = existing;
                    }
                }
                if (level == null) {
                    level = new ChildLevel(segment, null, null, new ArrayList<>());
                    members.add(level);
                }
                members = level.members();
            }
            members.add(new ChildLevel(binding.key(), value, binding, null));
        }
        return levels;
    }

    /** The captures the binding's existing entries bound, so {@code {capture}} segments of a container resolve (FBL §6.2). */
    protected static Map<String, String> capturesOf(Plan plan) {
        for (ReadElement element : plan.reading().elements()) {
            Map<String, String> captures = element.candidate().captures();
            if (!captures.isEmpty()) {
                return captures;
            }
        }
        // A reading opened empty for a resource the body does not hold still resolves its capture to that resource,
        // so an insert under it finds no container rather than another resource's (FBL 0.10 §8.2).
        String capture = plan.reading().binding().registration().resourceCapture();
        String resource = plan.reading().resource();
        return capture != null && resource != null ? Map.of(capture, resource) : Map.of();
    }

    /** Adds {@code entry} and every entry under it to the entries, in document order, each with its parent and children set. */
    protected final void index(TreeEntry entry) {
        allEntries.add(entry);
        for (TreeEntry child : entry.value().entries()) {
            child.setParent(entry);
            entry.children().add(child);
            index(child);
        }
    }
}
