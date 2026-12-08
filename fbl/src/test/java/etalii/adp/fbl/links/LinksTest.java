package etalii.adp.fbl.links;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import etalii.adp.fbl.links.LinkWorkspace.HeldLink;
import etalii.adp.fbl.links.LinkWorkspace.IndexedDocument;
import etalii.adp.fbl.links.LinkWorkspace.IndexedElement;
import etalii.adp.fbl.links.LinkWorkspace.LinkFinding;

/** Links as FBL 0.23 §17 writes, resolves and reports them (etalii.adp spec 089), the counterparts of VS Code's links tests. */
class LinksTest {

    // ---- a link (FBL §17.1) ----

    @Test
    void theFourFormsOfTheSpecificationAreReadAndWrittenBack() {
        for (String text : List.of("$k3f9x2ma@provinces.yaml#nh.name=Noord-Holland", "$p0q7e2zd@release.tml#launch=Launch", "$m8c1u4wa@ideas.mm#ID_1723.text=v1.2 scope",
                "$k3f9x2ma@provinces.yaml")) {
            Link link = Link.parse(text);
            assertNotNull(link, text);
            assertEquals(text, link.text());
        }
        assertEquals(Link.toElement("k3f9x2ma", "provinces.yaml", "nh", "name", "Noord-Holland"), Link.parse("$k3f9x2ma@provinces.yaml#nh.name=Noord-Holland"));
    }

    @Test
    void theDotsAndEqualsSignsOfANameAreKept() {
        Link link = Link.parse("$a@b.yaml#x=1.5 = 3/2");
        assertEquals("1.5 = 3/2", link.cachedName());
        assertNull(link.element().nameProp());
    }

    @Test
    void whatWouldEndAPartIsEscapedAndReadBack() {
        Link link = Link.toElement("a.b", "a#b%.yaml", "x=y", "n@m", "50% off");
        assertEquals("$a%2Eb@a%23b%25.yaml#x%3Dy.n%40m=50%25 off", link.text());
        assertEquals(link, Link.parse(link.text()));
    }

    @Test
    void escapesAreReadInEitherCaseAndAsUtf8() {
        assertEquals("café.yaml", Link.parse("$a@caf%c3%A9.yaml").documentName());
    }

    @Test
    void aTextThatIsNotALinkIsNone() {
        for (String text : List.of("", "k3f9x2ma@provinces.yaml#ut", "$@provinces.yaml", "$k3f9x2ma@", "$k3f9x2ma", "$k3f9x2ma@provinces.yaml#", "$k3f9x2ma@provinces.yaml#nh.",
                "$k3f%9x@a.yaml", "$k3$f@a.yaml", "not a link", "$a@b\u0007.yaml")) {
            assertNull(Link.parse(text), text);
        }
    }

    @Test
    void anEmptyCachedNameIsAName() {
        Link link = Link.parse("$a@b.yaml#x=");
        assertEquals("", link.cachedName());
        assertEquals("$a@b.yaml#x=", link.text());
    }

    // ---- a new id (nanoid) ----

    @Test
    void aNewIdHasItsLengthAndOnlyItsAlphabetAndTwoDiffer() {
        for (int i = 0; i < 100; i++) {
            assertTrue(Ids.nanoid(Ids.BASE36, 8).matches("[0-9a-z]{8}"));
        }
        assertNotEquals(Ids.nanoid(), Ids.nanoid());
    }

    @Test
    void everyCharacterIsDrawn() {
        Set<Integer> seen = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            Ids.nanoid().codePoints().forEach(seen::add);
        }
        assertEquals(36, seen.size());
    }

    // ---- resolving a link (FBL §17.3, §17.6) ----

    private static IndexedDocument document(String path, String id, String... elements) {
        List<IndexedElement> indexed = new java.util.ArrayList<>();
        for (int i = 0; i < elements.length; i += 2) {
            indexed.add(new IndexedElement(elements[i], List.of(List.of("label", elements[i + 1]))));
        }
        return new IndexedDocument("/w/" + path, id, "label", indexed, List.of());
    }

    private static LinkWorkspace workspace() {
        return new LinkWorkspace("/w", List.of(
                document("a/plan.tml", "aaaaaaaa", "x", "Ex", "d", "One", "d", "Two"),
                document("b/plan.tml", "aaaaaaaa", "x", "Copy"),
                document("c/other.tml", "cccccccc", "y", "Why"),
                document("c/new.tml", null, "z", "Zed")));
    }

    @Test
    void aUniqueIdResolvesWhateverNameTheLinkHas() {
        LinkWorkspace.Resolved resolved = workspace().resolve("$cccccccc@old.tml#y.label=Old").resolved();
        assertEquals("/w/c/other.tml", resolved.path());
        assertEquals("$cccccccc@other.tml#y.label=Why", resolved.refreshed().text());
    }

    @Test
    void copiesWithOneIdAreToldApartByNameOrReported() {
        LinkFinding finding = workspace().resolve("$aaaaaaaa@plan.tml#x").finding();
        assertEquals(LinkWorkspace.AMBIGUOUS_DOCUMENT, finding.code());
        assertEquals("2 documents are 'plan.tml' with id 'aaaaaaaa': a/plan.tml, b/plan.tml.", finding.message());
        assertEquals(2, finding.candidates().size());
    }

    @Test
    void noDocumentWithoutAnIdIsATarget() {
        LinkFinding finding = workspace().resolve("$zzzzzzzz@new.tml#z").finding();
        assertEquals(LinkWorkspace.BROKEN_DOCUMENT, finding.code());
        assertEquals("No document 'new.tml' with id 'zzzzzzzz' is in the workspace.", finding.message());
    }

    @Test
    void aMissingAndADuplicatedElementAreReported() {
        LinkWorkspace w = workspace();
        LinkFinding gone = w.resolve("$cccccccc@other.tml#q=Gone").finding();
        assertEquals(LinkWorkspace.BROKEN_ELEMENT, gone.code());
        assertEquals("'Gone' is no longer in 'other.tml'.", gone.message());
        assertEquals("'q' is no longer in 'other.tml'.", w.resolve("$cccccccc@other.tml#q").finding().message());
        assertEquals(LinkWorkspace.BROKEN_DOCUMENT, w.resolve("$aaaaaaaa@missing.tml#d").finding().code());
        LinkWorkspace one = new LinkWorkspace("/w", List.of(document("a/plan.tml", "aaaaaaaa", "d", "One", "d", "Two")));
        LinkFinding twice = one.resolve("$aaaaaaaa@plan.tml#d").finding();
        assertEquals(LinkWorkspace.AMBIGUOUS_DOCUMENT, twice.code());
        assertEquals("'plan.tml' holds 2 elements with id 'd'.", twice.message());
    }

    @Test
    void aMalformedLinkIsReportedAsSuch() {
        LinkFinding finding = workspace().resolve("plan.tml#x").finding();
        assertEquals(LinkWorkspace.MALFORMED, finding.code());
        assertEquals("'plan.tml#x' is not a link.", finding.message());
    }

    @Test
    void aNamePropertyTheTargetHasNotIsReplacedAndAMissingNameFilledIn() {
        LinkWorkspace w = workspace();
        assertEquals("$cccccccc@other.tml#y.label=Why", w.resolve("$cccccccc@other.tml#y.text=Why").resolved().refreshed().text());
        assertEquals("$cccccccc@other.tml#y=Why", w.resolve("$cccccccc@other.tml#y").resolved().refreshed().text());
        assertEquals("$cccccccc@other.tml", w.resolve("$cccccccc@x.tml").resolved().refreshed().text());
    }

    // ---- backlinks (FBL §17.5) ----

    @Test
    void backlinksAreTheLinksThatResolveToTheElementAndADeleteBreaksThem() {
        LinkWorkspace w = workspace();
        IndexedDocument map = document("d/map.tml", "dddddddd", "m", "Em");
        w.put(new IndexedDocument(map.path(), map.documentId(), map.nameProperty(), map.elements(), List.of(
                new HeldLink("m", "$cccccccc@other.tml#y=Why"),
                new HeldLink("n", "$cccccccc@renamed.tml#y=Why"),
                new HeldLink("o", "$cccccccc@other.tml#gone"))));
        assertEquals(List.of("m", "n"), w.backlinks("/w/c/other.tml", "y").stream().map(LinkWorkspace.Backlink::holder).toList());
        assertEquals(2, w.brokenByDeleting("/w/c/other.tml", List.of("y")));
        w.remove("/w/d/map.tml");
        assertEquals(List.of(), w.backlinks("/w/c/other.tml", "y"));
    }
}
