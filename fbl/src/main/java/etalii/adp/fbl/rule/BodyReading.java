package etalii.adp.fbl.rule;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import etalii.adp.fbl.FblElement;
import etalii.adp.fbl.FblModel;
import etalii.adp.fbl.FblOptions;
import etalii.adp.fbl.FblView;
import etalii.adp.fbl.Finding;
import etalii.adp.fbl.FindingCodes;
import etalii.adp.fbl.FindingSeverity;
import etalii.adp.fbl.IdRequest;
import etalii.adp.fbl.SourceLocation;
import etalii.adp.fbl.document.AttributeBinding;
import etalii.adp.fbl.document.BlockRule;
import etalii.adp.fbl.document.Family;
import etalii.adp.fbl.document.IdBinding;
import etalii.adp.fbl.document.FblBinding;
import etalii.adp.fbl.document.HeaderSettings;
import etalii.adp.fbl.document.ParentBinding;
import etalii.adp.fbl.document.ReferenceBinding;
import etalii.adp.fbl.document.Rule;
import etalii.adp.fbl.document.Slot;
import etalii.adp.fbl.expression.CelCompiler;
import etalii.adp.fbl.expression.CelContext;
import etalii.adp.fbl.expression.CelError;
import etalii.adp.fbl.expression.CelException;
import etalii.adp.fbl.expression.CelMap;
import etalii.adp.fbl.expression.CelProgram;
import etalii.adp.fbl.family.bullets.BulletsFamily;
import etalii.adp.fbl.family.grammar.GrammarFamily;
import etalii.adp.fbl.family.json.JsonFamily;
import etalii.adp.fbl.family.json.JsonValue;
import etalii.adp.fbl.family.lines.LinesFamily;
import etalii.adp.fbl.family.xml.XmlFamily;
import etalii.adp.fbl.family.yaml.YamlFamily;
import etalii.adp.fbl.plan.NewText;
import etalii.adp.fbl.text.BodyText;
import etalii.adp.fbl.text.Span;

/**
 * A body read through a binding (FBL §5): the family's lossless reading, which rule claimed which
 * entry, the elements and relations with where each value lives, and the findings. Reading is a
 * pure function of the bytes, the binding and the options, and never throws on content (FBL §7.4).
 */
public final class BodyReading {

    private final Map<Entry, String> claims = new HashMap<>();
    private final Map<Entry, ReadElement> byEntry = new HashMap<>();
    private final Map<String, CelProgram> programs = new HashMap<>();
    private final List<Finding> findings = new ArrayList<>();
    private final BodyText text;
    private final FblBinding binding;
    private final FblOptions options;
    private final FamilyReader family;
    private final List<ReadElement> elements = new ArrayList<>();
    private final List<FblView> views = new ArrayList<>();
    // The entry of the view the reading shows (FBL 0.11 §4.9), and its name; null when it shows none.
    private Entry selectedView;
    private String selectedViewName;
    private final List<String> resources = new ArrayList<>();
    private Unreadable unreadable;

    /**
     * The registration's {@code resource} header selects one value of the binding's resource capture;
     * without it, the first value in document order (FBL §8.2).
     */
    private String resource;

    private BodyReading(BodyText text, FblBinding binding, FblOptions options, FamilyReader family) {
        this.text = text;
        this.binding = binding;
        this.options = options;
        this.family = family;
    }

    /**
     * What evaluating a CEL expression gave.
     *
     * @param value the value, or null: also null when the evaluation failed
     * @param problem why the expression could not be compiled or evaluated, or null
     */
    public record Evaluation(Object value, String problem) {
    }

    /** A compiled expression, or null with the reason it does not compile. */
    private record Compiled(CelProgram program, String problem) {
    }

    public BodyText text() {
        return text;
    }

    public FblBinding binding() {
        return binding;
    }

    public FblOptions options() {
        return options;
    }

    public FamilyReader family() {
        return family;
    }

    /** Elements and relations in document order; relations whose ends name nothing are not among them. The list is the reading's own. */
    public List<ReadElement> elements() {
        return elements;
    }

    public List<Finding> findings() {
        return Collections.unmodifiableList(findings);
    }

    /** The views the body's view blocks define (FBL §4.7), in document order. The list is the reading's own. */
    public List<FblView> views() {
        return views;
    }

    /** The resource the reading is of: the registration's header, else the first the body holds (FBL §8.2); null without a resource capture. */
    public String resource() {
        return resource != null ? resource : binding.registration().resourceCapture() != null ? options.resource() : null;
    }

    /** The values of the binding's resource capture (FBL §8.2) in document order: the resources the body holds. The list is the reading's own. */
    public List<String> resources() {
        return resources;
    }

    /** Where and why the body is unreadable (FBL §7.5), or null when it is read. */
    public Unreadable unreadable() {
        return unreadable;
    }

    /** The name of the rule or block that claimed {@code entry}, or null. */
    public String claimedBy(Entry entry) {
        return claims.get(entry);
    }

    /** The element or relation read from {@code entry}, or null. */
    public ReadElement elementOf(Entry entry) {
        return byEntry.get(entry);
    }

    /** The element or relation of that id, or null. */
    public ReadElement find(String id) {
        for (ReadElement element : elements) {
            if (element.id().equals(id)) {
                return element;
            }
        }
        return null;
    }

    public static FamilyReader createFamily(BodyText text, FblBinding binding, FblOptions options) {
        Family family = binding.body().family();
        if (family == null) {
            throw new IllegalStateException("The binding '" + binding.name() + "' declares no family.");
        }
        String extension = extension(options.fileName()).toLowerCase(Locale.ROOT);
        for (Family also : binding.body().alsoRead()) {
            if (familyOfExtension(extension) == also) {
                family = also;
            }
        }
        return switch (family) {
            case LINES -> new LinesFamily(text, binding, options, false);
            case BLOCKS -> new LinesFamily(text, binding, options, true);
            case YAML -> new YamlFamily(text, binding, options);
            case JSON -> new JsonFamily(text, binding, options);
            case XML -> new XmlFamily(text, binding, options);
            case BULLETS -> new BulletsFamily(text, binding, options);
            case GRAMMAR -> new GrammarFamily(text, binding, options);
        };
    }

    /** The extension of a file name, its period included: empty when the name has none or ends in a period. */
    private static String extension(String fileName) {
        for (int i = fileName.length() - 1; i >= 0; i--) {
            char c = fileName.charAt(i);
            if (c == '.') {
                return i == fileName.length() - 1 ? "" : fileName.substring(i);
            }
            if (c == '/' || c == '\\') {
                break;
            }
        }
        return "";
    }

    private static Family familyOfExtension(String extension) {
        return switch (extension) {
            case ".yml", ".yaml" -> Family.YAML;
            case ".json" -> Family.JSON;
            case ".xml" -> Family.XML;
            default -> null;
        };
    }

    public static BodyReading read(byte[] bytes, FblBinding written, FblOptions options) {
        // The reading of the options' origin sees only the rules it admits (FBL 0.10 §5.1).
        FblBinding binding = written.forOrigin(options.origin());
        BodyText text = new BodyText(bytes);
        if (binding.body().family() == null && binding.plugin() == null && !binding.body().isFolder()) {
            // A family this library does not read (FBL 15.1): the body is kept as it is, unread and never written.
            BodyReading unread = new BodyReading(text, binding, options, new LinesFamily(text, binding, options, false));
            return unread.makeUnreadable(0, "The binding's format family is not one this library reads, so the body is kept as it is and not read.");
        }
        FamilyReader family = createFamily(text, binding, options);
        BodyReading reading = new BodyReading(text, binding, options, family);
        if (bytes.length > options.maxBodyBytes()) {
            return reading.makeUnreadable(0, "The body is larger than the " + options.maxBodyBytes() + " bytes this host reads, so it is not read at all.");
        }
        if (!text.isValidUtf8()) {
            return reading.makeUnreadable(text.invalidOffset(), "The body is not valid UTF-8.");
        }
        family.parse();
        Unreadable problem = family.unreadable();
        if (problem != null) {
            return reading.makeUnreadable(problem.offset(), problem.message());
        }
        if (family.entries().size() > options.maxEntries()) {
            return reading.makeUnreadable(0, "The body has more than the " + options.maxEntries() + " entries this host reads, so it is not read at all.");
        }
        HeaderSettings header = binding.header();
        if (header != null && !family.headerHolds(header)) {
            String mark = header.key() != null
                    ? "'" + header.key() + ": " + String.join(" or ", header.accepted()) + "'"
                    : "its first line";
            if (header.required()) {
                return reading.makeUnreadable(0, "The body does not start with the mark the binding requires (" + mark + ").");
            }
            family.report(FindingCodes.HEADER_MISMATCH, FindingSeverity.WARNING,
                    "The body does not carry the binding's header mark (" + mark + "); it is read anyway.",
                    new Span(text.bomLength(), text.lines().get(0).contentEnd()));
        }
        reading.claim();
        reading.emptyWhenTheResourceIsMissing();
        reading.resolve();
        family.afterRead(reading::claimedBy);
        reading.findings.addAll(0, family.findings());
        return reading;
    }

    private BodyReading makeUnreadable(int offset, String message) {
        unreadable = new Unreadable(offset, message);
        claims.clear();
        byEntry.clear();
        elements.clear();
        findings.clear();
        BodyText.Position position = text.position(Math.min(offset, text.length()));
        findings.add(new Finding(FindingCodes.UNPARSEABLE, FindingSeverity.ERROR, message,
                new SourceLocation(options.fileName(), position.line(), position.column(), 0)));
        return this;
    }

    // ---- claiming entries (FBL §5.1) ----

    private record ViewEntry(FblView view, Entry entry, BlockRule block) {
    }

    /**
     * The views of a grammar body (FBL 0.11 §4.9, §9.3): each entry of a block rule with a {@code view} slot, named by the
     * slot's value, and the one the reading shows: the one the registration's {@code view} header names, ignoring the case of
     * ASCII letters, else the first in document order of the blocks whose {@code origins} admit the reading's origin, or of
     * every view block when none has {@code origins}. A header that names no view selects none.
     */
    private void readViews() {
        List<ViewEntry> found = new ArrayList<>();
        for (BlockRule block : binding.blocks()) {
            if (block.viewSlot() == null) {
                continue;
            }
            for (Candidate candidate : family.blockCandidates(block)) {
                String name = viewName(candidate, block.viewSlot());
                if (name != null) {
                    Entry entry = candidate.entry();
                    found.add(new ViewEntry(new FblView(name, block.name(), entry.own(), text.position(entry.own().start()).line()), entry, block));
                }
            }
        }
        if (found.isEmpty()) {
            return;
        }
        found.sort(java.util.Comparator.comparingInt(view -> view.entry().own().start()));
        for (ViewEntry view : found) {
            views.add(view.view());
        }
        boolean anyOrigins = found.stream().anyMatch(view -> view.block().origins() != null);
        List<ViewEntry> ofOrigin = anyOrigins
                ? found.stream().filter(view -> view.block().origins() != null && options.origin() != null && view.block().origins().contains(options.origin())).toList()
                : found;
        String header = options.view();
        ViewEntry selected = null;
        if (header != null) {
            for (ViewEntry view : found) {
                if (NewText.lowerAscii(view.view().name()).equals(NewText.lowerAscii(header))) {
                    selected = view;
                    break;
                }
            }
        } else if (!ofOrigin.isEmpty()) {
            selected = ofOrigin.get(0);
        }
        selectedView = selected == null ? null : selected.entry();
        selectedViewName = selected == null ? null : selected.view().name();
    }

    /** The name a view's slot gives it: the value of its {@code {node}} slot, or of its {@code {value}} expression; null when it gives none. */
    private String viewName(Candidate candidate, Slot slot) {
        if (slot.value() != null) {
            Evaluation evaluation = evaluate(slot.value(), candidate);
            return evaluation.problem() == null && evaluation.value() != null ? NewText.plain(evaluation.value(), null) : null;
        }
        SlotRead read = family.read(candidate, slot);
        return read.present() && read.value() != null ? NewText.plain(read.value(), null) : null;
    }

    /** Whether {@code entry} is the entry of the view the reading shows, or inside it (FBL 0.11 §4.9). */
    private boolean inSelectedView(Entry entry) {
        for (Entry at = entry; at != null; at = at.parent()) {
            if (at == selectedView) {
                return true;
            }
        }
        return false;
    }

    /** The name of the view the reading shows (FBL 0.11 §4.9), or null when it shows none. */
    public String selectedViewName() {
        return selectedViewName;
    }

    private void claim() {
        Map<Entry, List<Candidate>> offered = new HashMap<>();
        for (BlockRule block : binding.blocks()) {
            for (Candidate candidate : family.blockCandidates(block)) {
                offer(offered, candidate);
            }
        }
        for (Rule rule : binding.allRules()) {
            for (Candidate candidate : family.candidates(rule)) {
                offer(offered, candidate);
            }
        }
        readViews();
        for (Entry entry : family.entries()) {
            List<Candidate> candidates = offered.get(entry);
            if (candidates == null) {
                continue;
            }
            String error = null;
            for (Candidate candidate : candidates) {
                List<String> within = candidate.rule() != null ? candidate.rule().within() : null;
                if (within == null && candidate.block() != null) {
                    within = candidate.block().within();
                }
                if (!family.admits(within, entry, this::claimedBy)) {
                    continue;
                }
                Rule rule = candidate.rule();
                if (rule != null) {
                    if (!selectedResource(candidate)) {
                        continue;
                    }
                    if (rule.selectedView() && !inSelectedView(entry)) {
                        continue;
                    }
                    if (rule.when() != null) {
                        Evaluation holds = evaluate(rule.when(), candidate);
                        if (holds.problem() != null && error == null) {
                            error = holds.problem();
                        }
                        if (!Boolean.TRUE.equals(holds.value())) {
                            continue;
                        }
                    }
                    if (options.unreadableTypes().contains(rule.type())) {
                        // The specification maps the rule's type as unreadable (FBL 0.7 §4.8, DESL 5.2): the entry is the
                        // rule's, an unreadable entry, and what it holds is not looked into.
                        error = "it is in no form this file's entries are written in.";
                        break;
                    }
                    ReadElement element = new ReadElement(rule, candidate);
                    element.setLine(text.position(entry.own().start()).line());
                    readSlots(element);
                    if (element.mistyped() != null) {
                        // The entry is this rule's and no other's: it is not offered to a later
                        // candidate, which would read as an element what the rule could not.
                        error = element.mistyped();
                        break;
                    }
                    claims.put(entry, rule.name());
                    byEntry.put(entry, element);
                    elements.add(element);
                    for (ReadElement.Unconverted unconverted : element.unconverted()) {
                        family.report(FindingCodes.UNCONVERTED_VALUE, FindingSeverity.WARNING, unconverted.message(), unconverted.span());
                    }
                } else {
                    BlockRule block = candidate.block();
                    claims.put(entry, block.name());
                    String view = block.view() != null ? candidate.captures().get(block.view()) : null;
                    if (view != null) {
                        views.add(new FblView(view, block.name(), entry.own(), text.position(entry.own().start()).line()));
                    }
                }
                error = null;
                break;
            }
            if (error != null) {
                family.report(FindingCodes.UNREADABLE_ENTRY, FindingSeverity.WARNING, "This entry cannot be read: " + error, entry.own());
            }
        }
        if (binding.body().grammar() != null && binding.body().grammar().closedOrder()) {
            // FBL 0.15 §4.9: in the order their entries end, an entry held by another first.
            elements.sort(java.util.Comparator.comparingInt((ReadElement element) -> element.entry().own().end())
                    .thenComparingInt(element -> -element.entry().own().start()).thenComparingInt(element -> -depth(element.entry())));
        }
    }

    private static int depth(Entry entry) {
        int depth = 0;
        for (Entry parent = entry.parent(); parent != null; parent = parent.parent()) {
            depth++;
        }
        return depth;
    }

    private static void offer(Map<Entry, List<Candidate>> offered, Candidate candidate) {
        List<Candidate> list = offered.get(candidate.entry());
        if (list == null) {
            list = new ArrayList<>();
            offered.put(candidate.entry(), list);
        }
        list.add(candidate);
    }

    /**
     * A {@code resource} header naming a resource the body does not hold opens the reading empty (FBL 0.10 §8.2): the
     * body is not unreadable, and the finding {@code fbl.missing-resource} is the registration's.
     */
    private void emptyWhenTheResourceIsMissing() {
        if (binding.registration().resourceCapture() == null || options.resource() == null || resources.contains(options.resource())) {
            return;
        }
        for (ReadElement element : elements) {
            claims.remove(element.entry());
            byEntry.remove(element.entry());
        }
        elements.clear();
    }

    private boolean selectedResource(Candidate candidate) {
        String capture = binding.registration().resourceCapture();
        if (capture == null) {
            return true;
        }
        String value = candidate.captures().get(capture);
        if (value == null) {
            return true;
        }
        if (!resources.contains(value)) {
            resources.add(value);
        }
        if (resource == null) {
            resource = options.resource() != null ? options.resource() : value;
        }
        return value.equals(resource);
    }

    // ---- CEL ----

    private Compiled program(String expression, CelContext context) {
        String key = context + ":" + expression;
        if (programs.containsKey(key)) {
            // An expression that did not compile reports why once, where it was first met.
            return new Compiled(programs.get(key), null);
        }
        CelProgram cached;
        String problem = null;
        try {
            cached = CelCompiler.compile(expression, context);
        } catch (CelException e) {
            problem = e.getMessage();
            cached = null;
        }
        programs.put(key, cached);
        return new Compiled(cached, problem);
    }

    private CelContext ruleContext() {
        return family instanceof LinesFamily ? CelContext.LINES : family instanceof TreeFamily ? CelContext.SCALARS : CelContext.TREE;
    }

    /** Evaluates a rule's expression for {@code candidate}: the value, or the problem that kept it from being computed. */
    public Evaluation evaluate(String expression, Candidate candidate) {
        Compiled compiled = program(expression, ruleContext());
        if (compiled.program() == null) {
            return new Evaluation(null, compiled.problem());
        }
        try {
            Object value = compiled.program().evaluate(variables(candidate));
            if (!(value instanceof CelError failed)) {
                return new Evaluation(value, compiled.problem());
            }
            return new Evaluation(null, failed.message());
        } catch (CelException e) {
            return new Evaluation(null, e.getMessage());
        }
    }

    /**
     * Whether an {@code insert.when} expression holds for the attributes of a new element.
     *
     * @param attributes the values by attribute name; a value may be null
     */
    public boolean insertAllowed(String expression, Map<String, Object> attributes) {
        Compiled compiled = program(expression, CelContext.INSERT);
        if (compiled.program() == null) {
            return false;
        }
        CelMap map = new CelMap();
        for (Map.Entry<String, Object> attribute : attributes.entrySet()) {
            Object value = attribute.getValue();
            map.put(attribute.getKey(), value instanceof Integer i ? Long.valueOf(i) : value);
        }
        try {
            Map<String, Object> variables = new HashMap<>();
            variables.put("attributes", map);
            return compiled.program().isTrue(variables);
        } catch (CelException e) {
            return false;
        }
    }

    private Map<String, Object> variables(Candidate candidate) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("entry", family.celValue(candidate));
        variables.put("line", (long) text.position(candidate.entry().own().start()).line());
        CelMap registration = new CelMap();
        registration.putAll(options.registrationHeaders());
        variables.put("registration", registration);
        CelExtra extra = family.celExtra(candidate);
        variables.put(extra.name(), extra.value());
        if (family instanceof TreeFamily) {
            variables.put("text", family.celText(candidate));
            variables.put("style", family.celStyle(candidate));
        }
        // The nearest enclosing entry a rule matched, as that rule reads it, or null (FBL §2.4): entries are claimed in
        // document order, so every enclosing entry has been claimed or passed over already.
        Object parent = null;
        for (Entry enclosing : family.enclosing(candidate.entry())) {
            ReadElement element = byEntry.get(enclosing);
            if (element != null) {
                parent = family.celValue(element.candidate());
                break;
            }
        }
        variables.put("parent", parent);
        return variables;
    }

    // ---- slots (FBL §5.2) ----

    /** The first key of a map that the wire value matches ignoring the case of ASCII letters; null when none does. */
    private static String mapKey(Map<String, String> map, String wire) {
        String folded = NewText.lowerAscii(wire);
        for (String key : map.keySet()) {
            if (NewText.lowerAscii(key).equals(folded)) {
                return key;
            }
        }
        return null;
    }

    private void readSlots(ReadElement element) {
        Rule rule = element.rule();
        for (Map.Entry<String, AttributeBinding> attribute : rule.attributes().entrySet()) {
            String name = attribute.getKey();
            AttributeBinding binding = attribute.getValue();
            boolean many = binding.word() != null && !binding.flag() && options.isMany(rule.type(), name);
            SlotRead read = readSlot(element.candidate(), binding, element, many);
            element.slots().put(name, read);
            Object value = read.present() ? read.value() : null;
            ReadMode mode = ReadMode.of(rule, name, binding, options);
            boolean scalar = read.present() && read.writtenScalar() && !binding.flag() && family instanceof TreeFamily;
            // A slot read as text takes what the author wrote (FBL 0.5 §5.2), which a map then translates.
            if (scalar && mode == ReadMode.TEXT) {
                value = read.written();
            }
            if (read.present() && binding.map() != null && value instanceof String wire) {
                // In a rule with caseInsensitive, a wire value matches a key ignoring the case of ASCII letters (FBL 0.7 §5.2).
                String key = rule.caseInsensitive() ? mapKey(binding.map(), wire) : (binding.map().containsKey(wire) ? wire : null);
                if (key != null) {
                    value = binding.map().get(key);
                    scalar = false;
                    if (rule.caseInsensitive() && read.wire() != null) {
                        read = read.withWireFoldsCase(true);
                        element.slots().put(name, read);
                    }
                }
            }
            ReferenceBinding reference = binding.reference();
            if (binding.flag()) {
                value = read.present();
            } else if (read.present() && reference != null && !reference.to().contains(rule.name()) && read.words() != null && !read.words().isEmpty()) {
                List<Object> words = new ArrayList<>();
                for (Word word : read.words()) {
                    words.add(word.text());
                }
                value = words;
            }
            String type = read.present() && !binding.flag() && mode == ReadMode.TYPED && options.attributeType() != null
                    ? options.attributeType().apply(rule.type(), name) : null;
            if (type != null) {
                if (scalar && read.value() == null && "plain".equals(read.style()) && read.written().isEmpty()) {
                    // Nothing written (key:) is absent, so the default applies (FBL 0.5 §5.2).
                    if (binding.defaultValue() != null) {
                        element.attributes().put(name, fromJson(binding.defaultValue()));
                    }
                    continue;
                }
                value = convert(element, name, binding, read, type, value, scalar);
            }
            if (!read.present() && !binding.flag() && binding.defaultValue() != null) {
                value = fromJson(binding.defaultValue());
            }
            if (read.present() || binding.flag() || binding.defaultValue() != null) {
                element.attributes().put(name, value);
            }
        }
        if (rule.source() != null) {
            element.setSourceRead(readSlot(element.candidate(), rule.source(), element));
        }
        if (rule.target() != null) {
            element.setTargetRead(readSlot(element.candidate(), rule.target(), element));
        }
        if (rule.id() != null && rule.id().from() != null) {
            element.setIdRead(readSlot(element.candidate(), rule.id().from(), element));
        }
    }

    /**
     * A typed slot's value converted to its attribute's type (FBL 0.5 §5.2): the converted value, else
     * the fallback, reported once the entry is claimed, else the value with the element marked mistyped.
     */
    private Object convert(ReadElement element, String name, AttributeBinding binding, SlotRead read, String type, Object value, boolean scalar) {
        boolean quoted = binding.scalar().quoted() && family instanceof etalii.adp.fbl.family.yaml.YamlFamily;
        ScalarConversion.Converted converted = ScalarConversion.convert(type, value, read.written(), scalar ? read.style() : null, quoted);
        if (converted.ok()) {
            return converted.value();
        }
        if (!binding.scalar().hasFallback()) {
            element.setMistypedIfAbsent("'" + name + "' is not a " + type + ".");
            return value;
        }
        Object replacement = binding.scalar().fallback() == null ? null : fromJson(binding.scalar().fallback());
        if (binding.scalar().report()) {
            String kind = ScalarConversion.describe(type);
            String message = "'" + read.written() + "' is not " + kind + ", so " + Character.toUpperCase(name.charAt(0)) + name.substring(1) + " is read as "
                    + NewText.plain(replacement, null) + ". Write " + kind + " to change it.";
            element.unconverted().add(new ReadElement.Unconverted(message, read.span(), name, read.written()));
        }
        return replacement;
    }

    /** Reads {@code slot} of the candidate's entry for {@code element}, read-only where the attribute, the rule or the binding says so. */
    public SlotRead readSlot(Candidate candidate, Slot slot, ReadElement element) {
        return readSlot(candidate, slot, element, false);
    }

    /**
     * Reads {@code slot} as {@link #readSlot(Candidate, Slot, ReadElement)} does; {@code many} reads a word slot of an
     * attribute with {@code many} as its items (FBL 0.7 §4.6).
     */
    public SlotRead readSlot(Candidate candidate, Slot slot, ReadElement element, boolean many) {
        SlotRead read = many ? family.readMany(candidate, slot) : readSlotUnchecked(candidate, slot, element);
        String reason = slot instanceof AttributeBinding attribute ? attribute.readOnly() : null;
        if (reason == null) {
            reason = element.rule().readOnly();
        }
        if (reason == null) {
            reason = binding.readOnly();
        }
        if (reason != null && read.writable()) {
            read = read.withWritable(false).withReason(reason);
        }
        return read;
    }

    private SlotRead readSlotUnchecked(Candidate candidate, Slot slot, ReadElement element) {
        String expression = slot.value();
        if (expression != null) {
            Evaluation evaluation = evaluate(expression, candidate);
            return evaluation.problem() == null
                    ? new SlotRead(evaluation.value(), null, true, false, "The value is computed from the file.")
                    : SlotRead.readOnlyAbsent("The value cannot be computed: " + evaluation.problem());
        }
        String name = slot.parent();
        if (name != null) {
            for (Entry enclosing : family.enclosing(candidate.entry())) {
                ReadElement parent = byEntry.get(enclosing);
                if (parent == null) {
                    continue;
                }
                ParentBinding containment = element.rule().parent();
                if (containment != null && !containment.rules().contains(parent.rule().name())) {
                    continue;
                }
                SlotRead read = parent.slots().get(name);
                return read != null ? read : family.readRaw(enclosing, name);
            }
            return SlotRead.readOnlyAbsent("No enclosing entry holds this value.");
        }
        if (slot instanceof AttributeBinding attribute && attribute.override() != null) {
            Slot over = attribute.override();
            SlotRead overriding = family.read(candidate, new AttributeBinding(
                    new Slot(over.key(), over.xmlAttribute(), over.text(), over.child(), over.group(), null, over.capture(), null, over.word(), false),
                    null, Map.of(), null, null, false, null, null, null, null, attribute.htmlParagraphs(), null, null));
            if (overriding.present()) {
                return overriding.withNode(new OverrideNode(overriding.node(), over));
            }
        }
        if (slot instanceof AttributeBinding attribute && attribute.secondary() != null) {
            // FBL 0.10 §5.2: the secondary is read only when the attribute's own slot is absent.
            SlotRead own = family.read(candidate, slot);
            if (!own.present()) {
                SlotRead second = family.read(candidate, AttributeBinding.secondarySlot(attribute.secondary()));
                return second.present() ? second : own;
            }
            return own;
        }
        SlotRead first = family.read(candidate, slot);
        if (first.present() || !(slot instanceof AttributeBinding binding) || binding.grammar() == null || binding.grammar().or().isEmpty()) {
            return first;
        }
        for (Slot further : binding.grammar().or()) {
            // FBL 0.15 §4.9 (Further slots): the first slot present is the value, written as that slot writes.
            AttributeBinding by = binding.further(further);
            SlotRead other = readSlotUnchecked(candidate, by, element);
            if (other.present()) {
                return other.withBy(by);
            }
        }
        return first;
    }

    /** The attribute's own slot, never its secondary: where a write of the attribute goes (FBL 0.10 §5.2). */
    public SlotRead readOwnSlot(Candidate candidate, AttributeBinding binding) {
        return family.read(candidate, binding);
    }

    private static Object fromJson(JsonValue value) {
        return switch (value.kind()) {
            case STRING -> value.text();
            case NUMBER -> value.typed();
            case TRUE -> Boolean.TRUE;
            case FALSE -> Boolean.FALSE;
            case NULL, OBJECT, ARRAY -> null;
        };
    }

    // ---- ids, references, containment (FBL §5.3 to §5.5) ----

    private void resolve() {
        // Containment first, so that an id derivation is told its parent's id and its place (FBL §5.5).
        for (ReadElement element : elements) {
            ParentBinding containment = element.rule().parent();
            if (containment == null) {
                continue;
            }
            for (Entry enclosing : family.enclosing(element.entry())) {
                ReadElement parent = byEntry.get(enclosing);
                if (parent != null && containment.rules().contains(parent.rule().name())) {
                    element.setParent(parent);
                    break;
                }
            }
        }
        Map<ReadElement, Map<String, Integer>> positions = new IdentityHashMap<>();
        Map<String, Integer> topLevel = new HashMap<>();
        for (ReadElement element : elements) {
            Map<String, Integer> slots = element.parent() == null ? topLevel : positions.computeIfAbsent(element.parent(), p -> new HashMap<>());
            String slot = element.parent() != null && element.rule().parent() != null ? element.rule().parent().slot() : null;
            int position = slots.getOrDefault(slot, 0);
            element.setPositionInSlot(position);
            slots.put(slot, position + 1);
        }
        Map<String, Integer> holders = new HashMap<>();
        for (ReadElement element : elements) {
            if (!element.isRelation()) {
                identityKeyOf(element, holders);
            }
        }
        for (ReadElement element : elements) {
            if (!element.isRelation()) {
                assignId(element);
            }
        }
        for (ReadElement element : elements) {
            if (!element.isRelation()) {
                element.setKey(keyOf(element));
            }
        }
        List<ReadElement> dangling = new ArrayList<>();
        for (ReadElement relation : elements) {
            if (!relation.isRelation()) {
                continue;
            }
            relation.setSourceElement(end(relation, relation.sourceRead(), "source"));
            relation.setTargetElement(end(relation, relation.targetRead(), "target"));
            if (relation.sourceElement() == null || relation.targetElement() == null) {
                dangling.add(relation);
            }
        }
        for (ReadElement relation : dangling) {
            elements.remove(relation);
            byEntry.remove(relation.entry());
        }
        for (ReadElement relation : elements) {
            if (relation.isRelation()) {
                identityKeyOf(relation, holders);
            }
        }
        for (ReadElement relation : elements) {
            if (!relation.isRelation()) {
                continue;
            }
            assignId(relation);
            relation.setKey(keyOf(relation));
        }
        Set<String> seen = new HashSet<>();
        for (ReadElement element : elements) {
            if (seen.add(element.id())) {
                continue;
            }
            family.report(FindingCodes.DUPLICATE_ID, FindingSeverity.WARNING,
                    "Another entry already has the id '" + element.id() + "'; this one is addressed by its place.", element.entry().own());
            // Two entries of a rule on one line have a place each (FBL 0.16 §5.3).
            String linePlace = placeId(element);
            String place = linePlace;
            int number = 1;
            while (seen.contains(place)) {
                place = linePlace + "#" + ++number;
            }
            element.setId(place);
            element.setIdStored(false);
            seen.add(place);
        }
        for (ReadElement element : elements) {
            checkReferences(element);
        }
    }

    private void assignId(ReadElement element) {
        Rule rule = element.rule();
        if (rule.id() != null && rule.id().from() != null) {
            SlotRead read = element.idRead();
            // The id is the slot's written text (FBL 0.5 §5.3): `id: 007` is 007, `id: ~` is ~, and `id:` has none.
            if (read != null && read.present()) {
                String id = read.written();
                if (id != null && !id.isEmpty()) {
                    element.setId(id);
                    element.setIdStored(true);
                    return;
                }
            }
            family.report(FindingCodes.MISSING_ID, FindingSeverity.WARNING, "This " + rule.type() + " has no id; it is addressed by its place.",
                    element.entry().own());
            element.setId(placeId(element));
            return;
        }
        if (element.identityKey() != null) {
            String kind = rule.id().sidecarKind();
            String stored = options.identities().get(kind != null ? kind + ":" + element.identityKey() : element.identityKey());
            if (stored != null) {
                element.setId(stored);
                element.setIdStored(true);
                return;
            }
        }
        IdRequest request = new IdRequest(rule.name(), rule.type(), element.attributes(),
                element.sourceElement() != null ? element.sourceElement().id() : null,
                element.targetElement() != null ? element.targetElement().id() : null,
                element.line(),
                element.parent() != null ? element.parent().id() : null,
                element.parent() != null && rule.parent() != null ? rule.parent().slot() : null,
                element.positionInSlot());
        String derived = options.deriveId() != null ? options.deriveId().apply(request) : null;
        element.setId(derived != null ? derived : placeId(element));
    }

    /**
     * The key the element's id is kept under (FBL §5.3, 0.12 §8.6): its rule's {@code sidecar.key}; with {@code ordinal},
     * each later holder of one key in the rule's kind, or in the binding without one, counted in document order, followed
     * by the ordinal with {@code {n}} replaced by its place, 2 for the second. The relations follow the elements, as they
     * are read.
     */
    private void identityKeyOf(ReadElement element, Map<String, Integer> holders) {
        IdBinding id = element.rule().id();
        if (id == null || id.sidecarKey() == null) {
            return;
        }
        Object value = evaluate(id.sidecarKey(), element.candidate()).value();
        if (value == null) {
            return;
        }
        String key = NewText.plain(value, null);
        // The kind and the key, apart: U+0000 is in no kind.
        String counted = (id.sidecarKind() == null ? "" : id.sidecarKind()) + "\u0000" + key;
        int holder = holders.getOrDefault(counted, 0) + 1;
        holders.put(counted, holder);
        element.setIdentityKey(holder > 1 && id.sidecarOrdinal() != null ? key + id.sidecarOrdinal().replace("{n}", Integer.toString(holder)) : key);
    }

    private static String placeId(ReadElement element) {
        return element.rule().name() + "@" + element.line();
    }

    /**
     * The value references name an element by: the attribute its own rule, else any rule of the
     * binding, references it by, else its stored id, else its id (FBL §5.7: "the {@code by}
     * attribute of an entry of the {@code to} rules"). A variable that only the links and loops
     * reference by its name is renamed by that name, whatever id the specification gives it.
     */
    private String keyOf(ReadElement element) {
        for (Map.Entry<String, AttributeBinding> attribute : element.rule().attributes().entrySet()) {
            String name = attribute.getKey();
            ReferenceBinding reference = attribute.getValue().reference();
            if (reference != null && reference.to().contains(element.rule().name()) && reference.by().equals(name)) {
                element.setKeyAttribute(name);
                return element.textOf(name);
            }
        }
        for (Rule rule : binding.allRules()) {
            for (AttributeBinding attribute : rule.attributes().values()) {
                ReferenceBinding reference = attribute.reference();
                if (reference == null || reference.by() == null || reference.by().isEmpty() || reference.by().equals("id") || !reference.to().contains(element.rule().name())) {
                    continue;
                }
                if (element.rule().attribute(reference.by()) == null) {
                    continue;
                }
                element.setKeyAttribute(reference.by());
                return element.textOf(reference.by());
            }
        }
        SlotRead read = element.idRead();
        if (element.rule().id() != null && element.rule().id().from() != null && read != null && read.present()) {
            return read.written();
        }
        return element.id();
    }

    private ReadElement end(ReadElement relation, SlotRead read, String end) {
        if (read == null || !read.present() || read.value() == null) {
            family.report(FindingCodes.DANGLING_REFERENCE, FindingSeverity.WARNING,
                    "This " + relation.rule().type() + " has no " + end + ", so it is not read as a relation.", relation.entry().own());
            return null;
        }
        String key = read.written();
        ReadElement found = null;
        for (ReadElement element : elements) {
            if (!element.isRelation() && element.key().equals(key)) {
                found = element;
                break;
            }
        }
        if (found == null) {
            family.report(FindingCodes.DANGLING_REFERENCE, FindingSeverity.WARNING,
                    "The " + end + " '" + key + "' of this " + relation.rule().type() + " names no element, so it is not read as a relation.",
                    relation.entry().own());
        }
        return found;
    }

    private void checkReferences(ReadElement element) {
        for (Map.Entry<String, AttributeBinding> attribute : element.rule().attributes().entrySet()) {
            String name = attribute.getKey();
            ReferenceBinding reference = attribute.getValue().reference();
            if (reference == null || reference.to().contains(element.rule().name())) {
                continue;
            }
            SlotRead read = element.slots().get(name);
            if (read == null || !read.present()) {
                continue;
            }
            List<String> names = new ArrayList<>();
            if (element.attributes().get(name) instanceof List<?> list) {
                for (Object value : list) {
                    names.add(NewText.plain(value, null));
                }
            } else {
                names.add(NewText.plain(read.value(), null));
            }
            for (String key : names) {
                if (referencedBy(reference, key) == null) {
                    family.report(FindingCodes.DANGLING_REFERENCE, FindingSeverity.WARNING,
                            "'" + key + "' in " + name + " names no " + String.join(" or ", reference.to()) + ".",
                            read.span() != null ? read.span() : element.entry().own());
                }
            }
        }
    }

    /** The element a reference names by {@code key}, or null. */
    public ReadElement referencedBy(ReferenceBinding reference, String key) {
        for (ReadElement element : elements) {
            if (!reference.to().contains(element.rule().name())) {
                continue;
            }
            // `by: "id"` names an entry by the id its rule stores with `id.from` (FBL 5.2): `id` is never an attribute's
            // name, since DISL reserves it, so there is no attribute to read.
            String named = "id".equals(reference.by()) && !element.attributes().containsKey("id") ? (element.idStored() ? element.id() : null)
                    : NewText.plain(element.attributes().get(reference.by()), null);
            if (key.equals(named)) {
                return element;
            }
        }
        return null;
    }

    // ---- the public model ----

    public FblModel toModel() {
        List<FblElement> model = new ArrayList<>();
        for (ReadElement e : elements) {
            model.add(new FblElement(
                    e.id(),
                    e.idStored(),
                    e.rule().type(),
                    e.rule().name(),
                    e.isRelation(),
                    Collections.unmodifiableMap(new LinkedHashMap<>(e.attributes())),
                    e.parent() != null ? e.parent().id() : null,
                    e.parent() == null || e.rule().parent() == null ? null : e.rule().parent().slot(),
                    e.sourceElement() != null ? e.sourceElement().id() : null,
                    e.targetElement() != null ? e.targetElement().id() : null,
                    e.entry().own(),
                    e.line(),
                    e.rule().id() != null && e.rule().id().from() != null && e.idRead() != null && e.idRead().present() ? e.idRead().written() : null,
                    e.identityKey() != null ? e.rule().id().sidecarKind() : null,
                    e.identityKey()));
        }
        String documentId = binding.documentId() != null && unreadable == null ? family.documentId(binding.documentId()) : null;
        return new FblModel(model, findings, unreadable != null, views, resources, documentId, selectedViewName);
    }
}
