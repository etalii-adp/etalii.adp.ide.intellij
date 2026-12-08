package etalii.adp.fbl.registration;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import etalii.adp.fbl.Splice;
import etalii.adp.fbl.SpliceOperation;
import etalii.adp.fbl.document.RegistrationBlockDeclaration;
import etalii.adp.fbl.plan.ModelChange;
import etalii.adp.fbl.plan.Plan;
import etalii.adp.fbl.plan.SettingPosition;
import etalii.adp.fbl.text.BodyText;

/**
 * Writes a setting into a block of the registration that the binding declares (FBL 0.7 §8.1, §8.4): an entry
 * {@code <key>: <value>}, indented by two spaces, with the registration's line ending; the block created when it is
 * missing, after the nearest block before it in the order {@code layout:}, {@code identities:}, then the declared
 * blocks; and the entries of a block keyed by ids that name no element pruned in the same edit (FBL §8.5).
 */
final class DeclaredBlockWriter {

    private DeclaredBlockWriter() {
    }

    /**
     * @param knownIds the ids the reading has, or null when they are not known
     * @param members what the block stands for while it is absent, when the tool type's specification gives a list for it
     *     (DESL 0.2 §5.5): the first change then writes the whole list; null when it gives none
     */
    static List<Splice> plan(RegistrationDocument document, List<RegistrationBlockDeclaration> declarations, RegistrationBlockDeclaration declaration,
            ModelChange.Setting setting, Set<String> knownIds, List<BlockMember> members) {
        String name = declaration.name();
        RegistrationBlock block = document.block(name);
        if (block == null && members != null) {
            return whole(document, declarations, declaration, setting, members);
        }
        List<RegistrationEntry> stale = block == null || !declaration.keyedByIds() || knownIds == null
                ? List.of()
                : block.entries().stream().filter(entry -> !entry.key().equals(setting.key()) && !knownIds.contains(entry.key())).toList();
        List<Splice> splices = new ArrayList<>();
        for (RegistrationEntry entry : stale) {
            splices.add(new Splice(SpliceOperation.REMOVE_ENTRY, entry.line().start(), entry.line().end(), ""));
        }
        List<RegistrationEntry> kept = block == null ? List.of() : block.entries().stream().filter(entry -> !stale.contains(entry)).toList();
        RegistrationEntry existing = kept.stream().filter(entry -> entry.key().equals(setting.key())).findFirst().orElse(null);
        if (setting.position() != null && !declaration.kept()) {
            Plan.refuse("The entries of '" + name + "' stand in the order of their keys, so none is moved.");
        }
        if (setting.removeEntry()) {
            if (existing == null) {
                Plan.refuse("The block '" + name + "' has no entry '" + setting.key() + "'.");
            }
            if (kept.size() == 1) {
                splices.add(new Splice(SpliceOperation.REMOVE_CONTAINER, block.nameLine().start(), block.nameLine().end(), ""));
            }
            splices.add(new Splice(SpliceOperation.REMOVE_ENTRY, existing.line().start(), existing.line().end(), ""));
            return ordered(splices);
        }
        if (setting.value() != null) {
            checkValue(setting.value());
        }
        BodyText text = document.text();
        if (existing != null) {
            if (setting.rename() != null) {
                String rename = setting.rename();
                checkKey(rename);
                if (!rename.equals(existing.key()) && kept.stream().anyMatch(entry -> entry.key().equals(rename))) {
                    Plan.refuse("The block '" + name + "' has an entry '" + rename + "' already.");
                }
                if (!rename.equals(existing.key())) {
                    splices.add(new Splice(SpliceOperation.REPLACE_VALUE, existing.keySpan().start(), existing.keySpan().end(), rename));
                }
            }
            if (setting.position() != null) {
                List<RegistrationEntry> others = kept.stream().filter(entry -> entry != existing).toList();
                int at = place(others, setting.position(), block);
                String line = text.text(existing.line());
                if (setting.value() != null && !setting.value().equals(existing.value())) {
                    byte[] bytes = line.getBytes(UTF_8);
                    int start = existing.valueSpan().start() - existing.line().start();
                    int end = existing.valueSpan().end() - existing.line().start();
                    line = new String(bytes, 0, start, UTF_8) + setting.value() + new String(bytes, end, bytes.length - end, UTF_8);
                }
                splices.add(new Splice(SpliceOperation.REMOVE_ENTRY, existing.line().start(), existing.line().end(), ""));
                splices.add(new Splice(SpliceOperation.INSERT_ENTRY, at, at, line));
            } else if (setting.value() != null && !setting.value().equals(existing.value())) {
                splices.add(new Splice(SpliceOperation.REPLACE_VALUE, existing.valueSpan().start(), existing.valueSpan().end(), setting.value()));
            }
            return ordered(splices);
        }
        checkKey(setting.key());
        if (setting.rename() != null) {
            Plan.refuse("The block '" + name + "' has no entry '" + setting.key() + "' to rename.");
        }
        String added = setting.value();
        if (added == null) {
            Plan.refuse("A new entry of '" + name + "' needs a value.");
        }
        String indent = " ".repeat(kept.isEmpty() ? 2 : kept.get(0).indent());
        if (block == null) {
            int offset = createAt(document, declarations, name);
            String newline = text.newlineAt(Math.max(0, offset - 1), "\n");
            if (endless(text, offset)) {
                splices.add(new Splice(SpliceOperation.ENSURE_CONTAINER, offset, offset, newline + name + ":"));
                splices.add(new Splice(SpliceOperation.INSERT_ENTRY, offset, offset, newline + indent + setting.key() + ": " + added));
            } else {
                splices.add(new Splice(SpliceOperation.ENSURE_CONTAINER, offset, offset, name + ":" + newline));
                splices.add(new Splice(SpliceOperation.INSERT_ENTRY, offset, offset, indent + setting.key() + ": " + added + newline));
            }
            return splices;
        }
        int place;
        if (declaration.kept()) {
            place = place(kept, setting.position(), block);
        } else {
            RegistrationEntry next = kept.stream().filter(entry -> OpenRegistration.compareUtf8(entry.key(), setting.key()) > 0).findFirst().orElse(null);
            place = next != null ? next.line().start() : !kept.isEmpty() ? kept.get(kept.size() - 1).line().end() : block.nameLine().end();
        }
        String ending = text.newlineAt(Math.max(0, place - 1), "\n");
        splices.add(new Splice(SpliceOperation.INSERT_ENTRY, place, place,
                endless(text, place) ? ending + indent + setting.key() + ": " + added : indent + setting.key() + ": " + added + ending));
        return ordered(splices);
    }

    /** A value is one line of text, not empty, and holds no {@code ": "}, since an entry's key is everything before the last one (FBL 0.7 §8.1). */
    private static void checkValue(String value) {
        if (value.isEmpty()) {
            Plan.refuse("A setting's value cannot be empty.");
        }
        if (value.contains(": ")) {
            Plan.refuse("A setting's value cannot hold ': '.");
        }
        if (value.contains("\n") || value.contains("\r")) {
            Plan.refuse("A setting's value is one line.");
        }
    }

    private static void checkKey(String key) {
        if (key.isEmpty()) {
            Plan.refuse("A setting's key cannot be empty.");
        }
        if (key.contains("\n") || key.contains("\r")) {
            Plan.refuse("A setting's key is one line.");
        }
    }

    /**
     * The first change to a block that is absent while its list has members (DESL 0.2 §5.5, absent or complete): the
     * whole list with the change applied, as one {@code ensure-container} and one {@code insert-entry} per member, all at
     * the place the block is created (FBL 0.7 §8.4). A member the change names is changed where it stands; a new one
     * goes at its position, else last.
     */
    private static List<Splice> whole(RegistrationDocument document, List<RegistrationBlockDeclaration> declarations, RegistrationBlockDeclaration declaration,
            ModelChange.Setting setting, List<BlockMember> members) {
        String name = declaration.name();
        List<BlockMember> list = new ArrayList<>(members);
        int at = indexOfKey(list, setting.key());
        if (setting.position() != null && !declaration.kept()) {
            Plan.refuse("The entries of '" + name + "' stand in the order of their keys, so none is moved.");
        }
        if (setting.removeEntry()) {
            if (at < 0) {
                Plan.refuse("The block '" + name + "' has no entry '" + setting.key() + "'.");
            }
            list.remove(at);
        } else {
            if (setting.value() != null) {
                checkValue(setting.value());
            }
            if (at < 0) {
                checkKey(setting.key());
                if (setting.rename() != null) {
                    Plan.refuse("The block '" + name + "' has no entry '" + setting.key() + "' to rename.");
                }
                if (setting.value() == null) {
                    Plan.refuse("A new entry of '" + name + "' needs a value.");
                }
                list.add(new BlockMember(setting.key(), setting.value()));
                at = list.size() - 1;
            }
            String key = list.get(at).key();
            if (setting.rename() != null && !setting.rename().equals(key)) {
                String rename = setting.rename();
                checkKey(rename);
                if (list.stream().anyMatch(member -> member.key().equals(rename))) {
                    Plan.refuse("The block '" + name + "' has an entry '" + rename + "' already.");
                }
                key = rename;
            }
            BlockMember entry = new BlockMember(key, setting.value() != null ? setting.value() : list.get(at).value());
            list.set(at, entry);
            if (setting.position() != null) {
                list.remove(at);
                list.add(indexIn(list, setting.position()), entry);
            }
        }
        if (!declaration.kept()) {
            list.sort((a, b) -> OpenRegistration.compareUtf8(a.key(), b.key()));
        }
        if (list.isEmpty()) {
            return List.of();
        }
        BodyText text = document.text();
        int offset = createAt(document, declarations, name);
        String newline = text.newlineAt(Math.max(0, offset - 1), "\n");
        boolean atEnd = endless(text, offset);
        List<Splice> splices = new ArrayList<>();
        splices.add(new Splice(SpliceOperation.ENSURE_CONTAINER, offset, offset, atEnd ? newline + name + ":" : name + ":" + newline));
        for (BlockMember member : list) {
            String line = "  " + member.key() + ": " + member.value();
            splices.add(new Splice(SpliceOperation.INSERT_ENTRY, offset, offset, atEnd ? newline + line : line + newline));
        }
        return splices;
    }

    private static int indexOfKey(List<BlockMember> list, String key) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).key().equals(key)) {
                return i;
            }
        }
        return -1;
    }

    /** Where a position puts a member among {@code list} (FBL §11.2): at its index, after or before the member it names, else last. */
    private static int indexIn(List<BlockMember> list, SettingPosition position) {
        if (position.index() != null) {
            int index = position.index();
            return index >= 0 && index < list.size() ? index : list.size();
        }
        String key = position.after() != null ? position.after() : position.before();
        int at = indexOfKey(list, key);
        if (at < 0) {
            Plan.refuse("The position names '" + key + "', which is no entry of the block.");
        }
        return position.after() != null ? at + 1 : at;
    }

    /** Where an entry goes in a {@code kept} block among {@code others} (FBL 0.7 §8.4): at its position, else after the last entry. */
    private static int place(List<RegistrationEntry> others, SettingPosition position, RegistrationBlock block) {
        int last = others.isEmpty() ? block.nameLine().end() : others.get(others.size() - 1).line().end();
        if (position == null) {
            return last;
        }
        if (position.index() != null) {
            int index = position.index();
            return index >= 0 && index < others.size() ? others.get(index).line().start() : last;
        }
        if (position.after() != null) {
            return entry(others, position.after()).line().end();
        }
        return position.before() != null ? entry(others, position.before()).line().start() : last;
    }

    private static RegistrationEntry entry(List<RegistrationEntry> entries, String key) {
        RegistrationEntry entry = entries.stream().filter(candidate -> candidate.key().equals(key)).findFirst().orElse(null);
        if (entry == null) {
            Plan.refuse("The position names '" + key + "', which is no entry of the block.");
        }
        return entry;
    }

    /** Where a missing block is created (FBL 0.7 §8.4): after the nearest block before it in the order of blocks that exists, else after the headers. */
    private static int createAt(RegistrationDocument document, List<RegistrationBlockDeclaration> declarations, String name) {
        List<String> order = new ArrayList<>(List.of("layout", "identities"));
        declarations.forEach(declaration -> order.add(declaration.name()));
        for (int i = order.indexOf(name) - 1; i >= 0; i--) {
            RegistrationBlock before = document.block(order.get(i));
            if (before != null) {
                return before.span().end();
            }
        }
        return document.afterHeaders();
    }

    /** Whether {@code offset} is the end of a registration whose last line has no line ending. */
    private static boolean endless(BodyText text, int offset) {
        return offset == text.length() && offset > 0 && text.lines().get(text.lines().size() - 1).ending().isEmpty();
    }

    /** The splices in body order; at one offset an insertion before a removal that starts there (FBL §8.5). */
    private static List<Splice> ordered(List<Splice> splices) {
        List<Splice> ordered = new ArrayList<>(splices);
        // A stable sort by start, then end, keeps splices at one place in the order they were planned.
        ordered.sort(Comparator.comparingInt(Splice::start).thenComparingInt(Splice::end));
        return ordered;
    }
}
