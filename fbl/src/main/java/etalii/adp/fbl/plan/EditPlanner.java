package etalii.adp.fbl.plan;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import etalii.adp.fbl.Edit;
import etalii.adp.fbl.Splice;
import etalii.adp.fbl.SpliceOperation;
import etalii.adp.fbl.document.AttributeBinding;
import etalii.adp.fbl.document.BlockRule;
import etalii.adp.fbl.document.Family;
import etalii.adp.fbl.document.FblBinding;
import etalii.adp.fbl.document.ParentBinding;
import etalii.adp.fbl.document.ReferenceBinding;
import etalii.adp.fbl.document.RemoveSettings;
import etalii.adp.fbl.document.Rule;
import etalii.adp.fbl.document.Slot;
import etalii.adp.fbl.family.grammar.GrammarFamily;
import etalii.adp.fbl.family.lines.LinesFamily;
import etalii.adp.fbl.rule.BodyReading;
import etalii.adp.fbl.rule.FamilyReader;
import etalii.adp.fbl.rule.InsertRequest;
import etalii.adp.fbl.rule.ReadElement;
import etalii.adp.fbl.rule.RefusedException;
import etalii.adp.fbl.rule.SlotChange;
import etalii.adp.fbl.rule.SlotRead;
import etalii.adp.fbl.rule.Word;
import etalii.adp.fbl.text.Span;

/**
 * Plans a model change as one edit (FBL §6.4): the splices of every attribute set, element added
 * or removed, in the body's own conventions, or the reason the change cannot be made. Planning
 * writes nothing; {@link etalii.adp.fbl.history.OpenBody} applies what it plans.
 */
public final class EditPlanner {

    private EditPlanner() {
    }

    public static PlanResult plan(BodyReading reading, ModelChange change) {
        if (reading.unreadable() != null) {
            // A save writes the bytes that were read, which an unreadable body keeps (FBL §6.6, §7.5): nothing to splice.
            return change instanceof ModelChange.Save ? new PlanResult.Planned(new Edit(List.of(), false))
                    : new PlanResult.Refused("The file could not be read, so it is never written.");
        }
        String readOnly = reading.binding().readOnly();
        if (readOnly != null) {
            return new PlanResult.Refused(!readOnly.isEmpty() ? readOnly : "This file is read-only.");
        }
        Plan plan = new Plan(reading);
        try {
            planOne(plan, change);
            List<Splice> ordered = plan.ordered();
            String governed = governed(reading, ordered);
            return governed != null ? new PlanResult.Refused(governed) : new PlanResult.Planned(new Edit(ordered, plan.snapshot()));
        } catch (RefusedException refused) {
            return new PlanResult.Refused(refused.getMessage());
        }
    }

    /**
     * Plans the model changes of one transaction as one edit (FBL §6.4): each is planned against the body before the
     * edit, so every offset refers to it, and their splices are applied, recorded and undone together, in body order,
     * those at one offset in the order the transaction made them. When any change cannot be planned, the whole
     * transaction is refused with its reason. The sets of one element are one set, where the first of them stands, a
     * later value of an attribute winning; changes whose splices still overlap cannot be made together, and the
     * transaction is refused, writing nothing. A relation may name as its end an element an earlier add of the same
     * transaction gives.
     */
    public static PlanResult planAll(BodyReading reading, List<ModelChange> changes) {
        if (reading.unreadable() != null) {
            return new PlanResult.Refused("The file could not be read, so it is never written.");
        }
        String readOnly = reading.binding().readOnly();
        if (readOnly != null) {
            return new PlanResult.Refused(!readOnly.isEmpty() ? readOnly : "This file is read-only.");
        }
        List<Splice> splices = new ArrayList<>();
        boolean snapshot = false;
        Set<String> added = new HashSet<>();
        try {
            for (ModelChange change : mergedSets(changes)) {
                Plan plan = new Plan(reading, Set.copyOf(added));
                planOne(plan, change);
                // A container two changes both create is created once: the same level, at the same offset.
                for (Splice splice : plan.splices()) {
                    boolean twice = splice.operation() == SpliceOperation.ENSURE_CONTAINER && splices.stream().anyMatch(made ->
                            made.operation() == SpliceOperation.ENSURE_CONTAINER && made.start() == splice.start() && made.text().equals(splice.text()));
                    if (!twice) {
                        splices.add(splice);
                    }
                }
                snapshot |= plan.snapshot();
                if (change instanceof ModelChange.Add add && add.id() != null) {
                    added.add(add.id());
                }
            }
        } catch (RefusedException refused) {
            return new PlanResult.Refused(refused.getMessage());
        }
        List<Splice> ordered = new ArrayList<>(splices);
        ordered.sort(Comparator.comparingInt(Splice::start).thenComparingInt(splice -> splice.start() == splice.end() ? 0 : 1));
        for (int i = 1; i < ordered.size(); i++) {
            if (ordered.get(i).start() < ordered.get(i - 1).end()) {
                return new PlanResult.Refused("Two changes of this edit rewrite the same text, so they cannot be made together.");
            }
        }
        String governed = governed(reading, ordered);
        return governed != null ? new PlanResult.Refused(governed) : new PlanResult.Planned(new Edit(List.copyOf(ordered), snapshot));
    }

    /**
     * The reason an edit is refused when a splice of it touches an entry whose rule uses a construct this library does not
     * read (FBL 0.17 §15.1), or null when none does. The reason names the construct.
     */
    private static String governed(BodyReading reading, List<Splice> splices) {
        for (ReadElement element : reading.elements()) {
            String reason = element.rule().unread();
            if (reason == null) {
                continue;
            }
            Span own = element.entry().own();
            if (splices.stream().anyMatch(splice -> splice.start() < own.end() && own.start() < splice.end())) {
                return reason;
            }
        }
        return null;
    }

    /** {@code changes} with every set of an element merged into the first set of it, a later value of an attribute winning. */
    private static List<ModelChange> mergedSets(List<ModelChange> changes) {
        List<ModelChange> merged = new ArrayList<>();
        Map<String, Integer> sets = new HashMap<>();
        for (ModelChange change : changes) {
            if (!(change instanceof ModelChange.Set set)) {
                merged.add(change);
                continue;
            }
            Integer at = sets.get(set.id());
            if (at == null) {
                sets.put(set.id(), merged.size());
                merged.add(set);
            } else {
                ModelChange.Set first = (ModelChange.Set) merged.get(at);
                Map<String, Object> attributes = new LinkedHashMap<>(first.attributes());
                attributes.putAll(set.attributes());
                merged.set(at, new ModelChange.Set(first.id(), attributes));
            }
        }
        return merged;
    }

    private static void planOne(Plan plan, ModelChange change) {
        switch (change) {
            case ModelChange.Save _ -> {
            }
            case ModelChange.Set set -> planSet(plan, set);
            case ModelChange.Add add -> planAdd(plan, add, null);
            case ModelChange.AddAfter added -> planAddAfter(plan, added);
            case ModelChange.Remove remove -> planRemove(plan, remove);
            case ModelChange.Move move -> planMove(plan, move);
            case ModelChange.Retype retype -> planRetype(plan, retype);
            case ModelChange.SetDocumentId set -> planDocumentId(plan, set);
            case ModelChange.Place _, ModelChange.Identify _, ModelChange.Setting _ ->
                throw new IllegalArgumentException("Placements, stored ids and settings are edits of the registration, not of the body.");
        }
    }

    /** The document id written where the binding's {@code document.id} names (FBL 0.23 §17.2). */
    private static void planDocumentId(Plan plan, ModelChange.SetDocumentId set) {
        BodyReading reading = plan.reading();
        if (reading.binding().documentId() == null) {
            Plan.refuse(FamilyReader.KEEPS_NO_DOCUMENT_ID);
        }
        if (set.id().isEmpty()) {
            Plan.refuse("A document id is not empty.");
        }
        reading.family().writeDocumentId(plan, reading.binding().documentId(), set.id());
    }

    private static ReadElement element(BodyReading reading, String id) {
        ReadElement element = reading.find(id);
        if (element == null) {
            throw new IllegalArgumentException("The model has no element or relation '" + id + "'.");
        }
        return element;
    }

    private static void refuseReadOnly(Rule rule, String gesture) {
        String reason = rule.readOnly();
        if (reason != null) {
            Plan.refuse(!reason.isEmpty() ? reason : "A " + rule.type() + " cannot be " + gesture + " in this file.");
        }
    }

    // ---- set ----

    private static void planSet(Plan plan, ModelChange.Set set) {
        BodyReading reading = plan.reading();
        ReadElement element = element(reading, set.id());
        refuseReadOnly(element.rule(), "changed");
        List<SlotChange> changes = new ArrayList<>();
        String newKey = null;
        for (Map.Entry<String, Object> requested : set.attributes().entrySet()) {
            String attribute = requested.getKey();
            Object value = requested.getValue();
            Rule rule;
            AttributeBinding binding;
            SlotRead read;
            if (element.isRelation() && (attribute.equals("source") || attribute.equals("target"))) {
                binding = attribute.equals("source") ? element.rule().source() : element.rule().target();
                ReadElement end = element(reading, NewText.plain(value, null));
                value = end.key();
                SlotRead endRead = attribute.equals("source") ? element.sourceRead() : element.targetRead();
                read = endRead != null ? endRead : SlotRead.ABSENT;
                rule = element.rule();
            } else {
                Bound bound = binding(reading, element, attribute);
                rule = bound.rule();
                binding = bound.binding();
                Slot from = element.rule().id() == null ? null : element.rule().id().from();
                if (binding == null && attribute.equals("id") && from != null) {
                    // An id read from the entry (FBL §5.3) is rewritten where it was read.
                    binding = AttributeBinding.of(from);
                    read = element.idRead() != null ? element.idRead() : SlotRead.ABSENT;
                } else {
                    SlotRead known = element.slots().get(attribute);
                    read = binding == null ? SlotRead.ABSENT
                            : rule == element.rule() && known != null ? known
                            : reading.readSlot(element.candidate().withRule(rule), binding, element);
                }
            }
            if (binding == null) {
                Plan.refuse("A " + element.rule().type() + " keeps no '" + attribute + "' in this file.");
                return;
            }
            // FBL 0.15 §4.9: a value read from a further slot of the attribute's or is written as that slot writes.
            if (read.by() != null) {
                binding = read.by();
            }
            if (binding.isComputed() || binding.parent() != null || !read.writable()) {
                Plan.refuse(read.reason() != null && !read.reason().isEmpty() ? read.reason()
                        : "The " + attribute + " of a " + element.rule().type() + " cannot be changed in this file.");
            }
            // A value the binding's map writes as the empty text sets the slot to its empty value (FBL 5.2, empty and map).
            boolean empty = NewText.isEmpty(value) || (binding.flag() && Boolean.FALSE.equals(value))
                    || (binding.map() != null && "".equals(NewText.wire(binding, value, null)));
            if (empty && !binding.flag() && "refuse".equals(binding.empty())) {
                Plan.refuse(binding.refusals().or("empty", "The " + attribute + " of a " + element.rule().type() + " cannot be empty."));
            }
            // FBL 0.10 §5.2: a value read from the secondary slot is written to the attribute's own slot, and the
            // secondary is removed in the same edit, whether the value was read from it or not.
            SlotChange secondary = null;
            if (binding.secondary() != null) {
                read = reading.readOwnSlot(element.candidate().withRule(rule), binding);
                AttributeBinding slot = AttributeBinding.secondarySlot(binding.secondary());
                SlotRead second = reading.readSlot(element.candidate().withRule(rule), slot, element);
                if (second.present()) {
                    secondary = new SlotChange(slotName(slot), slot, rule, second, null, true);
                }
            }
            if (!read.present() && !empty && !binding.flag() && "refuse".equals(binding.absent().get(reading.family().familyName()))) {
                Plan.refuse(binding.refusals().or("absent", "The " + reading.binding().name() + " file has no \"" + slotName(binding) + "\" to rewrite."));
            }
            if (empty && !read.present() && !binding.flag()) {
                if (secondary != null) {
                    changes.add(secondary);
                }
                continue;
            }
            if (!empty && isKey(element, attribute, binding)) {
                String key = NewText.plain(value, null);
                if (!key.equals(element.key())) {
                    if (reading.elements().stream().anyMatch(e -> e != element && e.rule() == element.rule() && e.key().equals(key))) {
                        Plan.refuse("Another " + element.rule().type() + " is already named '" + key + "'.");
                    }
                    newKey = key;
                }
            }
            changes.add(new SlotChange(attribute, binding, rule, read, value, empty));
            if (secondary != null) {
                changes.add(secondary);
            }
        }
        if (!changes.isEmpty()) {
            reading.family().write(plan, element, changes);
        }
        if (newKey != null) {
            rewriteReferences(plan, element, newKey);
        }
        if (element.rule().snapshotUndo()) {
            plan.setSnapshot(true);
        }
    }

    private static String slotName(Slot slot) {
        return slot.key() != null ? slot.key()
                : slot.xmlAttribute() != null ? slot.xmlAttribute()
                : slot.group() != null ? slot.group()
                : slot.capture() != null ? slot.capture()
                : slot.child() != null ? slot.child()
                : "value";
    }

    /**
     * A rule and its binding of one attribute.
     *
     * @param binding the binding, or null when no rule stores the attribute
     */
    private record Bound(Rule rule, AttributeBinding binding) {
    }

    /**
     * The binding that stores {@code attribute} for the element: its own rule's, else that of
     * another rule that matches the same entry (a Moment given an end is written by the Period
     * rule's binding, FBL §5.1).
     */
    private static Bound binding(BodyReading reading, ReadElement element, String attribute) {
        AttributeBinding own = element.rule().attribute(attribute);
        if (own != null) {
            return new Bound(element.rule(), own);
        }
        for (Rule rule : reading.binding().allRules()) {
            AttributeBinding other = rule.attribute(attribute);
            if (rule == element.rule() || other == null) {
                continue;
            }
            if (reading.family().candidates(rule).stream().anyMatch(c -> c.entry() == element.entry())) {
                return new Bound(rule, other);
            }
        }
        return new Bound(element.rule(), null);
    }

    private static boolean isKey(ReadElement element, String attribute, AttributeBinding binding) {
        if (attribute.equals(element.keyAttribute())) {
            return true;
        }
        return element.keyAttribute() == null && element.rule().id() != null && element.rule().id().from() != null
                && sameSlot(element.rule().id().from(), binding);
    }

    private static boolean sameSlot(Slot a, Slot b) {
        return Objects.equals(a.key(), b.key()) && Objects.equals(a.xmlAttribute(), b.xmlAttribute()) && Objects.equals(a.group(), b.group())
                && a.text() == b.text() && Objects.equals(a.child(), b.child()) && Objects.equals(a.word(), b.word())
                && Objects.equals(a.capture(), b.capture()) && Objects.equals(a.node(), b.node());
    }

    /**
     * A rename (FBL §5.7): every reference to the old value is rewritten in the same edit, one
     * {@code rewrite-reference} splice each, word by word inside a group.
     */
    private static void rewriteReferences(Plan plan, ReadElement renamed, String newKey) {
        BodyReading reading = plan.reading();
        String oldKey = renamed.key();
        for (ReadElement other : reading.elements()) {
            if (other.isRelation()) {
                if (other.sourceElement() == renamed) {
                    rewrite(plan, other.sourceRead(), oldKey, newKey);
                }
                if (other.targetElement() == renamed) {
                    rewrite(plan, other.targetRead(), oldKey, newKey);
                }
            }
            for (Map.Entry<String, AttributeBinding> attribute : other.rule().attributes().entrySet()) {
                String name = attribute.getKey();
                ReferenceBinding reference = attribute.getValue().reference();
                if (reference == null || !reference.to().contains(renamed.rule().name())) {
                    continue;
                }
                if (other == renamed && name.equals(renamed.keyAttribute())) {
                    continue;
                }
                SlotRead read = other.slots().get(name);
                if (read == null || !read.present()) {
                    continue;
                }
                List<Word> words = read.words();
                if (words != null && (words.size() > 1 || (words.size() == 1 && other.attributes().get(name) instanceof List<?>))) {
                    for (Word word : words) {
                        if (!word.text().equals(oldKey)) {
                            continue;
                        }
                        rewrite(plan, new SlotRead(word.text(), word.span(), true, true).withQuote(word.quoted() ? "\"" : null), oldKey, newKey);
                    }
                    continue;
                }
                rewrite(plan, read, oldKey, newKey);
            }
        }
    }

    /** @param read how the reference was read, or null */
    private static void rewrite(Plan plan, SlotRead read, String oldKey, String newKey) {
        if (read == null || !read.present() || read.span() == null || !NewText.plain(read.value(), null).equals(oldKey) || plan.touches(read.span())) {
            return;
        }
        plan.add(SpliceOperation.REWRITE_REFERENCE, read.span(), plan.reading().family().format(read, null, newKey));
    }

    // ---- add ----

    /** An add put on a line of its own right after the entry it names. Only the lines family's statements can be, and an entry of any other family is refused. */
    private static void planAddAfter(Plan plan, ModelChange.AddAfter added) {
        ReadElement anchor = element(plan.reading(), added.after());
        if (!(plan.reading().family() instanceof LinesFamily || plan.reading().family() instanceof GrammarFamily)) {
            Plan.refuse("This file's binding cannot add a " + added.type() + " at that position.");
        }
        planAdd(plan, new ModelChange.Add(added.type(), null, added.attributes()), anchor);
    }

    /** The attributes an add gives a rule's insert, without a relation's ends. */
    private static Map<String, Object> insertedAttributes(Rule rule, ModelChange.Add add) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (Map.Entry<String, Object> attribute : add.attributes().entrySet()) {
            if (!(rule.isRelation() && (attribute.getKey().equals("source") || attribute.getKey().equals("target")))) {
                values.put(attribute.getKey(), attribute.getValue());
            }
        }
        return values;
    }

    /**
     * A block rule of the grammar family that an add names as its type, with its {@code insert} (FBL 0.11 §4.9): a rule of
     * that name that selects the block's entries and binds no attribute, so that its entry is planned and undone as an
     * element's is while it produces no element; the add's attributes are the values of the emit's placeholders.
     */
    private static Rule blockInsert(FblBinding binding, String type) {
        if (binding.body().family() != Family.GRAMMAR) {
            return null;
        }
        for (BlockRule named : binding.blocks()) {
            if (named.name().equals(type) && named.insert() != null && named.at() != null) {
                return new Rule(named.name(), named.name(), false, named.at(), null, null, false, false, List.of(), null, null, null, Map.of(), null, null,
                        named.insert(), null, false, null, null, null, false, null);
            }
        }
        return null;
    }

    /** @param after the entry the new one goes right after, or null */
    private static void planAdd(Plan plan, ModelChange.Add add, ReadElement after) {
        BodyReading reading = plan.reading();
        // A declared binding appends where its insert rule says; a position among siblings is a plugin's to honour, or
        // a family's whose nesting is its indentation (FBL 0.7 §6.3, §6.4).
        if (add.position() != null && !reading.family().placesByPosition()) {
            Plan.refuse("This file's binding cannot add a " + add.type() + " at a position; only a persistence plugin can.");
        }
        List<Rule> rules = new ArrayList<>(reading.binding().allRules().stream()
                .filter(r -> r.type().equals(add.type()) && (add.slot() == null || r.parent() != null && add.slot().equals(r.parent().slot()))).toList());
        Rule block = rules.isEmpty() ? blockInsert(reading.binding(), add.type()) : null;
        if (block != null) {
            rules.add(block);
        }
        if (rules.isEmpty()) {
            Plan.refuse("This file has no place for a " + add.type() + ".");
        }
        // Several rules may write one type. The one meant is a rule the parent given can contain, where any is, and
        // among those the one that binds the most of the attributes given, the first of them on a tie; of those, the
        // first whose insert's when holds plans the add, and when none does, the first refuses it (FBL 0.10 §6.2).
        ReadElement container = add.parentId() != null ? reading.elements().stream().filter(e -> e.id().equals(add.parentId())).findFirst().orElse(null) : null;
        List<Rule> insertable = rules.stream().filter(r -> r.insert() != null).toList();
        List<Rule> contained = insertable.stream()
                .filter(r -> container != null && r.parent() != null && r.parent().rules().contains(container.rule().name())).toList();
        List<Rule> ordered = new ArrayList<>(contained.isEmpty() ? insertable : contained);
        ordered.sort(Comparator.comparingLong((Rule r) -> add.attributes().keySet().stream().filter(name -> r.attribute(name) != null).count()).reversed());
        Rule rule = ordered.stream().filter(r -> r.insert().when() == null || reading.insertAllowed(r.insert().when(), insertedAttributes(r, add))).findFirst()
                .orElse(ordered.isEmpty() ? null : ordered.get(0));
        if (rule == null) {
            String text = rules.get(0).readOnly();
            Plan.refuse(text != null && !text.isEmpty() ? text : "A " + add.type() + " cannot be added to this file.");
            return;
        }
        refuseReadOnly(rule, "added");
        Map<String, Object> values = new LinkedHashMap<>();
        for (Map.Entry<String, Object> attribute : add.attributes().entrySet()) {
            String name = attribute.getKey();
            if (rule.isRelation() && (name.equals("source") || name.equals("target"))) {
                continue;
            }
            values.put(name, attribute.getValue());
        }
        if (rule.insert().emit() == null) {
            // An empty value for an attribute whose empty rule is refuse is refused (FBL 0.6 §5.3).
            for (Map.Entry<String, Object> value : values.entrySet()) {
                AttributeBinding refused = rule.attribute(value.getKey());
                if (refused != null && !refused.flag() && "refuse".equals(refused.empty()) && NewText.isEmpty(value.getValue())) {
                    Plan.refuse(refused.refusals().or("empty", "The " + value.getKey() + " of a " + add.type() + " cannot be empty."));
                }
            }
        }
        String when = rule.insert().when();
        if (when != null && !reading.insertAllowed(when, values)) {
            Plan.refuse(rule.insert().refusals().or("when", "This " + add.type() + " cannot be added to the file."));
        }
        ReadElement source = null;
        ReadElement target = null;
        if (rule.isRelation()) {
            source = end(plan, add, "source");
            target = end(plan, add, "target");
        }
        ReadElement parent = add.parentId() != null ? element(reading, add.parentId()) : null;
        ParentBinding containment = rule.parent();
        if (parent != null && containment != null && !containment.rules().contains(parent.rule().name())) {
            Plan.refuse("A " + add.type() + " cannot be placed inside a " + parent.rule().type() + ".");
        }
        String id = add.id();
        if (rule.id() != null && rule.id().from() != null && id != null
                && reading.elements().stream().anyMatch(e -> e.rule().id() != null && e.rule().id().from() != null && e.id().equals(id))) {
            Plan.refuse("Another element already has the id '" + id + "'.");
        }
        String pendingSource = rule.isRelation() && source == null ? NewText.plain(add.attributes().get("source"), null) : null;
        String pendingTarget = rule.isRelation() && target == null ? NewText.plain(add.attributes().get("target"), null) : null;
        reading.family().insert(plan, new InsertRequest(rule, add.id(), values, parent, source, target, after, pendingSource, pendingTarget, add.position()));
        if (rule.snapshotUndo()) {
            plan.setSnapshot(true);
        }
    }

    /** A relation's end: an element of the body, or null for one an earlier add of the same transaction gives (FBL §6.4). */
    private static ReadElement end(Plan plan, ModelChange.Add add, String end) {
        Object value = add.attributes().get(end);
        if (value == null) {
            Plan.refuse("A " + add.type() + " needs a " + end + ".");
        }
        String id = NewText.plain(value, null);
        ReadElement element = plan.reading().find(id);
        if (element == null && plan.added().contains(id)) {
            return null;
        }
        if (element == null || element.isRelation()) {
            Plan.refuse("The " + end + " '" + id + "' names no element.");
        }
        return element;
    }

    // ---- move ----

    /**
     * A reorder among siblings (FBL §5.5, §6.4): the entry is removed where it is and inserted where it goes, carrying
     * its own bytes, its comments and unbound keys with it.
     */
    private static void planMove(Plan plan, ModelChange.Move move) {
        BodyReading reading = plan.reading();
        ReadElement element = element(reading, move.id());
        refuseReadOnly(element.rule(), "moved");
        if (element.rule().insert() == null || element.rule().remove() == null) {
            Plan.refuse("A " + element.rule().type() + " cannot be moved in this file.");
            return;
        }
        ReadElement parent = move.parentId() != null ? element(reading, move.parentId()) : null;
        if (reading.family().placesByPosition()) {
            planMoveTo(plan, move, element, parent);
            return;
        }
        if (parent != element.parent()) {
            Plan.refuse("A " + element.rule().type() + " cannot be moved to another parent in this file.");
            return;
        }
        List<ReadElement> siblings = reading.elements().stream().filter(other -> areSiblings(other, element)).toList();
        // The position is among the siblings once the element is taken out (FBL §11.2).
        List<ReadElement> others = siblings.stream().filter(other -> other != element).toList();
        int index = positionIndex(move.position(), others, element.rule().type());
        if (index == siblings.indexOf(element) || others.isEmpty()) {
            return; // It is there already: no splice.
        }
        reading.family().move(plan, element, index < others.size() ? others.get(index) : null, others.get(others.size() - 1));
        if (element.rule().snapshotUndo()) {
            plan.setSnapshot(true);
        }
    }

    /**
     * A move in a family that places by position (FBL 0.7 §5.5, §6.3), to a place under the same parent or under
     * another: not into the element itself or anything it contains, and not into a parent its rule cannot be nested in.
     * The family places it among the new parent's children as they are without it.
     */
    private static void planMoveTo(Plan plan, ModelChange.Move move, ReadElement element, ReadElement parent) {
        for (ReadElement enclosing = parent; enclosing != null; enclosing = enclosing.parent()) {
            if (enclosing == element) {
                Plan.refuse("A " + element.rule().type() + " cannot be moved into itself.");
            }
        }
        ParentBinding containment = element.rule().parent();
        if (parent != null && containment != null && !containment.rules().contains(parent.rule().name())) {
            Plan.refuse("A " + element.rule().type() + " cannot be placed inside a " + parent.rule().type() + ".");
        }
        plan.reading().family().moveTo(plan, element, parent, move.position());
        if (element.rule().snapshotUndo()) {
            plan.setSnapshot(true);
        }
    }

    // ---- retype ----

    /**
     * A retype (FBL §6.4) by the first rule of the new type, in the binding's order, that can add an element where this
     * one stands: in its parent's rules when it has a parent. The family writes it in place: (FBL 0.7) in
     * {@code bullets}, when that rule has an {@code emit}, one {@code re-emit-line} of the item's text with the retype's
     * values, its continuation and nested items left where they are. Every other family refuses it.
     */
    private static void planRetype(Plan plan, ModelChange.Retype retype) {
        BodyReading reading = plan.reading();
        ReadElement element = element(reading, retype.id());
        if (element.isRelation()) {
            Plan.refuse("This file's binding cannot change an element's type; only a persistence plugin can.");
        }
        refuseReadOnly(element.rule(), "changed");
        ReadElement parent = element.parent();
        List<Rule> rules = reading.binding().allRules().stream()
                .filter(r -> r.type().equals(retype.type()) && !r.isRelation() && r.insert() != null).toList();
        if (rules.isEmpty()) {
            Plan.refuse("This file has no place for a " + retype.type() + ".");
        }
        Rule rule = rules.stream().filter(r -> parent == null || r.parent() != null && r.parent().rules().contains(parent.rule().name()))
                .findFirst().orElse(null);
        if (rule == null) {
            Plan.refuse("A " + retype.type() + " cannot be placed inside a " + parent.rule().type() + ".");
            return;
        }
        refuseReadOnly(rule, "added");
        Map<String, Object> values = new LinkedHashMap<>(retype.attributes());
        String when = rule.insert().when();
        if (when != null && !reading.insertAllowed(when, values)) {
            Plan.refuse("This " + retype.type() + " cannot be added to the file.");
        }
        for (Map.Entry<String, Object> value : values.entrySet()) {
            AttributeBinding binding = rule.attribute(value.getKey());
            if (binding != null && !binding.flag() && "refuse".equals(binding.empty()) && NewText.isEmpty(value.getValue())) {
                Plan.refuse("The " + value.getKey() + " of a " + rule.type() + " cannot be empty.");
            }
        }
        reading.family().retype(plan, element, rule, values);
        if (rule.snapshotUndo() || element.rule().snapshotUndo()) {
            plan.setSnapshot(true);
        }
    }

    /**
     * Where a position puts an element among {@code others}, its siblings without it (FBL §11.2): before the one at the
     * index, after or before the one it names, or after the last without a position or past them.
     */
    public static int positionIndex(ChangePosition position, List<ReadElement> others, String type) {
        if (position == null) {
            return others.size();
        }
        if (position.index() != null) {
            int index = position.index();
            return index < 0 || index > others.size() ? others.size() : index;
        }
        String id = position.after() != null ? position.after() : position.before();
        int at = -1;
        for (int i = 0; i < others.size() && at < 0; i++) {
            if (others.get(i).id().equals(id)) {
                at = i;
            }
        }
        if (at < 0) {
            Plan.refuse("There is no " + type + " '" + id + "' to place it beside.");
        }
        return position.after() != null ? at + 1 : at;
    }

    /** Whether two elements are ordered among each other: the same parent and slot, and at the top level the same type. */
    private static boolean areSiblings(ReadElement other, ReadElement element) {
        String slot = element.rule().parent() == null ? null : element.rule().parent().slot();
        String otherSlot = other.rule().parent() == null ? null : other.rule().parent().slot();
        return other.parent() == element.parent() && java.util.Objects.equals(slot, otherSlot)
                && (element.parent() != null || other.rule().type().equals(element.rule().type()));
    }

    // ---- remove ----

    private static void planRemove(Plan plan, ModelChange.Remove remove) {
        BodyReading reading = plan.reading();
        ReadElement element = element(reading, remove.id());
        refuseReadOnly(element.rule(), "removed");
        RemoveSettings settings = element.rule().remove();
        if (settings == null) {
            Plan.refuse("A " + element.rule().type() + " cannot be removed from this file.");
            return;
        }
        // In the order they were found: the family removes equal starts in that order.
        Set<ReadElement> removed = new LinkedHashSet<>();
        removed.add(element);
        for (ReadElement other : reading.elements()) {
            if (other == element || !settings.cascade().contains(other.rule().name())) {
                continue;
            }
            if (references(other, element)) {
                removed.add(other);
            }
        }
        List<ReadElement> outermost = new ArrayList<>(removed.stream()
                .filter(r -> removed.stream().noneMatch(o -> o != r && contains(o.entry().removalSpan(), r.entry().removalSpan())))
                .toList());
        outermost.sort(Comparator.comparingInt((ReadElement r) -> r.entry().own().start()).reversed());
        for (ReadElement target : outermost) {
            reading.family().remove(plan, target, removed);
        }
        if (removed.stream().anyMatch(r -> r.rule().snapshotUndo())) {
            plan.setSnapshot(true);
        }
    }

    private static boolean contains(Span outer, Span inner) {
        return outer.start() <= inner.start() && inner.end() <= outer.end() && !outer.equals(inner);
    }

    private static boolean references(ReadElement other, ReadElement element) {
        if (other.isRelation() && (other.sourceElement() == element || other.targetElement() == element)) {
            return true;
        }
        for (Map.Entry<String, AttributeBinding> attribute : other.rule().attributes().entrySet()) {
            ReferenceBinding reference = attribute.getValue().reference();
            if (reference == null || !reference.to().contains(element.rule().name()) || other == element) {
                continue;
            }
            Object value = other.attributes().get(attribute.getKey());
            boolean names = value instanceof List<?> list
                    ? list.stream().anyMatch(v -> NewText.plain(v, null).equals(element.key()))
                    : NewText.plain(value, null).equals(element.key());
            if (names) {
                return true;
            }
        }
        return false;
    }
}
