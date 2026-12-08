package etalii.adp.fbl.links;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * The index of one workspace root's documents, each as its tool type reads it, and a link resolved against it (FBL 0.23
 * §17.3 to §17.6). The host supplies the documents; paths are kept as it gives them, with forward slashes, and compared
 * as text.
 */
public final class LinkWorkspace {

    /** The codes of a link's findings (FBL §17.6). */
    public static final String MALFORMED = "link.malformed";
    public static final String BROKEN_DOCUMENT = "link.broken-document";
    public static final String BROKEN_ELEMENT = "link.broken-element";
    public static final String AMBIGUOUS_DOCUMENT = "link.ambiguous-document";

    /**
     * An element of a document that can be linked to.
     *
     * @param id its id
     * @param attributes its attributes of a text type, in declaration order, each a name and a value
     */
    public record IndexedElement(String id, List<List<String>> attributes) {

        public IndexedElement {
            attributes = List.copyOf(attributes);
        }

        /** The value of the attribute {@code name}, or null. */
        public String attribute(String name) {
            return attributes.stream().filter(pair -> pair.get(0).equals(name)).map(pair -> pair.get(1)).findFirst().orElse(null);
        }
    }

    /**
     * A link a document holds.
     *
     * @param holder the element or value of it that holds the link, as its tool type names that
     * @param text the link as written
     */
    public record HeldLink(String holder, String text) {
    }

    /**
     * One document of the workspace as the index sees it (FBL §17.3).
     *
     * @param path its path
     * @param documentId its document id; null for a body that holds none yet, which nothing resolves to until it is given one
     * @param nameProperty the attribute its tool type names an element by (DISL's and DESL's {@code linkable}); null to use an
     *     element's first attribute
     * @param elements its elements that can be linked to, in document order; two with one id are both kept, as a body may hold them
     * @param links the links it holds
     */
    public record IndexedDocument(String path, String documentId, String nameProperty, List<IndexedElement> elements, List<HeldLink> links) {

        public IndexedDocument {
            elements = List.copyOf(elements);
            links = List.copyOf(links);
        }
    }

    /**
     * A link that resolved.
     *
     * @param link the link as read
     * @param path its target document
     * @param element for a link to an element, that element; else null
     * @param refreshed the link as load-time validation writes it (FBL §17.4, step 4); equal to what was read when nothing differs
     */
    public record Resolved(Link link, String path, IndexedElement element, Link refreshed) {
    }

    /**
     * A link's finding (FBL §17.6).
     *
     * @param code one of the codes above
     * @param message what it says
     * @param candidates for {@code link.ambiguous-document}, the documents to choose from, by path
     * @param link the link as it was read, for every finding but {@code link.malformed}; else null
     */
    public record LinkFinding(String code, String message, List<String> candidates, Link link) {

        public LinkFinding {
            candidates = List.copyOf(candidates);
        }
    }

    /** A link resolved, or its finding: exactly one of the two is not null. */
    public record Resolution(Resolved resolved, LinkFinding finding) {

        static Resolution of(Resolved resolved) {
            return new Resolution(resolved, null);
        }

        static Resolution of(LinkFinding finding) {
            return new Resolution(null, finding);
        }
    }

    /**
     * A link, in some document of the workspace, that resolves to an element (FBL §17.5).
     *
     * @param path the consuming document
     * @param holder the element or value of it that holds the link
     * @param link the link
     */
    public record Backlink(String path, String holder, Link link) {
    }

    private static final Comparator<IndexedDocument> BY_PATH = Comparator.comparing(IndexedDocument::path);

    private final String root;
    private List<IndexedDocument> documents;

    public LinkWorkspace(String root, List<IndexedDocument> documents) {
        this.root = root;
        this.documents = documents.stream().sorted(BY_PATH).toList();
    }

    public String root() {
        return root;
    }

    /** The documents, in path order. */
    public List<IndexedDocument> documents() {
        return documents;
    }

    /** The document at {@code path}, or null. */
    public IndexedDocument document(String path) {
        return documents.stream().filter(d -> d.path().equals(path)).findFirst().orElse(null);
    }

    /** Replaces the document at its path, or adds it: a document read again after it changed. */
    public void put(IndexedDocument document) {
        List<IndexedDocument> next = new ArrayList<>(documents.stream().filter(d -> !d.path().equals(document.path())).toList());
        next.add(document);
        documents = next.stream().sorted(BY_PATH).toList();
    }

    /** Takes the document at {@code path} out of the index: a file deleted, or moved out of the workspace. */
    public void remove(String path) {
        documents = documents.stream().filter(d -> !d.path().equals(path)).toList();
    }

    /** A path as a finding names it: relative to the workspace's root. */
    public String display(String path) {
        String prefix = root.endsWith("/") ? root : root + "/";
        return path.startsWith(prefix) ? path.substring(prefix.length()) : path;
    }

    /** A path's file name, with its extension and without its folder. */
    public static String fileNameOf(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    /**
     * Resolves the link {@code text} (FBL §17.3): parsed; the target document by its id, else by its file name among the
     * documents of that id or, when none has it, among all that have an id; then the target element by its id.
     */
    public Resolution resolve(String text) {
        Link link = Link.parse(text);
        if (link == null) {
            return Resolution.of(new LinkFinding(MALFORMED, "'" + text + "' is not a link.", List.of(), null));
        }
        List<IndexedDocument> withId = documents.stream().filter(d -> link.documentId().equals(d.documentId())).toList();
        IndexedDocument target;
        if (withId.size() == 1) {
            target = withId.get(0);
        } else {
            List<IndexedDocument> pool = withId.isEmpty() ? documents.stream().filter(d -> d.documentId() != null).toList() : withId;
            List<IndexedDocument> named = pool.stream().filter(d -> fileNameOf(d.path()).equals(link.documentName())).toList();
            if (named.isEmpty()) {
                return Resolution.of(new LinkFinding(BROKEN_DOCUMENT,
                        "No document '" + link.documentName() + "' with id '" + link.documentId() + "' is in the workspace.", List.of(), link));
            }
            if (named.size() > 1) {
                List<String> candidates = named.stream().map(IndexedDocument::path).toList();
                return Resolution.of(new LinkFinding(AMBIGUOUS_DOCUMENT, candidates.size() + " documents are '" + link.documentName() + "' with id '"
                        + link.documentId() + "': " + String.join(", ", candidates.stream().map(this::display).toList()) + ".", candidates, link));
            }
            target = named.get(0);
        }
        String documentId = target.documentId() == null ? "" : target.documentId();
        Link.ElementPart part = link.element();
        if (part == null) {
            return Resolution.of(new Resolved(link, target.path(), null, Link.toDocument(documentId, fileNameOf(target.path()))));
        }
        List<IndexedElement> holders = target.elements().stream().filter(e -> e.id().equals(part.id())).toList();
        if (holders.isEmpty()) {
            return Resolution.of(new LinkFinding(BROKEN_ELEMENT, "'" + (part.name() != null ? part.name() : part.id()) + "' is no longer in '"
                    + fileNameOf(target.path()) + "'.", List.of(), link));
        }
        if (holders.size() > 1) {
            return Resolution.of(new LinkFinding(AMBIGUOUS_DOCUMENT, "'" + fileNameOf(target.path()) + "' holds " + holders.size() + " elements with id '"
                    + part.id() + "'.", List.of(target.path()), link));
        }
        IndexedElement element = holders.get(0);
        String[] named = nameOf(target, element, part.nameProp());
        return Resolution.of(new Resolved(link, target.path(), element, Link.toElement(documentId, fileNameOf(target.path()), part.id(), named[0], named[1])));
    }

    /**
     * What names {@code element} of {@code document}: the value of {@code nameProp} when the element has that attribute,
     * else of the type's name property, else of its first attribute; and the attribute that was used, null for the
     * type's own. A name property that names no attribute is replaced by the one used in its place (FBL §17.4).
     */
    private static String[] nameOf(IndexedDocument document, IndexedElement element, String nameProp) {
        if (nameProp != null) {
            String value = element.attribute(nameProp);
            if (value != null) {
                return new String[] {nameProp, value};
            }
        }
        String own = document.nameProperty() != null ? element.attribute(document.nameProperty())
                : element.attributes().isEmpty() ? null : element.attributes().get(0).get(1);
        return new String[] {nameProp != null ? document.nameProperty() : null, own == null ? "" : own};
    }

    /**
     * The backlinks of the element {@code elementId} of the document at {@code path} (FBL §17.5): every link of the
     * workspace that resolves to it, in path order and then in the order each document holds them. Computed, never stored.
     */
    public List<Backlink> backlinks(String path, String elementId) {
        List<Backlink> backlinks = new ArrayList<>();
        for (IndexedDocument document : documents) {
            for (HeldLink held : document.links()) {
                Resolved resolved = resolve(held.text()).resolved();
                if (resolved != null && resolved.path().equals(path) && resolved.link().element() != null
                        && Objects.equals(resolved.link().element().id(), elementId)) {
                    backlinks.add(new Backlink(document.path(), held.holder(), resolved.link()));
                }
            }
        }
        return backlinks;
    }

    /** How many links of the workspace a delete of these elements of the document at {@code path} breaks (FBL §17.5). */
    public int brokenByDeleting(String path, List<String> elementIds) {
        return elementIds.stream().mapToInt(id -> backlinks(path, id).size()).sum();
    }
}
