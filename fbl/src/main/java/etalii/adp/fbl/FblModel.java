package etalii.adp.fbl;

import java.util.List;

/**
 * What reading a body gives: its elements and relations in document order, its findings, the views
 * a blocks body defines (FBL §4.7) and the resources it holds (FBL §8.2), each in document order,
 * the document id it holds (FBL 0.23 §17.2), or null when it holds none, and the name of the view a grammar body's
 * reading shows (FBL 0.11 §4.9), or null when it shows none.
 */
public record FblModel(List<FblElement> elements, List<Finding> findings, boolean unreadable, List<FblView> views, List<String> resources,
        String documentId, String selectedView) {

    public static final FblModel EMPTY = new FblModel(List.of(), List.of(), false);

    public FblModel {
        elements = List.copyOf(elements);
        findings = List.copyOf(findings);
        views = List.copyOf(views);
        resources = List.copyOf(resources);
    }

    public FblModel(List<FblElement> elements, List<Finding> findings, boolean unreadable) {
        this(elements, findings, unreadable, List.of(), List.of());
    }

    public FblModel(List<FblElement> elements, List<Finding> findings, boolean unreadable, List<FblView> views, List<String> resources) {
        this(elements, findings, unreadable, views, resources, null);
    }

    public FblModel(List<FblElement> elements, List<Finding> findings, boolean unreadable, List<FblView> views, List<String> resources,
            String documentId) {
        this(elements, findings, unreadable, views, resources, documentId, null);
    }

    public List<FblElement> nodes() {
        return elements.stream().filter(e -> !e.isRelation()).toList();
    }

    public List<FblElement> relations() {
        return elements.stream().filter(FblElement::isRelation).toList();
    }

    /** The element or relation of that id, or null. */
    public FblElement find(String id) {
        return elements.stream().filter(e -> e.id().equals(id)).findFirst().orElse(null);
    }

    /** Whether a registration's {@code view} header names no view of a body that has views, so that the reading shows none (FBL 0.11 §9.3). */
    public boolean showsNoView(String header) {
        return header != null && !views.isEmpty() && selectView(header) == null;
    }

    /**
     * The view a registration's {@code view} header selects (FBL §9.3): the one of that name, ignoring
     * case; without the header, the first in document order; null when there is none.
     */
    public FblView selectView(String header) {
        return views.stream().filter(v -> header == null || v.name().equalsIgnoreCase(header)).findFirst().orElse(null);
    }
}
