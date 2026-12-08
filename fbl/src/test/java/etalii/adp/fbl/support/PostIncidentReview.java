package etalii.adp.fbl.support;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import etalii.adp.fbl.FblElement;
import etalii.adp.fbl.FblModel;
import etalii.adp.fbl.plan.ModelChange;

/**
 * A test stand-in for the post-incident review designer's numbering (DESL 0.2 §5.3.5), which FBL does not know: the
 * first edit that writes a review numbers every entry, factor and action written with the placeholder {@code NEW}, the
 * next of its kind in reading order after the mark and every number the review holds, and sets the mark line to the last
 * number given of each kind; an add that brings its own number moves the mark too. The designer does this in its tool
 * layer, so a fixture of the review states the bytes it comes to; this class is the part of the designer the runner needs
 * to plan them, the way {@link HierarchicalRequirement} is the requirement designer's.
 */
public final class PostIncidentReview {

    /** The types the review numbers, by the prefix of their number and the mark attribute that keeps the last one. */
    private record Kind(String type, String prefix, String mark) {
    }

    private static final List<Kind> KINDS = List.of(
            new Kind("Entry", "E-", "lastEntry"),
            new Kind("Factor", "F-", "lastFactor"),
            new Kind("Action", "A-", "lastAction"));

    private static final String MARKS = "Marks";

    /** The number written at the start of an item: after its marker and, for an action, its checkbox. */
    private static final Pattern WRITTEN_ID = Pattern.compile("^[ \\t]*[-*+][ \\t]+(?:\\[[ xX]\\][ \\t]+)?(\\S+)");

    private static final Pattern NUMBER = Pattern.compile("^[A-Z]-(\\d+)$");

    private PostIncidentReview() {
    }

    /** Whether the binding under test is the post-incident review designer's. */
    public static boolean isPostIncidentReview(String bindingReference) {
        String file = bindingReference.substring(0, bindingReference.lastIndexOf('#'));
        return file.endsWith("post-incident-review.fbl");
    }

    /**
     * The changes an edit makes before its own: a set of the id of every placeholder, and of the marks a number was given
     * for (or an add of the mark line when there is none). Empty when the edit numbers nothing.
     */
    public static List<ModelChange> numbering(FblModel model, byte[] bytes, List<ModelChange> changes) {
        String[] lines = new String(bytes, UTF_8).split("\n", -1);
        FblElement marks = model.elements().stream().filter(element -> element.type().equals(MARKS)).findFirst().orElse(null);
        List<ModelChange> numbered = new ArrayList<>();
        Map<String, Object> update = new LinkedHashMap<>();
        for (Kind kind : KINDS) {
            int highest = marks == null ? 0 : numberOf(marks.attributes().get(kind.mark()));
            List<FblElement> placeholders = new ArrayList<>();
            for (FblElement element : model.elements()) {
                if (!element.type().equals(kind.type())) {
                    continue;
                }
                String line = element.line() > 0 && element.line() <= lines.length ? lines[element.line() - 1] : "";
                Matcher matcher = WRITTEN_ID.matcher(line);
                String written = matcher.find() ? matcher.group(1) : element.id();
                if (written.equals(kind.prefix() + "NEW")) {
                    placeholders.add(element);
                } else {
                    highest = Math.max(highest, numberOf(written));
                }
            }
            int last = highest;
            for (FblElement placeholder : placeholders) {
                last++;
                numbered.add(new ModelChange.Set(placeholder.id(), Map.of("id", counter(kind, last))));
            }
            for (ModelChange change : changes) {
                if (change instanceof ModelChange.Add add && add.type().equals(kind.type()) && add.id() != null) {
                    last = Math.max(last, numberOf(add.id()));
                }
            }
            Object mark = marks == null ? null : marks.attributes().get(kind.mark());
            if (last > 0 && last > numberOf(mark)) {
                update.put(kind.mark(), counter(kind, last));
            }
        }
        if (!update.isEmpty()) {
            numbered.add(0, marks == null ? new ModelChange.Add(MARKS, null, update) : new ModelChange.Set(marks.id(), update));
        }
        return numbered;
    }

    private static String counter(Kind kind, int number) {
        return kind.prefix() + String.format("%04d", number);
    }

    private static int numberOf(Object id) {
        if (!(id instanceof String text)) {
            return 0;
        }
        Matcher matcher = NUMBER.matcher(text);
        return matcher.matches() ? Integer.parseInt(matcher.group(1)) : 0;
    }
}
