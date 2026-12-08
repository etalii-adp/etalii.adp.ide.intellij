package etalii.adp.fbl.registration;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntFunction;

import etalii.adp.fbl.Edit;
import etalii.adp.fbl.Finding;
import etalii.adp.fbl.FindingCodes;
import etalii.adp.fbl.FindingSeverity;
import etalii.adp.fbl.SourceLocation;
import etalii.adp.fbl.FblOptions;
import etalii.adp.fbl.Splice;
import etalii.adp.fbl.SpliceOperation;
import etalii.adp.fbl.document.BodySettings;
import etalii.adp.fbl.document.Claims;
import etalii.adp.fbl.document.Family;
import etalii.adp.fbl.document.FblBinding;
import etalii.adp.fbl.document.RegistrationSettings;
import etalii.adp.fbl.document.TextDefaults;
import etalii.adp.fbl.family.json.JsonFamily;
import etalii.adp.fbl.history.SplicedFile;
import etalii.adp.fbl.plan.NewText;
import etalii.adp.fbl.plan.PlanResult;
import etalii.adp.fbl.routing.FileNames;
import etalii.adp.fbl.rule.Entry;
import etalii.adp.fbl.rule.TreeEntry;
import etalii.adp.fbl.rule.TreeValue;
import etalii.adp.fbl.rule.ValueKind;
import etalii.adp.fbl.text.Span;
import etalii.adp.fbl.text.BodyText;

/**
 * A sidecar file hosts wrote before FBL (FBL §8.7): a legacy layout, keyed by view key and then by
 * element id with {@code {"x", "y"}}, or legacy identities, a natural key mapped to an id. It is read
 * when the registration has no matching block and written back by json splices while it exists;
 * this library never creates one.
 */
public final class LegacySidecar extends SplicedFile {

    private static final FblBinding JSON = new FblBinding(
            "sidecar",
            null,
            new Claims(List.of(), List.of(), false, false, null, List.of(), List.of(), Map.of()),
            new BodySettings(false, Family.JSON, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), BodySettings.DEFAULT_SETTLE, false),
            null,
            null,
            TextDefaults.DEFAULT,
            null,
            null,
            false,
            List.of(),
            List.of(),
            List.of(),
            RegistrationSettings.DEFAULT,
            null);

    private JsonFamily reading;

    private LegacySidecar(byte[] bytes) {
        super(bytes);
        reread();
    }

    /** Whether the sidecar is not one JSON object; it is then neither applied nor written. */
    public boolean isUnreadable() {
        return reading.unreadable() != null || reading.root() == null || reading.root().value().kind() != ValueKind.MAPPING;
    }

    public static LegacySidecar open(byte[] bytes) {
        return new LegacySidecar(Objects.requireNonNull(bytes, "bytes"));
    }

    /**
     * The sidecar path a registration's binding names ({@code {base}.layout.json} and the like), with
     * {@code {base}} the body's base name, beside the body.
     */
    public static Path pathFor(String pattern, Path bodyPath) {
        Objects.requireNonNull(pattern, "pattern");
        Path body = bodyPath.toAbsolutePath().normalize();
        return body.getParent().resolve(pattern.replace("{base}", FileNames.baseName(body.getFileName().toString())));
    }

    /**
     * The positions of one view, its key matched ignoring case (FBL §8.7); without a view, the first.
     *
     * @param view the view's key, or null
     */
    public Map<String, RegistrationEntry.Position> positions(String view) {
        return positions(view, null);
    }

    /**
     * The positions of one view, its key matched ignoring case (FBL §8.7); without a view, the first. With the reading's
     * {@code ids}, each element key is matched with an id ignoring the case of ASCII letters and the position is that id's,
     * the first key in the file applying when two match one id (FBL 0.11 §8.7); without them, by the keys as written.
     *
     * @param view the view's key, or null
     * @param ids the ids of the reading, or null
     */
    public Map<String, RegistrationEntry.Position> positions(String view, Set<String> ids) {
        Map<String, RegistrationEntry.Position> positions = new LinkedHashMap<>();
        TreeEntry entry = view(view);
        if (entry == null || entry.value().kind() != ValueKind.MAPPING) {
            return Collections.unmodifiableMap(positions);
        }
        for (TreeEntry element : entry.value().entries()) {
            if (element.name() == null || element.value().kind() != ValueKind.MAPPING) {
                continue;
            }
            String id = ids == null ? element.name() : idOf(element.name(), ids);
            if (id == null || positions.containsKey(id)) {
                continue;
            }
            Double x = number(element.value(), "x");
            Double y = number(element.value(), "y");
            if (x != null && y != null) {
                positions.put(id, new RegistrationEntry.Position(x, y));
            }
        }
        return Collections.unmodifiableMap(positions);
    }

    /**
     * What the view's object reports against the reading's {@code ids} (FBL 0.11 §8.7): a later key that matches the id of
     * an earlier one ignoring case, {@code fbl.duplicate-key}, neither applied nor written; a key that matches no id,
     * {@code fbl.stale-view-data}, removed at the next write of the view. The other views of the file report nothing.
     */
    public List<Finding> findings(String view, Set<String> ids, String fileName) {
        Objects.requireNonNull(ids, "ids");
        List<Finding> findings = new ArrayList<>();
        TreeEntry entry = view(view);
        if (entry == null || entry.value().kind() != ValueKind.MAPPING) {
            return findings;
        }
        Set<String> matched = new HashSet<>();
        for (TreeEntry element : entry.value().entries()) {
            String key = element.name();
            if (key == null) {
                continue;
            }
            String id = idOf(key, ids);
            if (id == null) {
                findings.add(located(FindingCodes.STALE_VIEW_DATA, "The layout file keeps a position for '" + key
                        + "', which the file no longer has; it is removed at the next placement in this view.", element, fileName));
            } else if (!matched.add(id)) {
                findings.add(located(FindingCodes.DUPLICATE_KEY, "The layout file keeps a second position for '" + id + "' under '" + key
                        + "'; only the first is applied, and this one is not written.", element, fileName));
            }
        }
        return findings;
    }

    /** Legacy identities: natural key to id. */
    public Map<String, String> identities() {
        Map<String, String> identities = new LinkedHashMap<>();
        if (isUnreadable()) {
            return Collections.unmodifiableMap(identities);
        }
        for (TreeEntry entry : reading.root().value().entries()) {
            if (entry.name() != null && entry.value().typed() instanceof String id) {
                identities.put(entry.name(), id);
            }
        }
        return Collections.unmodifiableMap(identities);
    }

    /**
     * Places an element in a view: its numbers replaced in place, or a new member at the end of the view's object, each
     * number in its shortest form (FBL 0.11 §8.7).
     *
     * @param view the view's key, or null for the first view
     */
    public PlanResult planPlace(String view, String id, double x, double y) {
        return planPlace(view, id, x, y, null);
    }

    /**
     * Places an element in a view: its numbers replaced in place, or a new member at the end of the view's object, each
     * number in its shortest form (FBL 0.11 §8.7). With the reading's {@code ids}, the element's member is the first whose
     * key matches its id ignoring case, and the stale members of the view, whose keys match no id, are removed in the same
     * edit.
     *
     * @param view the view's key, or null for the first view
     * @param ids the ids of the reading, or null
     */
    public PlanResult planPlace(String view, String id, double x, double y, Set<String> ids) {
        Objects.requireNonNull(id, "id");
        if (isUnreadable()) {
            return new PlanResult.Refused("The layout file could not be read, so it is not written.");
        }
        String xText = NewText.number(x, null);
        String yText = NewText.number(y, null);
        TreeEntry viewEntry = view(view);
        if (viewEntry == null) {
            if (view == null) {
                return new PlanResult.Refused("The layout file has no view to place the element in.");
            }
            return insert(reading.root().value(), quoted(view),
                    indent -> "{" + lines(indent, quoted(id) + ": " + position(indent + step(), xText, yText)) + "}");
        }
        if (viewEntry.value().kind() != ValueKind.MAPPING) {
            return new PlanResult.Refused("The layout file's view is not an object.");
        }
        List<Splice> stale = ids == null ? List.of() : pruned(viewEntry.value(), ids);
        TreeEntry existing = null;
        for (TreeEntry entry : viewEntry.value().entries()) {
            if (entry.name() != null && (ids == null ? entry.name().equals(id) : entry.name().equalsIgnoreCase(id))) {
                existing = entry;
                break;
            }
        }
        if (existing != null && existing.value().kind() == ValueKind.MAPPING) {
            TreeEntry xMember = existing.value().member("x");
            TreeEntry yMember = existing.value().member("y");
            if (xMember != null && xMember.value().kind() == ValueKind.SCALAR && yMember != null && yMember.value().kind() == ValueKind.SCALAR) {
                List<Splice> splices = new ArrayList<>();
                if (!reading.text().text(xMember.value().span()).equals(xText)) {
                    splices.add(new Splice(SpliceOperation.REPLACE_VALUE, xMember.value().span().start(), xMember.value().span().end(), xText));
                }
                if (!reading.text().text(yMember.value().span()).equals(yText)) {
                    splices.add(new Splice(SpliceOperation.REPLACE_VALUE, yMember.value().span().start(), yMember.value().span().end(), yText));
                }
                splices.addAll(stale);
                splices.sort(Comparator.comparingInt(Splice::start));
                return new PlanResult.Planned(new Edit(splices));
            }
        }
        if (stale.isEmpty()) {
            return insert(viewEntry.value(), quoted(id), indent -> position(indent, xText, yText));
        }
        // The new member follows the last member that is kept, before the removals; with none kept it takes the first's place.
        List<TreeEntry> kept = viewEntry.value().entries().stream().filter(entry -> entry.name() != null && idOf(entry.name(), ids) != null).toList();
        TreeEntry first = viewEntry.value().entries().get(0);
        Splice added = !kept.isEmpty()
                ? inserted(kept.get(kept.size() - 1), quoted(id), indent -> position(indent, xText, yText))
                : new Splice(SpliceOperation.INSERT_ENTRY, first.own().start(), first.own().start(), quoted(id) + ": " + position(first.indent(), xText, yText));
        List<Splice> splices = new ArrayList<>();
        splices.add(added);
        splices.addAll(stale);
        splices.sort(Comparator.comparingInt(Splice::start).thenComparingInt(Splice::end));
        return new PlanResult.Planned(new Edit(splices));
    }

    /**
     * The removals of the view's stale members (FBL 0.11 §8.7, as §8.5 removes a layout entry): each run of members whose
     * keys match no id, with one separator, the one after the run, or, for a run that ends the object, the one before it.
     */
    private static List<Splice> pruned(TreeValue view, Set<String> ids) {
        List<TreeEntry> members = view.entries();
        List<Splice> splices = new ArrayList<>();
        for (int i = 0; i < members.size(); i++) {
            if (members.get(i).name() == null || idOf(members.get(i).name(), ids) != null) {
                continue;
            }
            int last = i;
            while (last + 1 < members.size() && members.get(last + 1).name() != null && idOf(members.get(last + 1).name(), ids) == null) {
                last++;
            }
            boolean ends = last == members.size() - 1;
            Span span;
            if (i > 0 && ends) {
                span = new Span(members.get(i - 1).separator(), members.get(last).own().end());
            } else if (!ends) {
                span = new Span(lineStart(members.get(i)), lineStart(members.get(last + 1)));
            } else {
                span = new Span(members.get(i).own().start(), members.get(last).own().end());
            }
            splices.add(new Splice(SpliceOperation.REMOVE_ENTRY, span.start(), span.end(), ""));
            i = last;
        }
        return splices;
    }

    private static int lineStart(TreeEntry entry) {
        return entry.lineSpan() != null ? entry.lineSpan().start() : entry.own().start();
    }

    /** The id a legacy key names, matched ignoring the case of ASCII letters (FBL 0.11 §8.7): the id written as the key, else the first that matches; null for none. */
    private static String idOf(String key, Set<String> ids) {
        if (ids.contains(key)) {
            return key;
        }
        return ids.stream().filter(id -> asciiEqualsIgnoreCase(id, key)).sorted().findFirst().orElse(null);
    }

    private static boolean asciiEqualsIgnoreCase(String a, String b) {
        if (a.length() != b.length()) {
            return false;
        }
        for (int i = 0; i < a.length(); i++) {
            char x = a.charAt(i);
            char y = b.charAt(i);
            if (x != y && lower(x) != lower(y)) {
                return false;
            }
        }
        return true;
    }

    private static char lower(char c) {
        return c >= 'A' && c <= 'Z' ? (char) (c + ('a' - 'A')) : c;
    }

    private Finding located(String code, String message, TreeEntry member, String fileName) {
        Span span = member.keySpan() != null ? member.keySpan() : member.own();
        BodyText.Position position = reading.text().position(span.start());
        return new Finding(code, FindingSeverity.WARNING, message,
                new SourceLocation(fileName, position.line(), position.column(), reading.text().codePoints(span.start(), span.end())));
    }

    /** Stores an id for a natural key: replaced in place, or a new member at the end of the object. */
    public PlanResult planIdentify(String key, String id) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(id, "id");
        if (isUnreadable()) {
            return new PlanResult.Refused("The identities file could not be read, so it is not written.");
        }
        TreeEntry existing = reading.root().value().member(key);
        if (existing != null) {
            String text = JsonFamily.quote(id);
            return new PlanResult.Planned(new Edit(reading.text().text(existing.value().span()).equals(text)
                    ? List.of()
                    : List.of(new Splice(SpliceOperation.REPLACE_VALUE, existing.value().span().start(), existing.value().span().end(), text))));
        }
        return insert(reading.root().value(), JsonFamily.quote(key), indent -> JsonFamily.quote(id));
    }

    /** Applies what {@code plan} plans against this sidecar: the planned edit, or the refusal with nothing written. */
    public PlanResult change(Function<LegacySidecar, PlanResult> plan) {
        Objects.requireNonNull(plan, "plan");
        PlanResult result = plan.apply(this);
        if (result instanceof PlanResult.Planned planned) {
            apply(planned.edit());
        }
        return result;
    }

    @Override
    protected void reread() {
        reading = new JsonFamily(new BodyText(bytes()), JSON, FblOptions.DEFAULT);
        reading.parse();
    }

    /** The view of that key, ignoring case, or the first without a key; null when there is none. */
    private TreeEntry view(String view) {
        if (isUnreadable()) {
            return null;
        }
        for (TreeEntry member : reading.root().value().entries()) {
            if (view == null || view.equalsIgnoreCase(member.name())) {
                return member;
            }
        }
        return null;
    }

    private static Double number(TreeValue mapping, String key) {
        TreeEntry member = mapping.member(key);
        if (member == null) {
            return null;
        }
        return switch (member.value().typed()) {
            case Long l -> l.doubleValue();
            case Double d -> d;
            case null, default -> null;
        };
    }

    private static String quoted(String value) {
        return JsonFamily.quote(value);
    }

    /** The indentation step of the file: a member's indentation minus its object's, else two. */
    private int step() {
        for (Entry each : reading.entries()) {
            if (each instanceof TreeEntry entry && entry.parent() instanceof TreeEntry parent && !parent.isRoot()
                    && entry.lineSpan() != null && parent.lineSpan() != null && entry.indent() > parent.indent()) {
                return entry.indent() - parent.indent();
            }
        }
        return 2;
    }

    private String newline() {
        String dominant = reading.text().dominantEnding();
        return dominant != null ? dominant : "\n";
    }

    private String lines(int indent, String member) {
        return newline() + " ".repeat(indent + step()) + member + newline() + " ".repeat(indent);
    }

    private String position(int indent, String x, String y) {
        return "{" + newline() + " ".repeat(indent + step()) + "\"x\": " + x + "," + newline() + " ".repeat(indent + step()) + "\"y\": " + y + newline()
                + " ".repeat(indent) + "}";
    }

    /** A new member after the object's last, written as the file writes its members (FBL §6.3, json values). */
    private PlanResult insert(TreeValue container, String key, IntFunction<String> value) {
        if (container.entries().isEmpty()) {
            int indent = column(container.span().start()) + step();
            String text = newline() + " ".repeat(indent) + key + ": " + value.apply(indent) + newline() + " ".repeat(column(container.span().start()));
            return new PlanResult.Planned(
                    new Edit(List.of(new Splice(SpliceOperation.INSERT_ENTRY, container.span().start() + 1, container.span().start() + 1, text))));
        }
        return new PlanResult.Planned(new Edit(List.of(inserted(container.entries().get(container.entries().size() - 1), key, value))));
    }

    /** A new member after {@code last}, written as the file writes its members. */
    private Splice inserted(TreeEntry last, String key, IntFunction<String> value) {
        String inserted = last.lineSpan() != null
                ? "," + newline() + " ".repeat(last.indent()) + key + ": " + value.apply(last.indent())
                : ", " + key + ": " + value.apply(last.indent());
        return new Splice(SpliceOperation.INSERT_ENTRY, last.own().end(), last.own().end(), inserted);
    }

    private int column(int offset) {
        return offset - reading.text().lines().get(reading.text().lineIndexAt(offset)).start();
    }
}
