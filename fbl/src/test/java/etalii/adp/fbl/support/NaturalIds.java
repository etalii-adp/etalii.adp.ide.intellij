package etalii.adp.fbl.support;

import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import etalii.adp.fbl.IdRequest;

/**
 * The DISL id derivations the conformance fixtures name their elements by, standing in for DISL,
 * which this library does not implement. Each mirrors the {@code persistence.ids} of the
 * specification in etalii-adp/etalii.adp {@code definitions/diagrams/}: natural ids with the
 * type's prefix (databricks-job.dis, databricks-pipeline.dis, causal-loop-diagram.dis, whose
 * keys are a variable's name, a link's cause and effect names and a loop's identifier). The counterpart of standalone's
 * {@code Support/NaturalIds.cs}; it lives in test code because it names bindings.
 */
public final class NaturalIds {

    private NaturalIds() {
    }

    /**
     * The id strategy of one binding, by the binding's name: the derived id of an entry, or null
     * to address it by its place.
     */
    public static Function<IdRequest, String> forBinding(String binding) {
        return request -> switch (binding) {
            // The fixture's and Turtle's (FBL 0.15): a number is no name, so a place is added to it, and a triple is its parts.
            case "triples" -> switch (request.rule()) {
                case "prefix", "sparql-prefix" -> "prefix:" + attribute(request, "name");
                default -> "triple:" + attribute(request, "s") + "|" + attribute(request, "p") + "|" + attribute(request, "o");
            };
            case "ordinals" -> switch (request.rule()) {
                case "node" -> "n" + attribute(request, "number") + "@" + request.line();
                case "cell" -> "c" + attribute(request, "number") + "@" + request.line();
                default -> null;
            };
            case "cld" -> switch (request.rule()) {
                case "variable" -> "variable:" + attribute(request, "name");
                case "link" -> "link:" + attribute(request, "causeName") + "|" + attribute(request, "effectName");
                case "loop" -> "loop:" + attribute(request, "identifier");
                default -> null;
            };
            case "job" -> switch (request.rule()) {
                case "task" -> "task:" + attribute(request, "key");
                case "cluster" -> "cluster:" + attribute(request, "key");
                case "dependency" -> "edge:" + text(unprefixed(request.source())) + "->" + text(unprefixed(request.target()));
                default -> null;
            };
            case "settings" -> switch (request.rule()) {
                case "pipeline" -> "pipeline";
                case "library" -> "library:" + attribute(request, "path");
                default -> null;
            };
            // The one binding the bundle, job and pipeline readings of a Databricks file share (FBL 0.10), named as the
            // fixtures name them, which are the standalone module's ids: the job reading's diagram is the job itself.
            case "configuration" -> switch (request.rule()) {
                case "bundle" -> "bundle";
                case "jobResource", "pipelineResource" -> "resource:" + attribute(request, "resourceKind") + "/" + attribute(request, "key");
                case "target" -> "target:" + attribute(request, "name");
                case "job" -> "job";
                case "task" -> "task:" + attribute(request, "key");
                case "cluster" -> "cluster:" + attribute(request, "key");
                case "dependency" -> "edge:" + text(unprefixed(request.source())) + "->" + text(unprefixed(request.target()));
                case "pipeline", "settings" -> "pipeline";
                case "notebookLibrary", "fileLibrary", "globLibrary", "settingsLibrary" -> "library:" + attribute(request, "path");
                default -> null;
            };
            case "freeplane" -> switch (request.rule()) {
                case "branch" -> "branch:" + text(request.source()) + "->" + text(request.target());
                default -> null;
            };
            // The agent activity diagram (DISL 0.4, persistence.view.bind): the root is the diagram, and a
            // locked position and a group state are view data, keyed by the element they name.
            case "aad" -> switch (request.rule()) {
                case "diagram" -> "diagram";
                case "placement" -> "pinned:" + attribute(request, "element");
                case "group" -> "groups:" + attribute(request, "element") + "#" + attribute(request, "group");
                default -> null;
            };
            // The C4 types (c4-*.dis persistence.ids): a relationship and an interaction have no identifier in the DSL, so
            // their ids are their ends as written and their line.
            case "workspace" -> switch (request.rule()) {
                case "relationship" -> attribute(request, "from") + "->" + attribute(request, "to") + "@" + request.line();
                case "interaction" -> "interaction:" + attribute(request, "from") + "->" + attribute(request, "to") + "@" + request.line();
                default -> null;
            };
            // The value stream map (value-stream-map.dis, persistence.ids): the root is the diagram, a vocabulary
            // entry is named by its name, and a flow, alternative or rework by its ends.
            case "vsm" -> switch (request.rule()) {
                case "diagram" -> "diagram";
                case "activity" -> "activity:" + attribute(request, "name");
                case "practice" -> "practice:" + attribute(request, "name");
                case "currentFlow", "futureFlow", "currentAlternative", "futureAlternative" -> "flow:" + text(request.source()) + "->" + text(request.target());
                case "currentRework", "futureRework" -> "rework:" + text(request.source()) + "->" + text(request.target());
                default -> null;
            };
            case "openslo", "folder" -> openSloId(request);
            default -> null;
        };
    }

    /**
     * The SLO map (openslo-slo.dis, persistence.ids): a document's object by its kind and name, an inline object by its
     * owner's id and its own, an objective by its owner's and its place, and a document of no kind the map draws by its line.
     */
    private static String openSloId(IdRequest request) {
        if (request.rule().equals("objective")) {
            return text(request.parentId()) + "/objective:" + (request.positionInSlot() + 1);
        }
        if (request.rule().equals("other")) {
            return "document@" + request.line();
        }
        String own = text(request.type()) + ":" + attribute(request, "name");
        return request.rule().startsWith("inline") && request.parentId() != null ? request.parentId() + "/" + own : own;
    }

    /**
     * The attributes a binding's tool type gives a date or date-time type, as {@code rule.attribute}, which FBL section 6.3
     * asks of the host: read here, as the ids are, from the specifications in etalii.adp.
     */
    public static Set<String> timeAttributes(String binding) {
        return switch (binding) {
            case "aad" -> Set.of("task.updated", "pullRequest.updated");
            default -> Set.of();
        };
    }

    /**
     * The defaults a binding's tool type gives the attributes of a new element, which a host fills in before the add
     * reaches the binding: read here, as the ids are, from the specifications in etalii.adp. The value stream map's
     * trigger and outcome take their key, role, from them (value-stream-map.dis, FBL 0.14 section 6.2).
     */
    public static Map<String, Object> addDefaults(String binding, String type) {
        if (!binding.equals("vsm")) {
            return Map.of();
        }
        return switch (type) {
            case "Trigger" -> Map.of("role", "trigger");
            case "Outcome" -> Map.of("role", "outcome");
            default -> Map.of();
        };
    }

    /** Whether a binding's tool type keeps DISL's default deletion policy, which clears the references to a removed element. */
    public static boolean unsetsReferences(String binding) {
        return binding.equals("aad");
    }

    /** An attribute's value as text, empty when the request has none or it is null. */
    private static String attribute(IdRequest request, String name) {
        Object value = request.attributes().get(name);
        return switch (value) {
            case null -> "";
            case String string -> string;
            // The source writes a boolean with a capital, and a whole number held as a double without a fraction.
            case Boolean flag -> flag ? "True" : "False";
            case Double number when number == Math.rint(number) && Math.abs(number) < 1e15 -> Long.toString(number.longValue());
            default -> value.toString();
        };
    }

    /** The id without its type prefix: everything after the first colon, or all of it when it has none. */
    private static String unprefixed(String id) {
        return id == null ? null : id.substring(id.indexOf(':') + 1);
    }

    /** An absent end is written as nothing, as the source's string interpolation writes it. */
    private static String text(String value) {
        return value == null ? "" : value;
    }
}
