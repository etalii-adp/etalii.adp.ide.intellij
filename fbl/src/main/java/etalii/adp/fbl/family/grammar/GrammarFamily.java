package etalii.adp.fbl.family.grammar;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import etalii.adp.fbl.Edit;
import etalii.adp.fbl.FblOptions;
import etalii.adp.fbl.FindingCodes;
import etalii.adp.fbl.FindingSeverity;
import etalii.adp.fbl.Splice;
import etalii.adp.fbl.SpliceOperation;
import etalii.adp.fbl.document.AttributeBinding;
import etalii.adp.fbl.document.BlockRule;
import etalii.adp.fbl.document.CreateChild;
import etalii.adp.fbl.document.FblBinding;
import etalii.adp.fbl.document.GrammarBody;
import etalii.adp.fbl.document.GrammarSlot;
import etalii.adp.fbl.document.HeaderSettings;
import etalii.adp.fbl.document.InsertSettings;
import etalii.adp.fbl.document.RemoveSettings;
import etalii.adp.fbl.document.Rule;
import etalii.adp.fbl.document.Slot;
import etalii.adp.fbl.document.SlotEscape;
import etalii.adp.fbl.expression.CelMap;
import etalii.adp.fbl.expression.RegexMatch;
import etalii.adp.fbl.plan.EmitPart;
import etalii.adp.fbl.plan.NewText;
import etalii.adp.fbl.plan.Plan;
import etalii.adp.fbl.rule.Candidate;
import etalii.adp.fbl.rule.CelExtra;
import etalii.adp.fbl.rule.Entry;
import etalii.adp.fbl.rule.FamilyReader;
import etalii.adp.fbl.rule.InsertRequest;
import etalii.adp.fbl.rule.ReadElement;
import etalii.adp.fbl.rule.SlotChange;
import etalii.adp.fbl.rule.SlotRead;
import etalii.adp.fbl.text.BodyText;
import etalii.adp.fbl.text.Span;
import etalii.adp.fbl.text.TextLine;

/**
 * The {@code grammar} family (FBL 0.9 §4.9): a body read by the grammar its binding carries, built by EtAlii.Lark. Its
 * entries are the nodes and tokens of the tree the grammar gives, addressed by their rules', aliases' and terminals' names;
 * every byte no rule maps is kept as it is.
 */
public final class GrammarFamily extends FamilyReader {

    private final Map<String, List<GrammarSelector.Segment>> selectors = new HashMap<>();
    private final Map<GrammarNode, CelMap> cel = new HashMap<>();
    // The lines that hold only comments, each by the last of them to the first (FBL 0.11 §4.9, rules 1 and 3).
    private final Map<Integer, Integer> commentLines = new HashMap<>();
    private final Map<Integer, Integer> commentEnds = new HashMap<>();
    private List<Entry> entries = List.of();
    private List<Span> leaves = List.of();
    private List<Span> tokens = List.of();
    private final Set<GrammarNode> unclosed = new HashSet<>();
    private GrammarNode root;
    private int skipped;
    // FBL 0.15 §4.9: the prefixes and bases the directives declare, each in force from the end of its directive.
    private final List<Declaration> declarations = new ArrayList<>();
    private final List<Base> bases = new ArrayList<>();
    // FBL 0.15 §4.9: per ordinal of the body, the number of each node it numbers.
    private final Map<String, Map<GrammarNode, Integer>> ordinals = new HashMap<>();

    private record Declaration(int at, String name, String iri) {
    }

    private record Base(int at, String iri) {
    }

    public GrammarFamily(BodyText text, FblBinding binding, FblOptions options) {
        super(text, binding, options);
    }

    @Override
    public String familyName() {
        return "grammar";
    }

    @Override
    public List<Entry> entries() {
        return entries;
    }

    @Override
    public List<Span> leaves() {
        return leaves;
    }

    @Override
    public boolean isTrivia(Span gap) {
        return isWhitespace(gap);
    }

    private GrammarBuild grammar() {
        GrammarBody body = binding().body().grammar();
        if (body == null || !(body.built() instanceof GrammarBuild built)) {
            throw new IllegalStateException("The binding '" + binding().name() + "' has no built grammar.");
        }
        return built;
    }

    // ---- reading ----

    @Override
    public void parse() {
        GrammarParser.Reading reading;
        try {
            reading = new GrammarParser(grammar(), text()).parse();
        } catch (GrammarParser.SyntaxException e) {
            setUnreadable(new etalii.adp.fbl.rule.Unreadable(e.offset(), "The body does not read by its grammar: " + e.getMessage()));
            return;
        }
        root = reading.root();
        entries = new ArrayList<>(reading.nodes());
        leaves = new ArrayList<>(reading.tokens());
        List<Span> ordered = new ArrayList<>(reading.tokens());
        ordered.sort(Comparator.comparingInt(Span::start));
        tokens = ordered;
        for (Span comment : reading.comments()) {
            rememberComment(comment);
        }
        for (Entry entry : entries) {
            entry.setLineSpan(lineSpanOf((GrammarNode) entry));
        }
        for (GrammarParser.Skipped skip : reading.skipped()) {
            reportSkipped(skip);
        }
        skipped = reading.skipped().size();
        for (int open : reading.unclosed()) {
            reportUnclosed(open);
        }
        for (Span comment : reading.unclosedComments()) {
            int end = Math.min(comment.end(), text().lines().get(text().lineIndexAt(comment.start())).contentEnd());
            report(FindingCodes.UNCLOSED_COMMENT, FindingSeverity.WARNING, "This comment is never closed, so it runs to the end of the file.",
                    new Span(comment.start(), end));
        }
        readDirectives();
        readOrdinals();
    }

    /**
     * The prefixes and bases the directives of {@code body.prefixes} declare, each in force from the end of its directive,
     * and the first term under a prefix none is in force for, which makes the body unreadable (FBL 0.15 §4.9).
     */
    private void readDirectives() {
        GrammarBody.Prefixes settings = binding().body().grammar().prefixes();
        if (settings == null || root == null) {
            return;
        }
        record Directive(GrammarNode node, Slot name, Slot iri) {
        }
        List<Directive> directives = new ArrayList<>();
        List<Span> declaring = new ArrayList<>();
        for (GrammarBody.Directive directive : settings.declarations()) {
            for (GrammarNode node : match(root, directive.at(), false)) {
                directives.add(new Directive(node, directive.name(), directive.iri()));
                declaring.add(node.own());
            }
        }
        for (GrammarBody.Directive directive : settings.bases()) {
            for (GrammarNode node : match(root, directive.at(), false)) {
                directives.add(new Directive(node, null, directive.iri()));
            }
        }
        directives.sort(Comparator.comparingInt(directive -> directive.node().own().start()));
        for (Directive directive : directives) {
            String written = directiveValue(directive.node(), directive.iri());
            String iri = resolved(settings, written == null ? "" : written, bases.isEmpty() ? null : bases.get(bases.size() - 1).iri());
            String name = directive.name() == null ? null : directiveValue(directive.node(), directive.name());
            if (name != null) {
                declarations.add(new Declaration(directive.node().own().end(), name, iri));
            } else {
                bases.add(new Base(directive.node().own().end(), iri));
            }
        }
        String prefixed = "^(?:" + settings.prefixed() + ")\\z";
        Integer undeclaredAt = null;
        String undeclared = null;
        for (Entry entry : entries) {
            GrammarNode node = (GrammarNode) entry;
            if (node == root || !settings.terminals().contains(node.name())) {
                continue;
            }
            RegexMatch matched = regex(prefixed, false).match(textOf(node));
            RegexMatch.Group group = matched == null ? null : matched.group("prefix");
            if (group == null || !group.success()) {
                continue;
            }
            String prefix = group.value();
            int start = node.own().start();
            boolean declared = declarations.stream().anyMatch(declaration -> declaration.at() <= start && declaration.name().equals(prefix));
            boolean inDirective = declaring.stream().anyMatch(own -> own.start() <= start && start < own.end());
            if (!declared && !inDirective && (undeclaredAt == null || start < undeclaredAt)) {
                undeclaredAt = start;
                undeclared = prefix;
            }
        }
        if (undeclaredAt != null) {
            setUnreadable(new etalii.adp.fbl.rule.Unreadable(undeclaredAt, "The prefix '" + undeclared + ":' is not declared."));
        }
    }

    /** A directive's name or IRI, as its slot reads it from the directive; null when it reads none. */
    private String directiveValue(GrammarNode directive, Slot slot) {
        if (slot == null || slot.node() == null) {
            return null;
        }
        List<GrammarNode> found = match(directive, slot.node(), true);
        if (found.isEmpty()) {
            return null;
        }
        SlotRead read = readText(found.get(0), slot);
        return read.present() && read.wire() != null ? read.wire() : null;
    }

    /** A term written whole: without what {@code absolute} leaves out, its numeric escapes read, resolved against {@code base}. */
    private String resolved(GrammarBody.Prefixes settings, String written, String base) {
        RegexMatch matched = regex("^(?:" + settings.absolute() + ")\\z", false).match(written);
        RegexMatch.Group group = matched == null ? null : matched.group("value");
        String inner = group != null && group.success() ? group.value() : written;
        String value = NUMERIC_ESCAPES.read(inner);
        if (base == null) {
            return value;
        }
        if (value.isEmpty()) {
            return base;
        }
        if (Iri.isAbsolute(value)) {
            return value;
        }
        String resolved = Iri.resolve(base, value);
        return resolved != null ? resolved : value;
    }

    private static final SlotEscape NUMERIC_ESCAPES = new SlotEscape('\\', '\\', null, null, Map.of('u', 4, 'U', 8), null);

    /**
     * A term, as a slot with {@code expand} reads it (FBL 0.15 §4.9): a keyword's IRI, the IRI of a prefixed name under the
     * last declaration in force where it stands, or the IRI written whole, against the base in force there.
     */
    private String expanded(GrammarNode target, GrammarSlot.Expand expand) {
        String text = textOf(target);
        String keyword = expand.keywords().get(text);
        if (keyword != null) {
            return keyword;
        }
        GrammarBody.Prefixes settings = binding().body().grammar().prefixes();
        if (settings == null) {
            return text;
        }
        int start = target.own().start();
        RegexMatch matched = regex("^(?:" + settings.prefixed() + ")\\z", false).match(text);
        if (matched != null) {
            RegexMatch.Group prefix = matched.group("prefix");
            RegexMatch.Group local = matched.group("local");
            String p = prefix.success() ? prefix.value() : "";
            String l = local.success() ? local.value() : "";
            for (int i = declarations.size() - 1; i >= 0; i--) {
                Declaration declaration = declarations.get(i);
                if (declaration.at() <= start && declaration.name().equals(p)) {
                    StringBuilder read = new StringBuilder(declaration.iri());
                    for (int c = 0; c < l.length(); c++) {
                        char ch = l.charAt(c);
                        if (ch == '\\' && c + 1 < l.length()) {
                            ch = l.charAt(++c);
                        }
                        read.append(ch);
                    }
                    return read.toString();
                }
            }
            return text;
        }
        String base = null;
        for (int i = bases.size() - 1; i >= 0; i--) {
            if (bases.get(i).at() <= start) {
                base = bases.get(i).iri();
                break;
            }
        }
        return resolved(settings, text, base);
    }

    /**
     * A term as a set or an add writes it (FBL 0.15 §6.3): its keyword, else under the longest declared prefix that leaves a
     * local name {@code local} admits, a later declaration winning a tie, else written whole.
     */
    private String compressed(String iri, GrammarSlot.Expand expand) {
        for (Map.Entry<String, String> keyword : expand.keywords().entrySet()) {
            if (keyword.getValue().equals(iri)) {
                return keyword.getKey();
            }
        }
        String whole = "<" + iri + ">";
        GrammarBody.Prefixes settings = binding().body().grammar().prefixes();
        if (settings == null) {
            return whole;
        }
        Declaration best = null;
        for (Declaration declaration : declarations) {
            if (iri.startsWith(declaration.iri()) && iri.length() != declaration.iri().length() && (best == null || declaration.iri().length() >= best.iri().length())) {
                best = declaration;
            }
        }
        if (best == null) {
            return whole;
        }
        String local = iri.substring(best.iri().length());
        return regex("^(?:" + settings.local() + ")\\z", false).isMatch(local) ? best.name() + ":" + local : whole;
    }

    /**
     * The numberings of {@code body.ordinals} (FBL 0.15 §4.9): the nodes each selects numbered from 0, in document order with
     * a node before the nodes it holds, and a node of the terminal {@code same} taking the number of an earlier one with its text.
     */
    private void readOrdinals() {
        if (root == null) {
            return;
        }
        for (Map.Entry<String, GrammarBody.Ordinal> numbering : binding().body().grammar().ordinals().entrySet()) {
            Set<GrammarNode> found = new LinkedHashSet<>();
            for (String at : numbering.getValue().at()) {
                found.addAll(match(root, at, false));
            }
            List<GrammarNode> nodes = new ArrayList<>(found);
            nodes.sort(Comparator.comparingInt((GrammarNode node) -> node.own().start()).thenComparing(node -> -node.own().end()).thenComparingInt(GrammarFamily::depth));
            Map<GrammarNode, Integer> numbers = new HashMap<>();
            Map<String, Integer> seen = new HashMap<>();
            int next = 0;
            String same = numbering.getValue().same();
            for (GrammarNode node : nodes) {
                int number;
                if (same != null && same.equals(node.name())) {
                    Integer earlier = seen.get(textOf(node));
                    if (earlier == null) {
                        earlier = next++;
                        seen.put(textOf(node), earlier);
                    }
                    number = earlier;
                } else {
                    number = next++;
                }
                numbers.put(node, number);
            }
            ordinals.put(numbering.getKey(), numbers);
        }
    }

    /**
     * A block the body ends inside (FBL 0.11 §4.9, rule 6), reported at its {@code open} token; the deepest node that holds
     * that token is the block, into which nothing can be added (rule 9).
     */
    private void reportUnclosed(int open) {
        GrammarNode block = null;
        int deepest = -1;
        for (Entry entry : entries) {
            GrammarNode node = (GrammarNode) entry;
            if (!node.isToken() && node.hasSpan() && node.own().start() <= open && open < node.own().end()) {
                int depth = depth(node);
                if (depth > deepest) {
                    deepest = depth;
                    block = node;
                }
            }
        }
        if (block != null) {
            unclosed.add(block);
        }
        report(FindingCodes.UNCLOSED_BLOCK, FindingSeverity.WARNING, "This block is never closed, so it runs to the end of the file.", new Span(open, open + 1));
    }

    private static int depth(GrammarNode node) {
        int depth = 0;
        for (Entry parent = node.parent(); parent != null; parent = parent.parent()) {
            depth++;
        }
        return depth;
    }

    /** Skipped text, reported once where reading stopped, with the length of the text skipped from there (FBL 0.9 §4.9, §7.4). */
    private void reportSkipped(GrammarParser.Skipped skip) {
        GrammarBody body = binding().body().grammar();
        String unit = body != null && body.recover() != null ? body.recover().unit() : null;
        if (skip.unmatched()) {
            report(FindingCodes.UNMATCHED_CLOSE, FindingSeverity.WARNING, "This closes no block; it is kept as it is and binds nothing.", skip.text());
            return;
        }
        report(FindingCodes.UNPARSED_TEXT, FindingSeverity.WARNING, "This text does not read as a " + unit + " of the grammar; it is kept as it is and binds nothing.",
                new Span(skip.stop(), skip.text().end()));
    }

    /**
     * A comment (FBL 0.11 §4.9, rules 1 and 3): where it ends, and, when it starts its line and only whitespace or comments
     * follow it, the first line of the lines it fills, by its last, so that the entry below it takes it as a leading comment.
     */
    private void rememberComment(Span comment) {
        commentEnds.put(comment.start(), comment.end());
        int last = text().lineIndexAt(Math.max(comment.start(), comment.end() - 1));
        if (onlyWhitespaceBefore(comment.start()) && onlyCommentsAfter(comment.end())) {
            commentLines.put(last, text().lineIndexAt(comment.start()));
        }
    }

    /**
     * The line span (FBL §4.1.1, FBL 0.11 §4.9): the entry's first line to its last, when only whitespace stands before it
     * and only whitespace or a comment after it, extended upwards over the lines directly above it that hold only comments
     * (rule 1), and downwards to the last line of a trailing comment that closes on a later line (rule 3).
     */
    private Span lineSpanOf(GrammarNode node) {
        if (!node.hasSpan() || node.own().end() == node.own().start()) {
            return null;
        }
        // A node whose last token is a line ending ends its line itself, as a statement of '_NL' does.
        boolean endsItsLine = text().bytes()[node.own().end() - 1] == '\n';
        if (!onlyWhitespaceBefore(node.own().start()) || (!endsItsLine && !onlyCommentsAfter(node.own().end()))) {
            return null;
        }
        int first = text().lineIndexAt(node.own().start());
        int last = text().lineIndexAt(node.own().end() - 1);
        while (first > 0 && commentLines.containsKey(first - 1)) {
            first = commentLines.get(first - 1);
        }
        if (!endsItsLine) {
            last = Math.max(last, lastLineOfTrailingComments(node.own().end()));
        }
        return new Span(text().lines().get(first).start(), text().lines().get(last).end());
    }

    /** The line the comments after {@code offset} on its line end on: a later one for a comment that closes there. */
    private int lastLineOfTrailingComments(int offset) {
        int line = text().lineIndexAt(offset);
        int last = line;
        int contentEnd = text().lines().get(line).contentEnd();
        for (int i = offset; i < contentEnd; i++) {
            Integer end = commentEnds.get(i);
            if (end == null) {
                continue;
            }
            last = Math.max(last, text().lineIndexAt(Math.max(i, end - 1)));
            i = end - 1;
        }
        return last;
    }

    /** Whether only whitespace and comments follow {@code offset} on its line. */
    private boolean onlyCommentsAfter(int offset) {
        TextLine line = text().lines().get(text().lineIndexAt(offset));
        byte[] bytes = text().bytes();
        for (int i = offset; i < line.contentEnd(); i++) {
            Integer end = commentEnds.get(i);
            if (end != null) {
                i = end - 1;
                continue;
            }
            if (bytes[i] != ' ' && bytes[i] != '\t') {
                return false;
            }
        }
        return true;
    }

    /** The bytes of a node's own span: its text (FBL 0.9 §4.9). */
    private String textOf(GrammarNode node) {
        return text().text(node.own());
    }

    private final Function<GrammarNode, String> textOf = this::textOf;

    private List<GrammarSelector.Segment> selector(String selector, boolean slot) {
        String key = (slot ? "s:" : "a:") + selector;
        List<GrammarSelector.Segment> segments = selectors.get(key);
        if (segments == null) {
            segments = GrammarSelector.parse(selector, slot);
            if (segments == null) {
                throw new IllegalStateException("'" + selector + "' was checked as a selector when the binding loaded.");
            }
            selectors.put(key, segments);
        }
        return segments;
    }

    private List<GrammarNode> match(GrammarNode from, String selector, boolean slot) {
        return GrammarSelector.match(from, selector(selector, slot), textOf);
    }

    @Override
    public List<Candidate> candidates(Rule rule) {
        if (rule.at() == null || root == null) {
            return List.of();
        }
        List<Candidate> candidates = new ArrayList<>();
        for (GrammarNode node : match(root, rule.at(), false)) {
            candidates.add(new Candidate(rule, null, node, Map.of()));
        }
        return candidates;
    }

    /** The nodes a block rule's {@code at} selects (FBL 0.11 §4.9): entries that produce no element, such as views. */
    @Override
    public List<Candidate> blockCandidates(BlockRule block) {
        if (block.at() == null || root == null) {
            return List.of();
        }
        List<Candidate> candidates = new ArrayList<>();
        for (GrammarNode node : match(root, block.at(), false)) {
            candidates.add(new Candidate(null, block, node, Map.of()));
        }
        return candidates;
    }

    /** A node as CEL sees it (FBL §4.1.4): its {@code type}, {@code text} and {@code children}, an empty part null and a token's children none. */
    @Override
    public Object celValue(Candidate candidate) {
        return cel((GrammarNode) candidate.entry());
    }

    private CelMap cel(GrammarNode node) {
        if (node.isEmpty()) {
            return null;
        }
        CelMap map = cel.get(node);
        if (map != null) {
            return map;
        }
        map = new CelMap();
        map.put("type", node.name());
        map.put("text", textOf(node));
        List<Object> children = new ArrayList<>();
        for (GrammarNode part : node.parts()) {
            children.add(cel(part));
        }
        map.put("children", children);
        cel.put(node, map);
        return map;
    }

    @Override
    public CelExtra celExtra(Candidate candidate) {
        return new CelExtra("path", new CelMap());
    }

    private static GrammarSlot g(Slot slot) {
        return slot == null ? null : slot.grammar();
    }

    private static SlotEscape escapeOf(Slot slot) {
        GrammarSlot g = g(slot);
        return g == null ? null : g.escape();
    }

    private static String splitOf(Slot slot) {
        GrammarSlot g = g(slot);
        return g == null ? null : g.split();
    }

    private static Map<String, Slot> itemsOf(Slot slot) {
        GrammarSlot g = g(slot);
        return g == null ? null : g.items();
    }

    private static List<Slot> gatherOf(Slot slot) {
        GrammarSlot g = g(slot);
        return g == null ? List.of() : g.gather();
    }

    /**
     * A {@code {node}} slot (FBL 0.9 §4.9, §5.2): the text of the first node or token, in document order, its selector
     * reaches from the entry; with {@code match}, the group {@code value} of the expression the whole text matches, whose
     * span is the value's. A text the expression does not match is read-only and absent (research R8), so its bytes are kept.
     */
    @Override
    public SlotRead read(Candidate candidate, Slot slot) {
        String selector = slot.node();
        if (selector == null) {
            return SlotRead.readOnlyAbsent("A grammar entry has no " + slot + ".");
        }
        GrammarSlot g = slot.grammar();
        if (g.holds() != null) {
            return readFlag(candidate, slot, selector);
        }
        if (g.items() != null) {
            return readRecords(candidate, slot, selector);
        }
        if (g.split() != null || !g.gather().isEmpty()) {
            return readItems(candidate, slot, selector);
        }
        List<GrammarNode> nodes = match((GrammarNode) candidate.entry(), selector, true);
        return nodes.isEmpty() ? SlotRead.ABSENT : readNode(nodes.get(0), slot);
    }

    /** A node's value as its slot reads it: its number, its name, the IRI its term stands for (FBL 0.15 §4.9), or its text. */
    private SlotRead readNode(GrammarNode node, Slot slot) {
        GrammarSlot g = g(slot);
        if (g != null && g.ordinal() != null) {
            // A node's number or its name is no text of the body, and is not written (FBL 0.15 §4.9).
            Integer number = ordinals.getOrDefault(g.ordinal(), Map.of()).get(node);
            return number == null ? SlotRead.ABSENT
                    : new SlotRead(number.toString(), node.own(), true, false, "A number the reading gives a node is not written in the file.").withNode(node);
        }
        if (g != null && g.name()) {
            return new SlotRead(node.name(), node.own(), true, false, "A node's name is not written in the file.").withNode(node);
        }
        if (g != null && g.expand() != null) {
            String value = expanded(node, g.expand());
            return new SlotRead(value, node.own(), true, true).withNode(node).withWire(value);
        }
        return readText(node, slot);
    }

    /**
     * A {@code {node}} slot of a {@code many} attribute (FBL 0.11 §5.2): every node its selector reaches, in document order,
     * each one item, or, with {@code split}, each holding the items its value is cut into (FBL 0.13 §4.9).
     */
    @Override
    public SlotRead readMany(Candidate candidate, Slot slot) {
        return slot.node() != null && itemsOf(slot) == null ? readItems(candidate, slot, slot.node()) : read(candidate, slot);
    }

    /**
     * The structured values of a slot with {@code items} (FBL 0.12 §5.2): one for each node its selector reaches, in document
     * order, a map from each item attribute to what its own {@code {node}} slot reads relative to that node; an item attribute
     * a node does not hold is absent from its map, and one whose {@code match} its text does not match makes the slot read-only.
     */
    private SlotRead readRecords(Candidate candidate, Slot slot, String selector) {
        List<GrammarValues.Record> records = new ArrayList<>();
        String reason = null;
        for (GrammarNode node : match((GrammarNode) candidate.entry(), selector, true)) {
            Map<String, SlotRead> values = new java.util.LinkedHashMap<>();
            for (Map.Entry<String, Slot> item : itemsOf(slot).entrySet()) {
                SlotRead read = readItem(node, item.getValue());
                if (read.present()) {
                    values.put(item.getKey(), read);
                } else if (!read.writable() && reason == null) {
                    reason = read.reason();
                }
            }
            records.add(new GrammarValues.Record(node, values));
        }
        List<Object> list = new ArrayList<>();
        for (GrammarValues.Record record : records) {
            Map<String, Object> map = new java.util.LinkedHashMap<>();
            record.values().forEach((name, read) -> map.put(name, read.value()));
            list.add(map);
        }
        return new SlotRead(list, null, !records.isEmpty(), reason == null, reason).withNode(new GrammarValues.Records(records));
    }

    /** An item attribute of the structured value {@code node} holds: the first node its slot's selector reaches from it. */
    private SlotRead readItem(GrammarNode node, Slot item) {
        if (item.node() == null) {
            return SlotRead.ABSENT;
        }
        List<GrammarNode> found = match(node, item.node(), true);
        return found.isEmpty() ? SlotRead.ABSENT : readNode(found.get(0), item);
    }

    /**
     * The items of a slot (FBL 0.13 §4.9): with {@code split}, the slot is present even where it reaches no node or no item,
     * as a list holds no item; a node whose text its {@code match} does not match holds none, and makes the slot read-only.
     * With {@code gather} (FBL 0.11 §5.2), the nodes its further slots reach follow, each read by its own slot, and every
     * node's items stand in document order.
     */
    private SlotRead readItems(Candidate candidate, Slot slot, String selector) {
        List<GrammarValues.Value> values = new ArrayList<>();
        List<GrammarValues.Item> items = new ArrayList<>();
        String reason = null;
        for (Reach reach : reached(candidate, slot, selector)) {
            SlotRead read = readNode(reach.node(), reach.by());
            if (!read.present() || read.span() == null || read.wire() == null) {
                if (reason == null) {
                    reason = read.reason();
                }
                continue;
            }
            values.add(new GrammarValues.Value(reach.node(), read.span()));
            String split = splitOf(reach.by());
            if (split == null) {
                items.add(new GrammarValues.Item((String) read.value(), read.span(), reach.node()));
            } else {
                SlotEscape escape = escapeOf(reach.by());
                for (SplitItems.Piece piece : SplitItems.cut(read.wire(), read.span().start(), split)) {
                    items.add(new GrammarValues.Item(escape != null ? escape.read(piece.text()) : piece.text(), piece.span(), reach.node()));
                }
            }
        }
        List<Object> list = new ArrayList<>();
        for (GrammarValues.Item item : items) {
            list.add(item.value());
        }
        boolean listed = splitOf(slot) != null || !gatherOf(slot).isEmpty();
        return new SlotRead(list, null, listed || !items.isEmpty(), reason == null, reason).withNode(new GrammarValues.Items(values, items));
    }

    /**
     * A flag (FBL 0.18 §4.9): present when a node the slot's selector reaches has the text of {@code holds} as its value, ASCII
     * letters compared without regard to case, a node whose text the slot's {@code match} does not match holding nothing. Its
     * span is that of the first node that holds it, which is where it is first written.
     */
    private SlotRead readFlag(Candidate candidate, Slot slot, String selector) {
        List<GrammarNode> reached = new ArrayList<>();
        for (GrammarNode node : match((GrammarNode) candidate.entry(), selector, true)) {
            if (node.hasSpan()) {
                reached.add(node);
            }
        }
        String holds = slot.grammar().holds();
        List<GrammarNode> holding = new ArrayList<>();
        for (GrammarNode node : reached) {
            SlotRead read = readNode(node, slot);
            if (read.present() && read.value() instanceof String value && equalsIgnoreAsciiCase(value, holds)) {
                holding.add(node);
            }
        }
        boolean present = !holding.isEmpty();
        return new SlotRead(present, present ? holding.get(0).own() : null, present, true)
                .withNode(new GrammarValues.Flag(holding, reached.isEmpty() ? null : reached.get(reached.size() - 1)));
    }

    private static boolean equalsIgnoreAsciiCase(String a, String b) {
        return NewText.lowerAscii(a).equals(NewText.lowerAscii(b));
    }

    private record Reach(GrammarNode node, Slot by) {
    }

    /** Every node a slot's selector reaches from the entry, with those of its {@code gather}, in document order, each with the slot that reads it. */
    private List<Reach> reached(Candidate candidate, Slot slot, String selector) {
        GrammarNode entry = (GrammarNode) candidate.entry();
        List<Reach> reached = new ArrayList<>();
        for (GrammarNode node : match(entry, selector, true)) {
            reached.add(new Reach(node, slot));
        }
        if (gatherOf(slot).isEmpty()) {
            return reached;
        }
        for (Slot by : gatherOf(slot)) {
            if (by.node() == null) {
                continue;
            }
            for (GrammarNode node : match(entry, by.node(), true)) {
                reached.add(new Reach(node, by));
            }
        }
        reached.sort(Comparator.comparingInt((Reach reach) -> reach.node().own().start()).thenComparingInt(reach -> reach.node().order()));
        return reached;
    }

    /** A node's value: its text, or the group {@code value} of the slot's {@code match}, its escapes resolved by the slot's {@code escape} (FBL 0.11 §5.2), the text as written its wire. */
    private SlotRead readText(GrammarNode node, Slot slot) {
        String text = textOf(node);
        SlotEscape escape = escapeOf(slot);
        GrammarSlot g = g(slot);
        String match = g == null ? null : g.match();
        if (match == null) {
            return new SlotRead(escape != null ? escape.read(text) : text, node.own(), true, true).withNode(node).withWire(text);
        }
        RegexMatch matched = regex("^(?:" + match + ")\\z", false).match(text);
        if (matched == null) {
            return SlotRead.readOnlyAbsent("'" + text + "' does not match the slot's match.");
        }
        RegexMatch.Group value = matched.group("value");
        String valueText = value.success() ? value.value() : "";
        int start = node.own().start() + Utf8.length(text, 0, value.success() ? value.start() : 0);
        Span span = new Span(start, start + Utf8.length(valueText));
        return new SlotRead(escape != null ? escape.read(valueText) : valueText, span, true, true).withNode(node).withWire(valueText);
    }

    @Override
    public SlotRead readRaw(Entry entry, String name) {
        Slot slot = new Slot(null, null, false, null, null, null, null, null, null, false, false,
                new GrammarSlot(name, null, null, null, null, null, null, null, null));
        return read(new Candidate(null, null, entry, Map.of()), slot);
    }

    @Override
    public boolean headerHolds(HeaderSettings header) {
        if (header.line() == null) {
            return true;
        }
        if (text().lines().isEmpty()) {
            return false;
        }
        TextLine first = text().lines().get(0);
        return regex(header.line(), false).isMatch(text().text(first.start(), first.contentEnd()));
    }

    // ---- writing (FBL 0.9 §4.9, §6.3) ----

    /**
     * A value as the family writes it: as text, through the binding's {@code map} when it has one, numbers and booleans as
     * FBL §6.3 writes them, escaped by the slot's {@code escape} (FBL 0.11 §6.3); a list as its items joined by the slot's
     * {@code separator}, {@code ", "} when it gives none (FBL 0.13 §6.3).
     */
    @Override
    public String format(SlotRead read, AttributeBinding binding, Object value) {
        if (binding != null && itemsOf(binding) != null && value instanceof List<?> records) {
            return records.stream().map(record -> recordText(binding, record)).collect(Collectors.joining(separator(binding)));
        }
        if (value instanceof List<?> list) {
            return list.stream().map(item -> escaped(binding, NewText.plain(item, binding))).collect(Collectors.joining(separator(binding)));
        }
        GrammarSlot g = g(binding);
        if (g != null && g.expand() != null) {
            // A term is written by its expand (FBL 0.15 §6.3).
            return compressed(NewText.plain(value, binding), g.expand());
        }
        String wire = binding == null ? null : NewText.wire(binding, value, read.wire());
        return wire != null ? wire : escaped(binding, NewText.plain(value, binding));
    }

    private static String escaped(Slot slot, String text) {
        SlotEscape escape = escapeOf(slot);
        return escape != null ? escape.write(text) : text;
    }

    private static String separator(Slot slot) {
        GrammarSlot g = g(slot);
        return g != null && g.separator() != null ? g.separator() : ", ";
    }

    /** A structured value as its slot's {@code create.emit} writes it (FBL 0.12 §6.3): each placeholder the value of that item attribute. */
    private static String recordText(AttributeBinding binding, Object record) {
        String emit = binding.create() != null && binding.create().emit() != null ? binding.create().emit() : "";
        return NewText.fill(emit, name -> {
            Slot slot = itemsOf(binding).get(name);
            return slot == null ? null : escaped(slot, NewText.plain(itemValue(record, name), null));
        });
    }

    /** The value a structured value gives an item attribute; null when it gives none. */
    private static Object itemValue(Object record, String name) {
        return record instanceof Map<?, ?> map ? map.get(name) : null;
    }

    /** A value as it is compared with another: a number as the number it is, so that {@code 0.30} and {@code 0.3} are one value, and any other text as it is. */
    private static String comparable(String text) {
        try {
            if (text.isEmpty() || !text.strip().equals(text)) {
                return text;
            }
            double number = Double.parseDouble(text);
            if (Double.isNaN(number) || Double.isInfinite(number)) {
                return text;
            }
            return new BigDecimal(Double.toString(number)).stripTrailingZeros().toPlainString();
        } catch (NumberFormatException e) {
            return text;
        }
    }

    /** A structured value as one text, for the difference of two lists: its item attributes' values in the binding's order, an absent one apart from every text. */
    private static String recordKey(List<String> values) {
        return values.stream().map(value -> value == null ? "\u0000" : comparable(value)).collect(Collectors.joining("\u001f"));
    }

    /** The structured values a slot reads, each as {@link #recordKey} writes it. */
    private static List<String> heldKeys(Map<String, Slot> items, List<GrammarValues.Record> records) {
        List<String> keys = new ArrayList<>();
        for (GrammarValues.Record record : records) {
            List<String> values = new ArrayList<>();
            for (String name : items.keySet()) {
                SlotRead read = record.values().get(name);
                values.add(read != null && read.value() instanceof String text ? text : null);
            }
            keys.add(recordKey(values));
        }
        return keys;
    }

    /** The structured values a set gives a slot, each as {@link #recordKey} writes it. */
    private static List<String> wantedKeys(Map<String, Slot> items, List<?> wanted) {
        List<String> keys = new ArrayList<>();
        for (Object record : wanted) {
            List<String> values = new ArrayList<>();
            for (String name : items.keySet()) {
                values.add(NewText.plain(itemValue(record, name), null));
            }
            keys.add(recordKey(values));
        }
        return keys;
    }

    /**
     * Writes the changes (FBL §6.1): a value emptied under {@code empty: "remove"} goes, a value the entry has is replaced,
     * and any other is inserted; when the entry would no longer read as the changes say, nothing is written and the set is
     * refused (FBL 0.9 §4.9, §6.4).
     */
    @Override
    public void write(Plan plan, ReadElement element, List<SlotChange> changes) {
        int mark = plan.mark();
        for (SlotChange change : changes) {
            if (change.isEmpty() && "remove".equals(change.binding().empty()) && removeSlot(plan, change)) {
                continue;
            }
            if (change.read().present() && replaceSlot(plan, change)) {
                continue;
            }
            insertSlot(plan, element, change);
        }
        if (readsBack(plan.since(mark), element, changes)) {
            return;
        }
        plan.discard(mark);
        Plan.refuse("The new " + changes.stream().map(SlotChange::attribute).collect(Collectors.joining(" and ")) + " would not read back from the text.");
    }

    /** The end of the last token before {@code offset}, or {@code offset} when none stands before it. */
    private int leafEndBefore(int offset) {
        int start = -1;
        for (Span leaf : leaves) {
            if (leaf.end() <= offset && leaf.end() > start) {
                start = leaf.end();
            }
        }
        return start < 0 ? offset : start;
    }

    /**
     * An emptied value under {@code empty: "remove"} (FBL 0.11 §4.9, <i>An absent part</i>): a {@code remove-key} of the
     * part's span and the whitespace between it and the token before it. A list's items are written as its difference instead.
     */
    private boolean removeSlot(Plan plan, SlotChange change) {
        if (!(change.read().node() instanceof GrammarNode node) || !node.hasSpan()) {
            return false;
        }
        plan.add(SpliceOperation.REMOVE_KEY, leafEndBefore(node.own().start()), node.own().end(), "");
        return true;
    }

    /**
     * A changed value: a {@code replace-value} of the value's span, the group {@code value} of the slot's {@code match} or the
     * node's own span, or, when the slot's {@code escape} gives a {@code requote}, of the whole node, the value between two of
     * it (FBL 0.15 §6.3, <i>A string</i>); a list of items, the difference ({@link #writeItems}), unless the slot reaches no node.
     */
    private boolean replaceSlot(Plan plan, SlotChange change) {
        Object node = change.read().node();
        if (node instanceof GrammarValues.Flag flag) {
            if (!Boolean.TRUE.equals(change.value())) {
                removeFlag(plan, flag);
            }
            return true;
        }
        if (node instanceof GrammarValues.Records records) {
            if (records.records().isEmpty()) {
                return false;
            }
            writeRecords(plan, change, records);
            return true;
        }
        if (node instanceof GrammarValues.Items items) {
            if (items.values().isEmpty()) {
                return false;
            }
            writeItems(plan, change, items);
            return true;
        }
        Span span = change.read().span();
        if (span == null) {
            return false;
        }
        SlotEscape escape = escapeOf(change.binding());
        if (escape != null && escape.requote() != null && node instanceof GrammarNode grammarNode && grammarNode.hasSpan()) {
            String requote = String.valueOf(escape.requote());
            plan.add(SpliceOperation.REPLACE_VALUE, grammarNode.own(), requote + format(change.read(), change.binding(), change.value()) + requote);
            return true;
        }
        plan.add(SpliceOperation.REPLACE_VALUE, span, format(change.read(), change.binding(), change.value()));
        return true;
    }

    /**
     * An attribute whose node is absent (FBL 0.11 §5.2, <i>An absent part</i>): written by its binding's {@code create}, its
     * {@code emit} by one {@code insert-key} right after the last token of the first attribute of {@code after} that is
     * present, the items of a list joined by the slot's separator, or each emitted in turn without {@code split}; refused
     * without {@code create.after} or when no attribute it lists is present. A list set to no item writes nothing. With
     * {@code pad}, each attribute of {@code after} before the present one is written first, empty, by its own {@code create}.
     */
    private void insertSlot(Plan plan, ReadElement element, SlotChange change) {
        Object node = change.read().node();
        if (node instanceof GrammarValues.Flag flag) {
            if (Boolean.TRUE.equals(change.value())) {
                insertFlag(plan, element, change, flag);
            }
            return;
        }
        if (node instanceof GrammarValues.Records) {
            if (!NewText.isEmpty(change.value())) {
                Plan.refuse("This " + element.rule().type() + " has no " + change.attribute() + " in this file to write an item after.");
            }
            return;
        }
        if (node instanceof GrammarValues.Items && NewText.isEmpty(change.value())) {
            return;
        }
        CreateChild create = change.binding().create();
        PartEnd end = create == null || create.after() == null ? null : partEnd(element, create.after());
        if (end == null || end.offset() == null) {
            Plan.refuse("This " + element.rule().type() + " has no " + change.attribute()
                    + " in this file to set, and a body read by its grammar is given no part an entry lacks.");
            return;
        }
        List<Object> values = node instanceof GrammarValues.Items && splitOf(change.binding()) == null ? new ArrayList<>(wanted(change)) : listOf(change.value());
        StringBuilder text = new StringBuilder();
        for (Object value : values) {
            text.append(NewText.fill(create.emit(), name -> name.equals("value") ? format(change.read(), change.binding(), value) : null));
        }
        String padding = create.pad() ? padding(element.rule(), create.after().subList(0, end.before())) : "";
        if (padding == null) {
            Plan.refuse("The binding gives no form to write the empty parts before a " + element.rule().type() + "'s " + change.attribute() + " in.");
            return;
        }
        plan.add(SpliceOperation.INSERT_KEY, end.offset(), end.offset(), padding + text);
    }

    private static List<Object> listOf(Object value) {
        List<Object> list = new ArrayList<>();
        list.add(value);
        return list;
    }

    /**
     * A flag cleared (FBL 0.18 §6.3): a {@code remove-key} of every node that holds it, each its own span and the whitespace
     * between it and the token before it, so that one written twice goes whole.
     */
    private void removeFlag(Plan plan, GrammarValues.Flag flag) {
        for (GrammarNode node : flag.holding()) {
            plan.add(SpliceOperation.REMOVE_KEY, leafEndBefore(node.own().start()), node.own().end(), "");
        }
    }

    /**
     * A flag set (FBL 0.18 §6.3): one {@code insert-key} of the slot's {@code create.emit}, its {@code {value}} the text of
     * {@code holds}, right after the last node the slot reaches, whatever that node holds, or, when it reaches none, after the
     * first present attribute of {@code create.after}; refused without a {@code create} or when none of {@code after} is present.
     */
    private void insertFlag(Plan plan, ReadElement element, SlotChange change, GrammarValues.Flag flag) {
        Integer offset = flag.last() != null ? flag.last().own().end() : null;
        CreateChild create = change.binding().create();
        if (offset == null && create != null && create.after() != null) {
            offset = partEnd(element, create.after()).offset();
        }
        if (create == null || offset == null) {
            Plan.refuse("This " + element.rule().type() + " has no " + change.attribute()
                    + " in this file to set, and a body read by its grammar is given no part an entry lacks.");
            return;
        }
        String holds = change.binding().grammar().holds();
        plan.add(SpliceOperation.INSERT_KEY, offset, offset, NewText.fill(create.emit(), name -> name.equals("value") ? holds : null));
    }

    /**
     * The empty parts a positional part is padded with (FBL 0.11 §4.9, {@code pad}): each of {@code absent}, which are
     * nearest first, written by its own {@code create.emit} with the empty value, nearest last; null when one has no emit.
     */
    private String padding(Rule rule, List<String> absent) {
        List<String> parts = new ArrayList<>();
        for (String name : absent) {
            AttributeBinding binding = rule.attribute(name);
            if (binding == null || binding.create() == null || binding.create().emit() == null || binding.create().emit().isEmpty()) {
                return null;
            }
            parts.add(0, NewText.fill(binding.create().emit(), placeholder -> placeholder.equals("value") ? format(SlotRead.ABSENT, binding, "") : null));
        }
        return String.join("", parts);
    }

    private record PartEnd(Integer offset, int before) {
    }

    /**
     * The end of the last token of the first attribute of {@code after} the entry holds a part of, and how many attributes of
     * {@code after} stand before it, absent.
     */
    private static PartEnd partEnd(ReadElement element, List<String> after) {
        for (int i = 0; i < after.size(); i++) {
            SlotRead read = element.slots().get(after.get(i));
            if (read == null || !read.present()) {
                continue;
            }
            if (read.node() instanceof GrammarNode node) {
                return new PartEnd(node.own().end(), i);
            }
            if (read.node() instanceof GrammarValues.Items items && !items.values().isEmpty()) {
                return new PartEnd(items.values().get(items.values().size() - 1).node().own().end(), i);
            }
            if (read.node() instanceof GrammarValues.Records records && !records.records().isEmpty()) {
                return new PartEnd(records.records().get(records.records().size() - 1).node().own().end(), i);
            }
        }
        return new PartEnd(null, after.size());
    }

    /** The items a set gives a list, as text. */
    private static List<String> wanted(SlotChange change) {
        List<String> wanted = new ArrayList<>();
        if (change.value() instanceof List<?> list) {
            for (Object value : list) {
                wanted.add(NewText.plain(value, null));
            }
        }
        return wanted;
    }

    /** The longest common subsequence of two lists, as pairs of their indices in order. */
    private static List<int[]> commonSubsequence(List<String> a, List<String> b) {
        int[][] length = new int[a.size() + 1][b.size() + 1];
        for (int i = a.size() - 1; i >= 0; i--) {
            for (int j = b.size() - 1; j >= 0; j--) {
                length[i][j] = a.get(i).equals(b.get(j)) ? length[i + 1][j + 1] + 1 : Math.max(length[i + 1][j], length[i][j + 1]);
            }
        }
        List<int[]> pairs = new ArrayList<>();
        int i = 0;
        int j = 0;
        while (i < a.size() && j < b.size()) {
            if (a.get(i).equals(b.get(j))) {
                pairs.add(new int[] {i, j});
                i++;
                j++;
            } else if (length[i + 1][j] >= length[i][j + 1]) {
                i++;
            } else {
                j++;
            }
        }
        return pairs;
    }

    /**
     * A set of a list of items (FBL 0.11 §5.2, FBL 0.13 §6.3): the items of the longest common subsequence of the old list
     * and the new one stay, an item removed and one added at the same place are a {@code replace-value} of the item's span,
     * removed items are written off by {@link #removeItems} and new ones by {@link #addItems}, so that every byte of an item
     * the set keeps, and between two items it keeps, stays.
     */
    private void writeItems(Plan plan, SlotChange change, GrammarValues.Items items) {
        List<String> wanted = wanted(change);
        List<String> held = items.items().stream().map(GrammarValues.Item::value).toList();
        List<int[]> anchors = new ArrayList<>(commonSubsequence(held, wanted));
        anchors.add(new int[] {held.size(), wanted.size()});
        boolean[] survives = new boolean[held.size()];
        List<String> added = new ArrayList<>();
        int i = 0;
        int j = 0;
        for (int[] anchor : anchors) {
            int paired = Math.min(anchor[0] - i, anchor[1] - j);
            for (int k = 0; k < paired; k++) {
                survives[i + k] = true;
                plan.add(SpliceOperation.REPLACE_VALUE, items.items().get(i + k).span(), escaped(change.binding(), wanted.get(j + k)));
            }
            added.addAll(wanted.subList(j + paired, anchor[1]));
            if (anchor[0] < held.size()) {
                survives[anchor[0]] = true;
            }
            i = anchor[0] + 1;
            j = anchor[1] + 1;
        }
        removeItems(plan, items, survives);
        if (!added.isEmpty()) {
            addItems(plan, change, items, survives, added);
        }
    }

    /**
     * The removed items, node by node (FBL 0.13 §6.3): a run after an item the set keeps goes from the end of that item to the
     * end of the run, a run at the start of a node to the start of the item kept after it, and a node whose every item goes is
     * removed with the whitespace before it, as a node of a {@code many} slot without {@code split} is.
     */
    private void removeItems(Plan plan, GrammarValues.Items items, boolean[] survives) {
        for (GrammarValues.Value value : items.values()) {
            GrammarNode node = value.node();
            List<Integer> places = new ArrayList<>();
            for (int place = 0; place < survives.length; place++) {
                if (items.items().get(place).node() == node) {
                    places.add(place);
                }
            }
            if (places.isEmpty()) {
                continue;
            }
            if (places.stream().noneMatch(place -> survives[place])) {
                plan.add(SpliceOperation.REMOVE_KEY, spaceBefore(node.own().start()), node.own().end(), "");
                continue;
            }
            for (int at = 0; at < places.size(); at++) {
                if (survives[places.get(at)]) {
                    continue;
                }
                int last = at;
                while (last + 1 < places.size() && !survives[places.get(last + 1)]) {
                    last++;
                }
                Span first = items.items().get(places.get(at)).span();
                int end = items.items().get(places.get(last)).span().end();
                if (at > 0) {
                    plan.add(SpliceOperation.REMOVE_KEY, items.items().get(places.get(at - 1)).span().end(), end, "");
                } else {
                    plan.add(SpliceOperation.REMOVE_KEY, first.start(), items.items().get(places.get(last + 1)).span().start(), "");
                }
                at = last;
            }
        }
    }

    /**
     * The new items (FBL 0.13 §6.3): with {@code split}, an {@code insert-key} of the separator and the values right after the
     * last item the set keeps, or, where no node holds an item, a {@code replace-value} of the last node's value; without it,
     * each new node written by the slot's {@code create} right after the last node the set keeps (FBL 0.12 §4.9).
     */
    private void addItems(Plan plan, SlotChange change, GrammarValues.Items items, boolean[] survives, List<String> added) {
        GrammarValues.Item last = null;
        for (int place = 0; place < survives.length; place++) {
            if (survives[place]) {
                last = items.items().get(place);
            }
        }
        String separator = separator(change.binding());
        String joined = added.stream().map(value -> escaped(change.binding(), value)).collect(Collectors.joining(separator));
        GrammarValues.Value lastValue = items.values().get(items.values().size() - 1);
        if (splitOf(change.binding()) != null) {
            if (last != null) {
                plan.add(SpliceOperation.INSERT_KEY, last.span().end(), last.span().end(), separator + joined);
            } else {
                plan.add(SpliceOperation.REPLACE_VALUE, lastValue.span(), joined);
            }
            return;
        }
        CreateChild create = change.binding().create();
        if (create == null) {
            Plan.refuse("The binding gives no form to write a new " + change.attribute() + " in.");
            return;
        }
        int offset = (last != null ? last.node() : lastValue.node()).own().end();
        StringBuilder text = new StringBuilder();
        for (String value : added) {
            text.append(NewText.fill(create.emit(), name -> name.equals("value") ? escaped(change.binding(), value) : null));
        }
        plan.add(SpliceOperation.INSERT_KEY, offset, offset, text.toString());
    }

    /**
     * A set of a list of structured values (FBL 0.12 §6.3): the values of the longest common subsequence of the old list and
     * the new one stay; a value removed and one added at the same place are a {@code replace-value} of each item attribute
     * whose value differs, and nothing else of the item; a removed value is a {@code remove-key} of its span and one separator,
     * the one before it or, at the start, the one after it; new values are one {@code insert-key}, right after the last value
     * the set keeps, of the separator and each value written by the slot's {@code create.emit}.
     */
    private static void writeRecords(Plan plan, SlotChange change, GrammarValues.Records records) {
        List<?> wanted = change.value() instanceof List<?> list ? list : List.of();
        Map<String, Slot> items = itemsOf(change.binding());
        List<String> held = heldKeys(items, records.records());
        List<String> keys = wantedKeys(items, wanted);
        List<int[]> anchors = new ArrayList<>(commonSubsequence(held, keys));
        anchors.add(new int[] {held.size(), keys.size()});
        boolean[] survives = new boolean[held.size()];
        List<Object> added = new ArrayList<>();
        int i = 0;
        int j = 0;
        for (int[] anchor : anchors) {
            int paired = Math.min(anchor[0] - i, anchor[1] - j);
            for (int k = 0; k < paired; k++) {
                survives[i + k] = true;
                writeRecord(plan, change, records.records().get(i + k), wanted.get(j + k));
            }
            added.addAll(wanted.subList(j + paired, anchor[1]));
            if (anchor[0] < held.size()) {
                survives[anchor[0]] = true;
            }
            i = anchor[0] + 1;
            j = anchor[1] + 1;
        }
        removeRecords(plan, records, survives);
        if (added.isEmpty()) {
            return;
        }
        if (change.binding().create() == null) {
            Plan.refuse("The binding gives no form to write a new item of " + change.attribute() + " in.");
        }
        GrammarValues.Record last = records.records().get(records.records().size() - 1);
        for (int place = survives.length - 1; place >= 0; place--) {
            if (survives[place]) {
                last = records.records().get(place);
                break;
            }
        }
        String separator = separator(change.binding());
        int end = last.node().own().end();
        plan.add(SpliceOperation.INSERT_KEY, end, end,
                separator + added.stream().map(record -> recordText(change.binding(), record)).collect(Collectors.joining(separator)));
    }

    /** A structured value set in place of another: a {@code replace-value} of each item attribute whose value differs, refused for one the node does not hold. */
    private static void writeRecord(Plan plan, SlotChange change, GrammarValues.Record record, Object wanted) {
        for (Map.Entry<String, Slot> item : itemsOf(change.binding()).entrySet()) {
            String value = NewText.plain(itemValue(wanted, item.getKey()), null);
            SlotRead read = record.values().get(item.getKey());
            if (read != null && read.value() instanceof String text && comparable(text).equals(comparable(value))) {
                continue;
            }
            if (read == null || read.span() == null) {
                Plan.refuse("An item of " + change.attribute() + " has no " + item.getKey() + " in this file to set.");
            } else {
                plan.add(SpliceOperation.REPLACE_VALUE, read.span(), escaped(item.getValue(), value));
            }
        }
    }

    /**
     * The removed structured values: a run after a value the set keeps goes from the end of that value to the end of the run,
     * a run at the start to the start of the value kept after it, and a list whose every value goes from the start of the
     * first to the end of the last.
     */
    private static void removeRecords(Plan plan, GrammarValues.Records records, boolean[] survives) {
        List<Span> spans = records.records().stream().map(record -> record.node().own()).toList();
        for (int at = 0; at < spans.size(); at++) {
            if (survives[at]) {
                continue;
            }
            int last = at;
            while (last + 1 < spans.size() && !survives[last + 1]) {
                last++;
            }
            if (at > 0) {
                plan.add(SpliceOperation.REMOVE_KEY, spans.get(at - 1).end(), spans.get(last).end(), "");
            } else {
                plan.add(SpliceOperation.REMOVE_KEY, spans.get(at).start(), last + 1 < spans.size() ? spans.get(last + 1).start() : spans.get(last).end(), "");
            }
            at = last;
        }
    }

    /** The start of the spaces and tabs that stand right before {@code offset}. */
    private int spaceBefore(int offset) {
        byte[] bytes = text().bytes();
        while (offset > text().bomLength() && (bytes[offset - 1] == ' ' || bytes[offset - 1] == '\t')) {
            offset--;
        }
        return offset;
    }

    /**
     * The read-again check (FBL 0.9 §4.9, research R12): the body with {@code planned} applied reads with no more text that
     * does not parse, holds as many entries of the rule, and the entry at the changed one's place reads every changed value as
     * it was written.
     */
    private boolean readsBack(List<Splice> planned, ReadElement element, List<SlotChange> changes) {
        List<Entry> before = candidates(element.rule()).stream().map(Candidate::entry).toList();
        int place = before.indexOf(element.entry());
        if (place < 0) {
            return false;
        }
        GrammarFamily after = readAgain(planned);
        if (after == null) {
            return false;
        }
        List<Candidate> again = after.candidates(element.rule());
        if (again.size() != before.size()) {
            return false;
        }
        for (SlotChange change : changes) {
            if (!readsAgain(after, again.get(place), change)) {
                return false;
            }
        }
        return true;
    }

    /** Whether {@code after} reads the changed value as it was written: a list holding the new items, in any order, a removed part as absent, and any other value as written. */
    private boolean readsAgain(GrammarFamily after, Candidate candidate, SlotChange change) {
        Object node = change.read().node();
        if (node instanceof GrammarValues.Flag) {
            return after.read(candidate, change.binding()).present() == Boolean.TRUE.equals(change.value());
        }
        if (change.isEmpty() && "remove".equals(change.binding().empty()) && node instanceof GrammarNode) {
            return !after.read(candidate, change.binding()).present();
        }
        if (node instanceof GrammarValues.Records) {
            return readsRecordsAgain(after, candidate, change);
        }
        if (!(node instanceof GrammarValues.Items)) {
            SlotRead read = after.read(candidate, change.binding());
            GrammarSlot g = g(change.binding());
            if (g != null && g.expand() != null) {
                // A term reads back as the IRI it stands for there (FBL 0.15 §6.3).
                return read.present() && NewText.plain(change.value(), change.binding()).equals(read.value());
            }
            return read.present() && format(change.read(), change.binding(), change.value()).equals(read.wire());
        }
        List<String> items = new ArrayList<>();
        if (after.readMany(candidate, change.binding()).value() instanceof List<?> list) {
            for (Object value : list) {
                items.add(NewText.plain(value, null));
            }
        }
        List<String> wanted = new ArrayList<>(wanted(change));
        items.sort(Comparator.naturalOrder());
        wanted.sort(Comparator.naturalOrder());
        return items.equals(wanted);
    }

    /** Whether {@code after} reads the structured values that were set, in any order, each value compared as {@link #comparable} does. */
    private static boolean readsRecordsAgain(GrammarFamily after, Candidate candidate, SlotChange change) {
        List<GrammarValues.Record> read = after.read(candidate, change.binding()).node() instanceof GrammarValues.Records records ? records.records() : List.of();
        Map<String, Slot> items = itemsOf(change.binding());
        List<String> again = new ArrayList<>(heldKeys(items, read));
        List<String> wanted = new ArrayList<>(wantedKeys(items, change.value() instanceof List<?> list ? list : List.of()));
        again.sort(Comparator.naturalOrder());
        wanted.sort(Comparator.naturalOrder());
        return again.equals(wanted);
    }

    /**
     * A new entry (FBL 0.9 §6.3): its rule's {@code emit}, each line feed written as the body's line ending and the new entry's
     * indentation, placed by {@code insert.place} in the container {@code insert.container} selects, the root when it is
     * absent, and read again before it is planned: the body then holds one more entry of the rule, with the add's values.
     */
    @Override
    public void insert(Plan plan, InsertRequest request) {
        Rule rule = request.rule();
        if (rule.insert() == null || rule.insert().emit() == null || root == null) {
            Plan.refuse("The binding gives no form to write a new " + rule.type() + " in.");
            return;
        }
        InsertSettings.Continues continues = rule.insert().continues();
        GrammarNode statement = continues == null ? null : continuedStatement(continues, request);
        if (statement != null) {
            continueStatement(plan, request, continues, statement);
            return;
        }
        String emit = rule.insert().emit();
        String text = NewText.render(emit, name -> placeholder(request, name, emit));
        if ("last-child".equals(rule.insert().place())) {
            insertChild(plan, request, text);
            return;
        }
        GrammarNode container = container(rule);
        if (unclosed.contains(container)) {
            Plan.refuse("The block is not closed, so nothing can be added to it.");
            return;
        }
        Placed placed = place(plan, request, container, text);
        int count = candidates(rule).size();
        Splice splice = new Splice(SpliceOperation.INSERT_ENTRY, placed.offset(), placed.offset(), placed.text());
        GrammarFamily after = readAgain(List.of(splice));
        if (after == null || !holdsTheNewEntry(after, request, emit, count, new Span(placed.offset(), placed.offset() + Utf8.length(placed.text())))) {
            Plan.refuse("The new " + rule.type() + " would not read back from the text.");
            return;
        }
        plan.add(SpliceOperation.INSERT_ENTRY, placed.offset(), placed.offset(), placed.text());
    }

    private record Placed(int offset, String text) {
    }

    /**
     * The last statement of {@code continues.at}, in document order, whose slots of {@code same} read what the add gives
     * their attributes (FBL 0.16 §6.3); null when there is none, or the add gives one of them no value.
     */
    private GrammarNode continuedStatement(InsertSettings.Continues continues, InsertRequest request) {
        if (root == null) {
            return null;
        }
        Map<Slot, String> wanted = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, Slot> same : continues.same().entrySet()) {
            Object value = request.values().get(same.getKey());
            if (value == null) {
                return null;
            }
            AttributeBinding binding = request.rule().attribute(same.getKey());
            String wire = binding == null ? null : NewText.wire(binding, value, null);
            wanted.put(same.getValue(), wire != null ? wire : NewText.plain(value, binding));
        }
        GrammarNode found = null;
        for (GrammarNode statement : match(root, continues.at(), false)) {
            Candidate candidate = new Candidate(null, null, statement, Map.of());
            boolean holds = true;
            for (Map.Entry<Slot, String> same : wanted.entrySet()) {
                SlotRead read = read(candidate, same.getKey());
                if (!read.present() || !same.getValue().equals(read.value())) {
                    holds = false;
                    break;
                }
            }
            if (holds && (found == null || statement.own().end() >= found.own().end())) {
                found = statement;
            }
        }
        return found;
    }

    /**
     * A new part of {@code statement} (FBL 0.16 §6.3): the statement's last token replaced by {@code continues.separator},
     * and {@code continues.emit} on a line of its own after that token's line, indented as the statement's second line, or,
     * on one line, as its first and {@code text.indent} spaces; read again before it is planned.
     */
    private void continueStatement(Plan plan, InsertRequest request, InsertSettings.Continues continues, GrammarNode statement) {
        Rule rule = request.rule();
        String emit = continues.emit();
        String text = NewText.render(emit, name -> placeholder(request, name, emit));
        Span last = null;
        for (Span token : tokens) {
            if (token.end() == statement.own().end()) {
                last = token;
            }
        }
        if (last == null) {
            Plan.refuse("The new " + rule.type() + " would not read back from the text.");
            return;
        }
        int firstLine = text().lineIndexAt(statement.own().start());
        int lastLine = text().lineIndexAt(last.start());
        String indent = lastLine > firstLine ? leadingWhitespace(firstLine + 1) : leadingWhitespace(firstLine) + indentation(step());
        TextLine line = text().lines().get(lastLine);
        String newline = newlineAt(line.end());
        String written = indented(text, indent, newline);
        String inserted = line.end() == text().length() && !endsWithLineEnding() ? newline + indent + written : indent + written + newline;
        List<Splice> splices = List.of(new Splice(SpliceOperation.REPLACE_SEPARATOR, last.start(), last.end(), continues.separator()),
                new Splice(SpliceOperation.INSERT_ENTRY, line.end(), line.end(), inserted));
        int start = line.end() + Utf8.length(continues.separator()) - (last.end() - last.start());
        int count = candidates(rule).size();
        GrammarFamily after = readAgain(splices);
        if (after == null || !holdsTheNewEntry(after, request, emit, count, new Span(start, start + Utf8.length(inserted)))) {
            Plan.refuse("The new " + rule.type() + " would not read back from the text.");
            return;
        }
        for (Splice splice : splices) {
            plan.add(splice.operation(), splice.start(), splice.end(), splice.text());
        }
    }

    /** The white space a line starts with. */
    private String leadingWhitespace(int line) {
        TextLine at = text().lines().get(line);
        int start = Math.max(at.start(), text().bomLength());
        int end = start;
        byte[] bytes = text().bytes();
        while (end < at.contentEnd() && (bytes[end] == ' ' || bytes[end] == '\t')) {
            end++;
        }
        return text().text(start, end);
    }

    /**
     * A new entry as the last child of the add's parent (FBL 0.11 §4.9, <i>A block written around a first child</i>): after
     * the last entry of its block, before the closing line; into a parent without a block, its rule's {@code opens} written
     * right after the parent's last token, then the child one indentation step deeper, then the closing line indented like
     * the parent, as {@code open-block}, {@code insert-entry} and {@code open-block}. Read again before it is planned.
     */
    private void insertChild(Plan plan, InsertRequest request, String text) {
        Rule rule = request.rule();
        if (request.parent() == null || !(request.parent().entry() instanceof GrammarNode parent)) {
            Plan.refuse("A new " + rule.type() + " is added inside the element that holds it.");
            return;
        }
        if (unclosed.contains(parent)) {
            Plan.refuse("The block is not closed, so nothing can be added to it.");
            return;
        }
        List<Splice> splices = new ArrayList<>();
        Rule.Opens opens = request.parent().rule().opensWith() != null ? request.parent().rule().opensWith() : new Rule.Opens(" {", "}");
        Span written;
        Span open = blockOpen(parent, opens);
        if (open == null) {
            String indent = indentationOf(parent.own().start());
            String child = indent + indentation(step());
            String newline = newlineAt(parent.own().end());
            TextLine lineEnd = text().lines().get(text().lineIndexAt(Math.max(parent.own().start(), parent.own().end() - 1)));
            String opening = opens.open().replace("\n", newline + indent);
            splices.add(new Splice(SpliceOperation.OPEN_BLOCK, parent.own().end(), parent.own().end(), opening));
            String line = child + indented(text, child, newline);
            if (lineEnd.ending().isEmpty()) {
                splices.add(new Splice(SpliceOperation.INSERT_ENTRY, lineEnd.end(), lineEnd.end(), newline + line));
                splices.add(new Splice(SpliceOperation.OPEN_BLOCK, lineEnd.end(), lineEnd.end(), newline + indent + opens.close()));
            } else {
                splices.add(new Splice(SpliceOperation.INSERT_ENTRY, lineEnd.end(), lineEnd.end(), line + newline));
                splices.add(new Splice(SpliceOperation.OPEN_BLOCK, lineEnd.end(), lineEnd.end(), indent + opens.close() + newline));
            }
            int shift = Utf8.length(opening);
            written = new Span(lineEnd.end() + shift, lineEnd.end() + shift + Utf8.length(splices.get(1).text()));
        } else {
            GrammarNode last = null;
            for (GrammarNode child : parent.nodes()) {
                if (!child.isToken() && child.hasSpan() && child.lineSpan() != null && child.own().start() > open.end()) {
                    last = child;
                }
            }
            Placed placed = last != null ? after(last, text) : afterOpen(parent, open, text);
            splices.add(new Splice(SpliceOperation.INSERT_ENTRY, placed.offset(), placed.offset(), placed.text()));
            written = new Span(placed.offset(), placed.offset() + Utf8.length(placed.text()));
        }
        int count = candidates(rule).size();
        GrammarFamily after = readAgain(splices);
        if (after == null || !holdsTheNewEntry(after, request, rule.insert().emit(), count, written)) {
            Plan.refuse("The new " + rule.type() + " would not read back from the text.");
            return;
        }
        for (Splice splice : splices) {
            plan.add(splice.operation(), splice.start(), splice.end(), splice.text());
        }
    }

    /**
     * The span of the token that opens {@code node}'s block, when the node ends in its {@code close}; null for a node without
     * a block. The token is the {@code open} with any white space around it, line ends included, since a grammar may read a
     * brace on the line below its statement as one token with the line end before it.
     */
    private Span blockOpen(GrammarNode node, Rule.Opens opens) {
        String open = opens.open().strip();
        String close = opens.close().strip();
        if (!node.hasSpan() || !textOf(node).endsWith(close)) {
            return null;
        }
        for (Span token : tokens) {
            if (token.start() < node.own().start()) {
                continue;
            }
            if (token.start() >= node.own().end()) {
                break;
            }
            if (text().text(token).strip().equals(open) && !insideChild(node, token.start())) {
                return token;
            }
        }
        return null;
    }

    /** Whether {@code offset} lies inside a node that {@code node} holds rather than in its own tokens. */
    private static boolean insideChild(GrammarNode node, int offset) {
        for (GrammarNode child : node.nodes()) {
            if (!child.isToken() && child.hasSpan() && child.own().start() <= offset && offset < child.own().end()) {
                return true;
            }
        }
        return false;
    }

    /** A new entry as the first of an empty block: on the line after the one its {@code open} ends, one indentation step deeper than the block's entry. */
    private Placed afterOpen(GrammarNode parent, Span open, String text) {
        TextLine line = text().lines().get(text().lineIndexAt(open.end()));
        String indent = indentationOf(parent.own().start()) + indentation(step());
        String newline = newlineAt(line.end());
        return line.ending().isEmpty() ? new Placed(line.end(), newline + indent + indented(text, indent, newline))
                : new Placed(line.end(), indent + indented(text, indent, newline) + newline);
    }

    /** A removed entry: a {@code remove-entry} of its line span, its leading comments included, or of its own span when it does not start and end its lines. */
    @Override
    public void remove(Plan plan, ReadElement element, Set<ReadElement> removed) {
        RemoveSettings settings = element.rule().remove();
        if (settings == null || settings.parts().isEmpty()) {
            plan.add(SpliceOperation.REMOVE_ENTRY, element.entry().removalSpan(), "");
            return;
        }
        GrammarNode entry = (GrammarNode) element.entry();
        Span span = null;
        for (RemoveSettings.Part part : settings.parts()) {
            GrammarNode item = reach(entry, part.item());
            if (item == null || !(item.parent() instanceof GrammarNode list)) {
                continue;
            }
            boolean shared = list.nodes().stream().anyMatch(other -> other != item && java.util.Objects.equals(other.name(), item.name()));
            if (shared) {
                span = partRemoval(item.own(), part.separator());
                break;
            }
        }
        if (span == null) {
            GrammarNode whole = settings.whole() == null ? null : reach(entry, settings.whole());
            span = wholeRemoval((whole != null ? whole : entry).own());
        }
        if (readAgain(List.of(new Splice(SpliceOperation.REMOVE_ENTRY, span.start(), span.end(), ""))) == null) {
            Plan.refuse("The " + element.rule().type() + " would not read back from the text.");
            return;
        }
        plan.add(SpliceOperation.REMOVE_ENTRY, span, "");
    }

    /** The first node, in document order, the relative selector {@code selector} reaches from {@code entry}; null when none. */
    private GrammarNode reach(GrammarNode entry, String selector) {
        List<GrammarNode> found = match(entry, selector, true);
        return found.isEmpty() ? null : found.get(0);
    }

    /**
     * What a part of a list takes with it (FBL 0.16 §6.3): one separator, the white space that binds it, and the lines
     * nothing but white space would be left of.
     */
    private Span partRemoval(Span part, String separator) {
        byte[] bytes = text().bytes();
        Span before = null;
        for (Span token : tokens) {
            if (token.end() <= part.start()) {
                before = token;
            }
        }
        int start = part.start();
        int end = part.end();
        if (before != null && text().text(before).equals(separator) && text().text(before.end(), part.start()).isBlank()) {
            start = before.start();
        } else {
            int at = part.end();
            while (at < text().length() && (bytes[at] == ' ' || bytes[at] == '\t')) {
                at++;
            }
            int length = Utf8.length(separator);
            if (at + length <= text().length() && text().text(at, at + length).equals(separator)) {
                int past = at + length;
                while (past < text().length() && (bytes[past] == ' ' || bytes[past] == '\t')) {
                    past++;
                }
                end = past;
            }
        }
        int first = text().lineIndexAt(start);
        int last = text().lineIndexAt(Math.max(start, end - 1));
        String prefix = text().text(text().lines().get(first).start(), start);
        String suffix = end <= text().lines().get(last).contentEnd() ? text().text(end, text().lines().get(last).contentEnd()) : "";
        if (!prefix.isBlank() && endsWithWhitespace(prefix) && !suffix.isEmpty() && Character.isWhitespace(suffix.charAt(0))) {
            start -= Utf8.length(prefix) - Utf8.length(prefix.stripTrailing());
        }
        if (prefix.isBlank() && suffix.isBlank()) {
            return linesRemoval(first, last);
        }
        return new Span(start, end);
    }

    private static boolean endsWithWhitespace(String text) {
        return !text.isEmpty() && Character.isWhitespace(text.charAt(text.length() - 1));
    }

    /**
     * A statement that goes whole (FBL 0.16 §6.3): the lines it stands on, with the comment that follows it there and no
     * comment above it, or its own span when something else stands on those lines.
     */
    private Span wholeRemoval(Span own) {
        if (!onlyTriviaBefore(own.start())) {
            return own;
        }
        Integer last = lastTriviaLine(own.end());
        return last == null ? own : linesRemoval(text().lineIndexAt(own.start()), last);
    }

    /** Whole lines with their endings: a last line without one takes the ending before it, so that the body still ends without one. */
    private Span linesRemoval(int first, int last) {
        int end = text().lines().get(last).end();
        boolean unterminated = end == text().length() && !endsWithLineEnding();
        if (unterminated && first > 0) {
            return new Span(text().lines().get(first - 1).contentEnd(), end);
        }
        return new Span(text().lines().get(first).start(), end);
    }

    /** Whether only white space and comments stand before {@code offset} on its line. */
    private boolean onlyTriviaBefore(int offset) {
        TextLine line = text().lines().get(text().lineIndexAt(offset));
        byte[] bytes = text().bytes();
        int i = Math.max(line.start(), text().bomLength());
        while (i < offset) {
            Integer end = commentEnds.get(i);
            if (end != null) {
                i = end;
                continue;
            }
            if (bytes[i] != ' ' && bytes[i] != '\t') {
                return false;
            }
            i++;
        }
        return true;
    }

    /** The index of the line that ends the trivia at {@code offset}, a comment that runs over lines included; null when something else follows on the line. */
    private Integer lastTriviaLine(int offset) {
        byte[] bytes = text().bytes();
        int i = offset;
        while (true) {
            TextLine line = text().lines().get(text().lineIndexAt(i));
            if (i >= line.contentEnd()) {
                return text().lineIndexAt(i);
            }
            Integer end = commentEnds.get(i);
            if (end != null) {
                i = end;
                if (i >= text().length()) {
                    return text().lineIndexAt(Math.max(i - 1, 0));
                }
                continue;
            }
            if (bytes[i] != ' ' && bytes[i] != '\t') {
                return null;
            }
            i++;
        }
    }

    private GrammarNode container(Rule rule) {
        String selector = rule.insert().container();
        if (selector == null) {
            return root;
        }
        List<GrammarNode> found = match(root, selector, false);
        if (found.isEmpty()) {
            Plan.refuse("The file has no " + selector + " to add the " + rule.type() + " to.");
        }
        return found.get(0);
    }

    /**
     * A value as an {@code emit} writes it at {@code {name}}: as its slot writes it, between two of the slot's {@code requote}
     * unless the emit already stands it between two of them (FBL 0.15 §6.3).
     */
    private String placeholder(InsertRequest request, String name, String emit) {
        return switch (name) {
            case "id" -> request.id();
            case "source" -> request.sourceKey();
            case "target" -> request.targetKey();
            default -> {
                Object value = request.values().get(name);
                if (value == null) {
                    yield null;
                }
                AttributeBinding binding = request.rule().attribute(name);
                String text = format(SlotRead.ABSENT, binding, value);
                SlotEscape escape = escapeOf(binding);
                if (escape != null && escape.requote() != null && !(value instanceof List<?>)) {
                    String quote = String.valueOf(escape.requote());
                    yield emit.contains(quote + "{" + name + "}" + quote) ? text : quote + text + quote;
                }
                yield text;
            }
        };
    }

    /** Where a new entry goes, and the text written there (FBL 0.9 §6.3, <i>Where it goes</i>). */
    private Placed place(Plan plan, InsertRequest request, GrammarNode container, String text) {
        List<GrammarNode> children = new ArrayList<>();
        for (GrammarNode child : container.nodes()) {
            if (child.hasSpan() && child.own().end() > child.own().start()) {
                children.add(child);
            }
        }
        GrammarNode ofRule = null;
        for (ReadElement element : plan.reading().elements()) {
            if (element.rule() == request.rule() && within(element.entry(), container)) {
                ofRule = (GrammarNode) element.entry();
            }
        }
        if (request.after() != null && request.after().entry() instanceof GrammarNode anchor) {
            return after(anchor, text);
        }
        String place = request.rule().insert().place();
        GrammarNode lastChild = children.isEmpty() ? null : children.get(children.size() - 1);
        GrammarNode followed = switch (place == null ? "" : place) {
            case "after-last", "next-sibling" -> ofRule != null ? ofRule : lastChild;
            case "end" -> lastChild;
            case "start", "end-of-document" -> null;
            default -> {
                Plan.refuse("A " + familyName() + " body cannot place a new entry '" + place + "'.");
                yield null;
            }
        };
        if (followed != null) {
            return after(followed, text);
        }
        if ("start".equals(place) && !children.isEmpty()) {
            return before(children.get(0), text);
        }
        return atEndOfBody(text);
    }

    private static boolean within(Entry entry, GrammarNode container) {
        for (Entry at = entry.parent(); at != null; at = at.parent()) {
            if (at == container) {
                return true;
            }
        }
        return false;
    }

    /**
     * A new entry after {@code entry}: after its line span, on a line of its own with its indentation and a line ending; when
     * it does not end its line, right after its own span, after a line ending and the indentation of the line it ends on.
     */
    private Placed after(GrammarNode entry, String text) {
        Span line = entry.lineSpan();
        if (line != null) {
            String indent = indentationOf(entry.own().start());
            String newline = newlineAt(line.end());
            String lines = indented(text, indent, newline);
            return line.end() == text().length() && !endsWithLineEnding() ? new Placed(line.end(), newline + indent + lines)
                    : new Placed(line.end(), indent + lines + newline);
        }
        String lineIndent = indentationOf(text().lines().get(text().lineIndexAt(Math.max(entry.own().start(), entry.own().end() - 1))).contentEnd());
        String ending = newlineAt(entry.own().end());
        return new Placed(entry.own().end(), ending + lineIndent + indented(text, lineIndent, ending));
    }

    /** A new entry before {@code entry}: at the start of its line span, with its indentation, followed by a line ending. */
    private Placed before(GrammarNode entry, String text) {
        String indent = indentationOf(entry.own().start());
        int start = entry.lineSpan() != null ? entry.lineSpan().start() : entry.own().start();
        String newline = newlineAt(start);
        return new Placed(start, indent + indented(text, indent, newline) + newline);
    }

    /** A new entry after the last byte of the body: on a line of its own when the body is empty or ends a line, else after a line ending. */
    private Placed atEndOfBody(String text) {
        int end = text().length();
        String newline = newlineAt(end);
        if (text.startsWith("\n") && lastLineIsBlank()) {
            // FBL 0.16 §6.3: an emit's opening line feed is a blank line, left out where it would be a second.
            text = text.substring(1);
        }
        String line = indented(text, "", newline);
        return end == text().bomLength() || endsWithLineEnding() ? new Placed(end, line + newline) : new Placed(end, newline + line);
    }

    /** Whether the body is empty, or ends a line that holds nothing but white space. */
    private boolean lastLineIsBlank() {
        int end = text().length();
        if (end == text().bomLength()) {
            return true;
        }
        if (!endsWithLineEnding()) {
            return false;
        }
        String body = text().text(text().bomLength(), end - 1);
        int lineStart = body.lastIndexOf('\n') + 1;
        return body.substring(lineStart).isBlank();
    }

    private boolean endsWithLineEnding() {
        return text().length() > text().bomLength() && text().bytes()[text().length() - 1] == '\n';
    }

    /** The whitespace that starts the line {@code offset} stands on, up to it. */
    private String indentationOf(int offset) {
        TextLine line = text().lines().get(text().lineIndexAt(offset));
        int start = Math.max(line.start(), text().bomLength());
        int end = start;
        byte[] bytes = text().bytes();
        while (end < offset && (bytes[end] == ' ' || bytes[end] == '\t')) {
            end++;
        }
        return text().text(start, end);
    }

    /** {@code text} with each line feed written as {@code newline} and {@code indent}. */
    private static String indented(String text, String indent, String newline) {
        return text.replace("\n", newline + indent);
    }

    /** Whether {@code after} holds one more entry of the rule than now, one of them in {@code written}, reading every value the add placed in it. */
    private static boolean holdsTheNewEntry(GrammarFamily after, InsertRequest request, String emit, int count, Span written) {
        Rule rule = request.rule();
        List<Candidate> candidates = after.candidates(rule);
        if (candidates.size() != count + 1) {
            return false;
        }
        Set<String> placed = new LinkedHashSet<>();
        for (EmitPart part : NewText.parts(emit)) {
            if (part.placeholder() != null) {
                placed.add(part.placeholder());
            }
        }
        for (Candidate candidate : candidates) {
            int start = candidate.entry().own().start();
            if (start < written.start() || start >= written.end()) {
                continue;
            }
            if (placed.contains("id") && request.id() != null && rule.id() != null && rule.id().from() != null
                    && !request.id().equals(after.read(candidate, rule.id().from()).wire())) {
                continue;
            }
            boolean all = true;
            for (Map.Entry<String, Object> pair : request.values().entrySet()) {
                if (!placed.contains(pair.getKey()) || pair.getValue() == null || pair.getValue() instanceof List<?>) {
                    continue;
                }
                AttributeBinding binding = rule.attribute(pair.getKey());
                if (binding == null || binding.node() == null) {
                    continue;
                }
                SlotRead read = after.read(candidate, binding);
                boolean expands = binding.grammar() != null && binding.grammar().expand() != null;
                if (expands ? !NewText.plain(pair.getValue(), binding).equals(read.value())
                        : !after.format(SlotRead.ABSENT, binding, pair.getValue()).equals(read.wire())) {
                    all = false;
                    break;
                }
            }
            if (all) {
                return true;
            }
        }
        return false;
    }

    /** The family's reading of the body with {@code splices} applied, when it reads and no more of it is skipped than now. */
    private GrammarFamily readAgain(List<Splice> splices) {
        List<Splice> ordered = new ArrayList<>(splices);
        // The sort is stable: splices at one offset keep the order they were planned in.
        ordered.sort(Comparator.comparingInt(Splice::start));
        GrammarFamily after = new GrammarFamily(new BodyText(Edit.apply(text().bytes(), ordered)), binding(), options());
        after.parse();
        return after.unreadable() == null && after.skipped <= skipped ? after : null;
    }
}
