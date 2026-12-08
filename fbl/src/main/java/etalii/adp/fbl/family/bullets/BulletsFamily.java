package etalii.adp.fbl.family.bullets;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import etalii.adp.fbl.FblOptions;
import etalii.adp.fbl.FindingCodes;
import etalii.adp.fbl.FindingSeverity;
import etalii.adp.fbl.SpliceOperation;
import etalii.adp.fbl.document.AttributeBinding;
import etalii.adp.fbl.document.BlockRule;
import etalii.adp.fbl.document.CreateContainer;
import etalii.adp.fbl.document.FblBinding;
import etalii.adp.fbl.document.HeaderSettings;
import etalii.adp.fbl.document.InsertSettings;
import etalii.adp.fbl.document.Rule;
import etalii.adp.fbl.document.SectionRule;
import etalii.adp.fbl.document.Slot;
import etalii.adp.fbl.expression.BoundedRegex;
import etalii.adp.fbl.expression.RegexTimeoutException;
import etalii.adp.fbl.family.lines.Group;
import etalii.adp.fbl.family.lines.LinesFamily;
import etalii.adp.fbl.family.lines.Statement;
import etalii.adp.fbl.plan.ChangePosition;
import etalii.adp.fbl.plan.EditPlanner;
import etalii.adp.fbl.plan.NewText;
import etalii.adp.fbl.plan.Plan;
import etalii.adp.fbl.rule.Candidate;
import etalii.adp.fbl.rule.Entry;
import etalii.adp.fbl.rule.InsertRequest;
import etalii.adp.fbl.rule.ReadElement;
import etalii.adp.fbl.rule.SlotChange;
import etalii.adp.fbl.rule.SlotRead;
import etalii.adp.fbl.text.BodyText;
import etalii.adp.fbl.text.Span;
import etalii.adp.fbl.text.TextLine;

/**
 * The {@code bullets} family (FBL 0.7 §4.8, §6.3): the list items under the headings a binding names, read as a tree,
 * and the statements outside every item, read as the {@code lines} family reads its own. An item's text is matched and
 * written as a statement is, so the groups, the words and re-emitting are those of {@link LinesFamily}; what is the
 * family's own is its kinds of line, its sections, the continuation, and where a new or moved item goes.
 */
public final class BulletsFamily extends LinesFamily {

    /** Where a new or moved item goes, in the body before the edit, and the indentation and marker it takes (FBL 0.7 §6.3). */
    private record Place(int offset, String indent, char marker, boolean blankBefore) {
    }

    /** A section the body has: the line of its heading and the line it ends before. */
    private record Section(int first, int end) {
    }

    private List<Statement> lineEntries = List.of();
    private List<Span> lineLeaves = List.of();
    /** Each section the body has, by name. */
    private final Map<String, Section> sections = new LinkedHashMap<>();

    public BulletsFamily(BodyText text, FblBinding binding, FblOptions options) {
        super(text, binding, options, false);
    }

    @Override
    public String familyName() {
        return "bullets";
    }

    @Override
    public List<Entry> entries() {
        return Collections.unmodifiableList(lineEntries);
    }

    @Override
    public List<Span> leaves() {
        return lineLeaves;
    }

    @Override
    public boolean placesByPosition() {
        return true;
    }

    /** The body is never unreadable for its family: Markdown has no malformed list (FBL 0.7 §4.8). */
    @Override
    public void parse() {
        BulletsParser parser = new BulletsParser(text());
        parser.parse();
        lineEntries = parser.entries();
        lineLeaves = Collections.unmodifiableList(parser.leaves());
        // A section is the lines after the first heading that matches, up to the next heading with as many # or fewer.
        for (SectionRule section : binding().sections()) {
            BoundedRegex regex = regex(section.heading(), section.caseInsensitive());
            BulletsParser.Heading first = null;
            for (BulletsParser.Heading heading : parser.headings()) {
                if (holds(regex, heading.text())) {
                    first = heading;
                    break;
                }
            }
            if (first == null) {
                continue;
            }
            int end = text().lines().size();
            for (BulletsParser.Heading heading : parser.headings()) {
                if (heading.line() > first.line() && heading.level() <= first.level()) {
                    end = heading.line();
                    break;
                }
            }
            sections.put(section.name(), new Section(first.line(), end));
        }
    }

    /** Whether a text matches; an expression that takes too long reads it as not matching. */
    private static boolean holds(BoundedRegex regex, String input) {
        try {
            return regex.isMatch(input);
        } catch (RegexTimeoutException e) {
            return false;
        }
    }

    /** Whether {@code item} stands in the section {@code name}: its item line is one of the section's lines. */
    private boolean standsIn(Bullet item, String name) {
        Section section = sections.get(name);
        return section != null && section.first() < item.firstLine() && item.firstLine() < section.end();
    }

    /** Line 1, after a byte-order mark, must match the header (FBL 0.7 §5.6); when it is a statement, no rule reads it. */
    @Override
    public boolean headerHolds(HeaderSettings header) {
        if (header.line() == null) {
            return true;
        }
        TextLine line = text().lines().get(0);
        byte[] bytes = text().bytes();
        int first = text().bomLength();
        while (first < line.contentEnd() && (bytes[first] == ' ' || bytes[first] == '\t')) {
            first++;
        }
        if (!holds(regex(header.line(), false), text().text(first, line.contentEnd()))) {
            return false;
        }
        for (Statement entry : lineEntries) {
            if (entry.firstLine() == 0 && !(entry instanceof Bullet)) {
                entry.setHeader(true);
                break;
            }
        }
        return true;
    }

    /** A rule with {@code within} matches the items of the sections it names; one without matches statements (FBL 0.7 §4.8). */
    @Override
    public List<Candidate> candidates(Rule rule) {
        List<Candidate> found = new ArrayList<>();
        if (rule.line() == null) {
            return found;
        }
        for (Statement entry : lineEntries) {
            if (entry.isHeader()) {
                continue;
            }
            List<String> within = rule.within();
            if (within != null ? !(entry instanceof Bullet item) || within.stream().noneMatch(name -> standsIn(item, name)) : entry instanceof Bullet) {
                continue;
            }
            Map<String, Group> groups = match(rule.line(), rule.caseInsensitive(), entry);
            if (groups != null) {
                found.add(new Candidate(rule, null, entry, values(groups)));
            }
        }
        return found;
    }

    @Override
    public List<Candidate> blockCandidates(BlockRule block) {
        return new ArrayList<>();
    }

    /** An item nested in an item no rule read, or one that could not be read, is not looked into (FBL 0.7 §4.8). */
    @Override
    public boolean admits(List<String> within, Entry entry, Function<Entry, String> claimedBy) {
        return entry.parent() == null || claimedBy.apply(entry.parent()) != null;
    }

    @Override
    public SlotRead read(Candidate candidate, Slot slot) {
        if (!slot.continuation()) {
            return super.read(candidate, slot);
        }
        if (!(candidate.entry() instanceof Bullet item)) {
            return SlotRead.readOnlyAbsent("A statement has no continuation.");
        }
        return new SlotRead(item.continuationText(text()), item.continuationSpan(text()), true, true).withNode(item);
    }

    @Override
    public void afterRead(Function<Entry, String> claimedBy) {
        if (!binding().reportUnmatched()) {
            return;
        }
        for (Statement statement : lineEntries) {
            if (statement instanceof Bullet || statement.isHeader() || claimedBy.apply(statement) != null) {
                continue;
            }
            report(FindingCodes.UNBOUND_STATEMENT, FindingSeverity.WARNING, "No rule of the binding reads this statement; it is kept as it is.", statement.firstLineSpan());
        }
    }

    // ---- writing the continuation (FBL 0.7 §6.3) ----

    /**
     * The continuation is written here, every other slot as the {@code lines} family writes it: setting it is a
     * {@code replace-value} of its value span, an {@code insert-key} at the end of the item line when it has none, and
     * setting the empty text a {@code remove-key} of the span.
     */
    @Override
    public void write(Plan plan, ReadElement element, List<SlotChange> changes) {
        List<SlotChange> others = new ArrayList<>();
        for (SlotChange change : changes) {
            if (!change.binding().continuation()) {
                others.add(change);
                continue;
            }
            Bullet item = (Bullet) element.entry();
            Span span = change.read().span();
            String value = change.isEmpty() ? "" : NewText.plain(change.value(), null);
            if (span != null) {
                if (value.equals(change.read().value())) {
                    continue;
                }
                if (value.isEmpty()) {
                    plan.add(SpliceOperation.REMOVE_KEY, span, "");
                } else {
                    plan.add(SpliceOperation.REPLACE_VALUE, span, Columns.indented(value, item.contentColumn(), newlineAt(span.start())));
                }
                continue;
            }
            if (value.isEmpty()) {
                continue;
            }
            int offset = text().lines().get(item.firstLine()).contentEnd();
            plan.add(SpliceOperation.INSERT_KEY, offset, offset, Columns.indented(value, item.contentColumn(), newlineAt(offset)));
        }
        if (!others.isEmpty()) {
            super.write(plan, element, others);
        }
    }

    // ---- new and moved items (FBL 0.7 §6.2, §6.3) ----

    @Override
    public void insert(Plan plan, InsertRequest request) {
        Rule rule = request.rule();
        InsertSettings settings = rule.insert();
        if (settings == null || settings.emit() == null) {
            Plan.refuse("The binding gives no form to write a new " + rule.type() + " in.");
            return;
        }
        String place = settings.place() == null ? "" : settings.place();
        if (place.equals("after-header") && rule.within() == null) {
            // A statement written right after the line the header matched, as a line of its own (FBL 0.7 §6.2).
            int afterHeader = text().lines().get(0).end();
            String line = NewText.render(settings.emit(), name -> placeholder(rule, name, request.values(), request.id(), null, null));
            plan.add(SpliceOperation.INSERT_ENTRY, afterHeader, afterHeader, asLines(line, afterHeader, false, newlineAt(afterHeader)));
            return;
        }
        if (!List.of("after-last", "end", "last-child", "start", "under-heading").contains(place)) {
            Plan.refuse("A " + familyName() + " body cannot place a new entry '" + place + "'.");
        }
        String line = NewText.render(settings.emit(), name -> placeholder(rule, name, request.values(), request.id(), request.sourceKey(), request.targetKey()));
        Bullet parent = request.parent() == null ? null : (Bullet) request.parent().entry();
        List<ReadElement> siblings = siblings(plan, rule, request.parent());
        int index = request.position() != null ? EditPlanner.positionIndex(request.position(), siblings, rule.type())
                : place.equals("start") ? 0 : siblings.size();
        Place at = place(plan, rule, parent, siblings, index);
        StringBuilder lines = new StringBuilder(at.indent()).append(at.marker()).append(' ').append(line);
        String continuation = null;
        for (Map.Entry<String, AttributeBinding> attribute : rule.attributes().entrySet()) {
            if (attribute.getValue().continuation()) {
                continuation = attribute.getKey();
                break;
            }
        }
        String notes = continuation == null ? "" : NewText.plain(request.values().get(continuation), null);
        if (notes != null && !notes.isEmpty()) {
            lines.append(Columns.indented(notes, Columns.of(at.indent()) + 2, "\n"));
        }
        plan.add(SpliceOperation.INSERT_ENTRY, at.offset(), at.offset(), asLines(lines.toString(), at.offset(), at.blankBefore(), newlineAt(at.offset())));
    }

    /**
     * The text of new lines at {@code offset}, written with {@code newline}: each line followed by a line ending, or, at
     * the end of a body whose last line has none, each preceded by one and the body still without a final newline (FBL
     * §6.3). {@code blankBefore} writes one more ending first, so a blank line stands before the text.
     */
    private String asLines(String value, int offset, boolean blankBefore, String newline) {
        List<TextLine> lines = text().lines();
        boolean endless = offset == text().length() && text().length() > 0 && lines.get(lines.size() - 1).ending().isEmpty();
        StringBuilder output = new StringBuilder(endless ? newline : "");
        if (blankBefore) {
            output.append(newline);
        }
        String[] parts = value.split("\n", -1);
        for (int index = 0; index < parts.length; index++) {
            if (endless && index > 0) {
                output.append(newline);
            }
            output.append(parts[index]);
            if (!endless) {
                output.append(newline);
            }
        }
        return output.toString();
    }

    /**
     * Where a new item goes among {@code siblings} at {@code index}, and the indentation and marker it takes (FBL 0.7
     * §6.3): after its previous sibling's line span with that sibling's; else at the start of its next sibling's with
     * that one's; else as its parent's first nested item, with the parent's marker at its content column; else as the
     * first item of its section, creating the section when it is missing. (FBL 0.19) With {@code under-heading}, the
     * first item of a section goes right after the section's heading.
     */
    private Place place(Plan plan, Rule rule, Bullet parent, List<ReadElement> siblings, int index) {
        if (index > 0) {
            Bullet previous = (Bullet) siblings.get(index - 1).entry();
            return new Place(previous.lineSpan().end(), previous.indentText(), previous.marker(), false);
        }
        if (!siblings.isEmpty()) {
            Bullet next = (Bullet) siblings.get(0).entry();
            return new Place(next.lineSpan().start(), next.indentText(), next.marker(), false);
        }
        if (parent != null) {
            List<Integer> continuation = parent.continuation();
            int last = continuation.isEmpty() ? parent.firstLine() : continuation.get(continuation.size() - 1);
            return new Place(text().lines().get(last).end(), " ".repeat(parent.contentColumn()), parent.marker(), false);
        }
        String name = sectionName(rule);
        Section section = name == null ? null : sections.get(name);
        if (section != null) {
            int lastLine = section.first();
            if (!"under-heading".equals(rule.insert().place())) {
                for (int line = section.first() + 1; line < section.end(); line++) {
                    if (!isBlankLine(line)) {
                        lastLine = line;
                    }
                }
            }
            return new Place(text().lines().get(lastLine).end(), "", '-', true);
        }
        CreateContainer create = rule.insert().create();
        if (create == null || !"end-of-document".equals(create.at()) || create.text() == null) {
            Plan.refuse("The file has no section to add the " + rule.type() + " to.");
            return null;
        }
        int offset = text().length();
        boolean blankOrEmpty = text().length() == text().bomLength() || isBlankLine(text().lines().size() - 1);
        plan.add(SpliceOperation.ENSURE_CONTAINER, offset, offset, asLines(create.text(), offset, !blankOrEmpty, newlineAt(offset)));
        return new Place(offset, "", '-', true);
    }

    /** The section a rule's new items go in: its insert's {@code container}, else the first it stands {@code within}. */
    private static String sectionName(Rule rule) {
        if (rule.insert() != null && rule.insert().container() != null) {
            return rule.insert().container();
        }
        return rule.within() == null || rule.within().isEmpty() ? null : rule.within().get(0);
    }

    private boolean isBlankLine(int index) {
        TextLine line = text().lines().get(index);
        byte[] bytes = text().bytes();
        for (int i = line.start(); i < line.contentEnd(); i++) {
            if (bytes[i] != ' ' && bytes[i] != '\t') {
                return false;
            }
        }
        return true;
    }

    /**
     * The elements a new or moved item of {@code rule} stands among (FBL 0.7 §6.2): those read from items nested in
     * {@code parent}, or, at the top level, the top-level items of the rule's section.
     */
    private List<ReadElement> siblings(Plan plan, Rule rule, ReadElement parent) {
        String name = sectionName(rule);
        List<ReadElement> found = new ArrayList<>();
        for (ReadElement element : plan.reading().elements()) {
            if (!(element.entry() instanceof Bullet item) || element.parent() != parent) {
                continue;
            }
            if (parent != null || item.parent() == null && (name == null || standsIn(item, name))) {
                found.add(element);
            }
        }
        return found;
    }

    /**
     * A retype (FBL 0.7 §6.4): when the new type's rule has an {@code emit}, one {@code re-emit-line} of the item's text
     * from that {@code emit} with the retype's values; the marker, the continuation and the nested items stay as they
     * are, and nothing is warned of. The id is the one given, else the item's own.
     */
    @Override
    public void retype(Plan plan, ReadElement element, Rule rule, Map<String, Object> values) {
        String emit = rule.insert() == null ? null : rule.insert().emit();
        if (emit == null) {
            Plan.refuse("This file's binding cannot change an element's type; only a persistence plugin can.");
            return;
        }
        Bullet item = (Bullet) element.entry();
        // The continuation stays where it is, so it is no part of the item's text.
        Map<String, Object> given = new LinkedHashMap<>();
        for (Map.Entry<String, Object> value : values.entrySet()) {
            AttributeBinding binding = rule.attribute(value.getKey());
            if (binding == null || !binding.continuation()) {
                given.put(value.getKey(), value.getValue());
            }
        }
        String id = given.get("id") instanceof String text ? text
                : element.idRead() != null && element.idRead().value() instanceof String text ? text : element.id();
        String line = NewText.render(emit, name -> placeholder(rule, name, given, id, null, null));
        Span span = item.firstLineSpan();
        byte[] bytes = text().bytes();
        // An item with no text has its marker last on the line: the text is written a space after it.
        boolean lead = span.start() == span.end() && span.start() > 0 && bytes[span.start() - 1] != ' ' && bytes[span.start() - 1] != '\t';
        plan.add(SpliceOperation.RE_EMIT_LINE, span, (lead ? " " : "") + line);
    }

    /**
     * A move (FBL 0.7 §5.5, §6.3): the item's line span is removed, and inserted where a new item would go at
     * {@code position} among {@code parent}'s children as they are without it, every line that is not blank shifted by
     * the difference between the column a new item's marker would have there and the column its marker had. A move to
     * where the item stands already writes nothing. In a body whose last line has no line ending the body keeps having
     * none (FBL §6.3): an item moved from the end of it takes a line ending and leaves the one of the line before it
     * removed, and an item moved to the end of it is written after a line break and without its own last ending.
     */
    @Override
    public void moveTo(Plan plan, ReadElement element, ReadElement parent, ChangePosition position) {
        Bullet item = (Bullet) element.entry();
        Span span = item.lineSpan();
        List<ReadElement> all = siblings(plan, element.rule(), parent);
        List<ReadElement> siblings = all.stream().filter(sibling -> sibling != element).toList();
        int index = EditPlanner.positionIndex(position, siblings, element.rule().type());
        if (all.indexOf(element) == index) {
            return;
        }
        Place place = place(plan, element.rule(), parent == null ? null : (Bullet) parent.entry(), siblings, index);
        // The place is taken in the body before the edit: just after the item's old parent is where the item starts.
        int offset = index > 0 && contains(siblings.get(index - 1).entry().lineSpan(), span) ? span.start() : place.offset();
        int shift = Columns.of(place.indent()) - item.markerColumn();
        List<Columns.Line> lines = Columns.linesOf(text().text(span));
        StringBuilder built = new StringBuilder();
        for (Columns.Line line : lines) {
            built.append(line.line().replaceAll("[ \\t]", "").isEmpty() ? line.line() : Columns.shifted(line.line(), shift)).append(line.ending());
        }
        String moved = built.toString();
        Span removed = span;
        List<TextLine> textLines = text().lines();
        boolean endless = text().length() > 0 && textLines.get(textLines.size() - 1).ending().isEmpty();
        // Inserted right after the bytes it is taken from, the item stands where it would stand inserted before them.
        if (endless && offset == span.end()) {
            offset = span.start();
        }
        if (endless && span.end() == text().length() && offset != span.start()) {
            // The item ends the body without a line ending: it takes one, and the line before it gives up its own.
            TextLine previous = textLines.get(text().lineIndexAt(span.start()) - 1);
            moved += newlineAt(offset);
            removed = new Span(previous.contentEnd(), span.end());
        } else if (endless && offset == text().length()) {
            // The item goes to the end of the body: the line break first, and none after it.
            Columns.Line last = lines.get(lines.size() - 1);
            moved = newlineAt(offset) + moved.substring(0, moved.length() - last.ending().length());
        }
        plan.add(SpliceOperation.REMOVE_ENTRY, removed, "");
        plan.add(SpliceOperation.INSERT_ENTRY, offset, offset, moved);
    }

    private static boolean contains(Span outer, Span inner) {
        return outer.start() <= inner.start() && inner.end() <= outer.end();
    }
}
