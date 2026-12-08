package etalii.adp.fbl.document;

import java.util.List;
import java.util.stream.Stream;

/**
 * One binding (FBL §3): how one format maps to a language's model.
 *
 * @param title the binding's title, or null
 * @param plugin null for a declared reader; the plugin otherwise (FBL §11)
 * @param readOnly null when the body may be written; the reason (possibly empty) when it is read-only
 * @param header the body's header, or null
 * @param comment the comment marker of a lines or blocks body, or null
 * @param template the binding's template, or null
 * @param documentId where a body holds its document id (FBL 0.23 §17.2), or null
 */
public record FblBinding(
        String name,
        String title,
        Claims claims,
        BodySettings body,
        PluginReader plugin,
        String readOnly,
        TextDefaults text,
        HeaderSettings header,
        String comment,
        boolean reportUnmatched,
        List<BlockRule> blocks,
        List<SectionRule> sections,
        List<Rule> elements,
        List<Rule> relations,
        RegistrationSettings registration,
        TemplateSettings template,
        DocumentIdSlot documentId) {

    public FblBinding {
        blocks = List.copyOf(blocks);
        sections = List.copyOf(sections);
        elements = List.copyOf(elements);
        relations = List.copyOf(relations);
    }

    /** A binding without a document id (FBL 0.23 §17.2). */
    public FblBinding(String name, String title, Claims claims, BodySettings body, PluginReader plugin, String readOnly, TextDefaults text,
            HeaderSettings header, String comment, boolean reportUnmatched, List<BlockRule> blocks, List<SectionRule> sections, List<Rule> elements,
            List<Rule> relations, RegistrationSettings registration, TemplateSettings template) {
        this(name, title, claims, body, plugin, readOnly, text, header, comment, reportUnmatched, blocks, sections, elements, relations, registration, template, null);
    }

    /** A binding without sections: of any family but bullets. */
    public FblBinding(String name, String title, Claims claims, BodySettings body, PluginReader plugin, String readOnly, TextDefaults text,
            HeaderSettings header, String comment, boolean reportUnmatched, List<BlockRule> blocks, List<Rule> elements, List<Rule> relations,
            RegistrationSettings registration, TemplateSettings template) {
        this(name, title, claims, body, plugin, readOnly, text, header, comment, reportUnmatched, blocks, List.of(), elements, relations, registration, template);
    }

    /**
     * The binding as the reading of {@code origin} sees it (FBL 0.10 §5.1, §8.2): only the rules whose {@code origins}
     * admit it, a rule without {@code origins} being every reading's, and the resource capture
     * {@code registration.resource} gives that origin. Null, a reading that names no origin, sees every rule and the
     * binding's one {@code capture}, as before 0.10.
     */
    public FblBinding forOrigin(String origin) {
        if (origin == null) {
            return this;
        }
        return new FblBinding(name, title, claims, body, plugin, readOnly, text, header, comment, reportUnmatched, blocks, sections,
                elements.stream().filter(rule -> rule.admits(origin)).toList(), relations.stream().filter(rule -> rule.admits(origin)).toList(),
                registration.forOrigin(origin), template, documentId);
    }

    /** Elements before relations, in binding order: the order rules are offered an entry (FBL §5.1). */
    public List<Rule> allRules() {
        return Stream.concat(elements.stream(), relations.stream()).toList();
    }

    /** The rule of that name, or null. */
    public Rule findRule(String ruleName) {
        return allRules().stream().filter(r -> r.name().equals(ruleName)).findFirst().orElse(null);
    }

    /** The block rule of that name, or null. */
    public BlockRule findBlock(String blockName) {
        return blocks.stream().filter(b -> b.name().equals(blockName)).findFirst().orElse(null);
    }
}
