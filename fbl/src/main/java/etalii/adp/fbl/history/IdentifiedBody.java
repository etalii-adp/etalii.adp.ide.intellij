package etalii.adp.fbl.history;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import etalii.adp.fbl.Edit;
import etalii.adp.fbl.FblElement;
import etalii.adp.fbl.FblModel;
import etalii.adp.fbl.FblOptions;
import etalii.adp.fbl.Splice;
import etalii.adp.fbl.document.FblBinding;
import etalii.adp.fbl.document.Rule;
import etalii.adp.fbl.plan.ModelChange;
import etalii.adp.fbl.plan.PlanResult;
import etalii.adp.fbl.registration.LegacyIdentity;
import etalii.adp.fbl.registration.LegacySidecar;
import etalii.adp.fbl.text.Span;

/**
 * An open body whose rules keep their ids beside it, in the legacy identities file (FBL 0.12 §8.6, §8.7), with that file:
 * every edit of the body writes the entries the edit changes in the same edit, and an undo or a redo takes both files back
 * together.
 *
 * <p><b>An entry moves with its key.</b> A key is computed from values of the body (a component's name, a link's two
 * ends), so an edit that changes those values changes the key, and the reading after it no longer finds the element's id
 * under it. Each element read after the edit is matched with the one it was before by the place of its entry: the entry's
 * start, moved by the bytes the edit's splices add or remove before it, is where the same entry starts now, unless a splice
 * that writes no text took the whole entry away. A matched element keeps its id, and its entry's key is replaced; an
 * element the edit took away has its entry pruned; an element no entry was before is the edit's own, and its entry is
 * added, with the id the add gives when it gives one. Those entries are steps of the edit's history.
 *
 * <p><b>An id first stored is no step of the history.</b> An element that was read without an entry, and that the edit
 * leaves where it was, has the id the reading gave it written with the edit, outside the file's history (FBL 0.12 §8.6),
 * so that undoing the edit does not take away the id the element is known by.
 */
public final class IdentifiedBody {

    /** What an edit did: the body's result, and the splices of the identities file that are a step of its history, empty when it wrote none. */
    public record IdentifiedEdit(PlanResult body, Edit identities) {
    }

    /** What an undo or a redo did: the body's result, and the splices of the identities file it wrote back. */
    public record IdentifiedUndo(UndoResult body, List<Splice> identities) {
    }

    /** For each edit that can be undone, and each that can be redone, whether it wrote the identities file. */
    private final ArrayDeque<Boolean> done = new ArrayDeque<>();
    private final ArrayDeque<Boolean> undone = new ArrayDeque<>();

    /** The {@code sidecar.kind} of every rule of the binding: the entries of any other kind are kept as written. */
    private final Set<String> kinds;

    private final OpenBody body;
    private final LegacySidecar identities;

    private IdentifiedBody(OpenBody body, LegacySidecar identities, Set<String> kinds) {
        this.body = body;
        this.identities = identities;
        this.kinds = kinds;
    }

    /** The body, read with the ids the identities file keeps. */
    public OpenBody body() {
        return body;
    }

    /** The legacy identities file the body's sidecar ids are kept in. */
    public LegacySidecar identities() {
        return identities;
    }

    /** The {@code sidecar.kind} of every rule of {@code binding}. */
    public static Set<String> kinds(FblBinding binding) {
        Set<String> kinds = new HashSet<>();
        for (Rule rule : binding.allRules()) {
            if (rule.id() != null && rule.id().sidecarKind() != null) {
                kinds.add(rule.id().sidecarKind());
            }
        }
        return kinds;
    }

    /** Opens {@code body} through {@code binding} with the ids {@code identities} keeps, the options' own identities replaced by them. */
    public static IdentifiedBody open(byte[] body, FblBinding binding, FblOptions options, LegacySidecar identities) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(binding, "binding");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(identities, "identities");
        return new IdentifiedBody(OpenBody.open(body, binding, options.withIdentities(identities.identities())), identities, kinds(binding));
    }

    /**
     * Plans and applies {@code change} to the body, and writes the identities file's entries it changes in the same edit:
     * the body's result, and the splices of the identities file that are a step of its history.
     */
    public IdentifiedEdit change(ModelChange change) {
        Objects.requireNonNull(change, "change");
        FblModel before = body.model();
        PlanResult result = body.change(change);
        if (!(result instanceof PlanResult.Planned planned) || planned.edit().splices().isEmpty()) {
            return new IdentifiedEdit(result, Edit.EMPTY);
        }
        List<LegacyIdentity> wanted = new ArrayList<>();
        List<LegacyIdentity> firstStored = new ArrayList<>();
        wanted(before, body.model(), planned.edit().splices(), change instanceof ModelChange.Add add ? add : null, wanted, firstStored);
        Edit written = Edit.EMPTY;
        if (identities.planIdentities(wanted, kinds) instanceof PlanResult.Planned changed) {
            identities.apply(changed.edit());
            written = changed.edit();
            if (!firstStored.isEmpty()) {
                List<LegacyIdentity> all = new ArrayList<>(wanted);
                all.addAll(firstStored);
                if (identities.planIdentities(all, kinds) instanceof PlanResult.Planned stored) {
                    identities.storeOutsideHistory(stored.edit());
                }
            }
        }
        body.identify(identities.identities());
        done.push(!written.splices().isEmpty());
        undone.clear();
        return new IdentifiedEdit(result, written);
    }

    /** Undoes the most recent edit of the body, and of the identities file when it wrote that too: the splices of each. */
    public IdentifiedUndo undo() {
        UndoResult result = body.undo();
        if (!(result instanceof UndoResult.Done)) {
            return new IdentifiedUndo(result, List.of());
        }
        boolean wrote = !done.isEmpty() && done.pop();
        undone.push(wrote);
        return new IdentifiedUndo(result, reidentified(wrote ? identities.undo() : null));
    }

    /** Redoes the most recently undone edit of the body, and of the identities file when it wrote that too. */
    public IdentifiedUndo redo() {
        UndoResult result = body.redo();
        if (!(result instanceof UndoResult.Done)) {
            return new IdentifiedUndo(result, List.of());
        }
        boolean wrote = !undone.isEmpty() && undone.pop();
        done.push(wrote);
        return new IdentifiedUndo(result, reidentified(wrote ? identities.redo() : null));
    }

    /** The identities file's splices of an undo or a redo, after the body is read again with the ids the file keeps now. */
    private List<Splice> reidentified(UndoResult result) {
        body.identify(identities.identities());
        return result instanceof UndoResult.Done written ? List.copyOf(written.splices()) : List.of();
    }

    /**
     * The entries the reading {@code after} the edit wants as steps of the edit, and those it stores for the first time: each
     * element of a rule with a sidecar id under its key, with the id of the element it was {@code before} the edit when it is
     * matched with one.
     */
    private static void wanted(FblModel before, FblModel after, List<Splice> splices, ModelChange.Add add, List<LegacyIdentity> wanted,
            List<LegacyIdentity> firstStored) {
        List<FblElement> kept = before.elements().stream().filter(element -> element.identityKey() != null && !takenAway(element.ownSpan(), splices)).toList();
        Set<FblElement> matched = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        String added = add != null ? add.id() : null;
        for (FblElement element : after.elements()) {
            String key = element.identityKey();
            if (key == null) {
                continue;
            }
            FblElement earlier = null;
            for (FblElement old : kept) {
                if (!matched.contains(old) && old.type().equals(element.type()) && moved(old.ownSpan().start(), splices) == element.ownSpan().start()) {
                    earlier = old;
                    break;
                }
            }
            if (earlier != null) {
                matched.add(earlier);
                (earlier.idIsStored() ? wanted : firstStored).add(new LegacyIdentity(earlier.id(), element.identityKind(), key));
                continue;
            }
            String id = added != null && element.type().equals(add.type()) ? added : element.id();
            if (id.equals(added)) {
                added = null;
            }
            wanted.add(new LegacyIdentity(id, element.identityKind(), key));
        }
    }

    /** Where the byte at {@code offset} is after {@code splices}: moved by every splice that ends at or before it. */
    private static int moved(int offset, List<Splice> splices) {
        int moved = offset;
        for (Splice splice : splices) {
            if (splice.end() <= offset) {
                moved += splice.text().getBytes(UTF_8).length - (splice.end() - splice.start());
            }
        }
        return moved;
    }

    /** Whether a splice that writes no text covers the whole of an entry: the entry is then taken away. */
    private static boolean takenAway(Span entry, List<Splice> splices) {
        return splices.stream().anyMatch(splice -> splice.text().isEmpty() && splice.start() <= entry.start() && splice.end() >= entry.end() && splice.end() > splice.start());
    }
}
