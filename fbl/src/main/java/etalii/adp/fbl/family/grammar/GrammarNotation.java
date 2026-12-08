package etalii.adp.fbl.family.grammar;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The notation a binding's grammar is written in (FBL 0.9 §4.9): ATD's grammar notation (ATD §4.1), whose terminals use
 * the regular expressions of ATD §3.5, and imports only from grammar files beside the FBL document. What a grammar
 * uses outside it is a problem the binding is refused for.
 */
final class GrammarNotation {

    private static final String ADMITTED_ESCAPES = "dDsSwWtnr\\";

    private static final Pattern TOKEN = Pattern.compile("(?:(?<comment>//[^\\n]*)|(?<string>\"(?:[^\"\\\\\\n]|\\\\.)*\"(?<stringflags>[a-z]*))"
            + "|(?<regexp>/(?![/*])(?:[^/\\\\\\n]|\\\\.)+/(?<regexpflags>[a-z]*))|(?<directive>%[a-z]+)|(?<word>[?!_]?[A-Za-z_][A-Za-z0-9_]*(?:\\.[0-9]+)?)"
            + "|(?<range>\\.\\.)|(?<punctuation>->|[:|()\\[\\]{}?*+~.,])|(?<newline>\\n)|(?<space>[ \\t\\r]+))", Pattern.DOTALL);

    private static final Pattern IMPORT_HEAD = Pattern.compile("^\\.([a-z_]+)\\s*\\(");

    private static final Pattern IMPORT_TARGET = Pattern.compile("%import\\s+\\.([a-z_]+)\\s*\\(");

    private static final Pattern HEAD = Pattern.compile("^([?!_]?)([A-Za-z_][A-Za-z0-9_]*)(\\.[0-9]+)?$");

    private static final Pattern RULE_HEAD = Pattern.compile("^[?!]?([a-z_][a-z0-9_]*)(?:\\.[0-9]+)?[ \\t]*:", Pattern.MULTILINE | Pattern.UNIX_LINES);

    private static final Pattern IMPORTED_NAMES = Pattern.compile("%import\\s+\\.[a-z_]+\\s*\\(([^)]*)\\)");

    private GrammarNotation() {
    }

    /** What {@code text} uses outside ATD's grammar notation, each a sentence that starts with its line; empty when nothing. */
    static List<String> problems(String text, Collection<String> importable) {
        List<String> problems = new ArrayList<>();
        int line = 1;
        boolean atLineStart = true;
        int position = 0;
        Matcher match = TOKEN.matcher(text);
        while (position < text.length()) {
            match.region(position, text.length());
            if (!match.lookingAt()) {
                problems.add("line " + line + ": '" + text.charAt(position) + "' is not ATD grammar notation.");
                position++;
                continue;
            }
            String value = match.group();
            String where = "line " + line;
            if (match.group("string") != null) {
                String flags = match.group("stringflags");
                if (!flags.isEmpty() && !flags.equals("i")) {
                    problems.add(where + ": the string flag '" + flags + "' of " + value + " is not admitted; only 'i' is (ATD §4.1).");
                } else if (flags.equals("i") && !value.chars().allMatch(c -> c < 0x80)) {
                    problems.add(where + ": " + value + " is matched in any case and holds a character outside ASCII (ATD §4.1).");
                }
            }
            if (match.group("regexp") != null) {
                String flags = match.group("regexpflags");
                if (!flags.isEmpty()) {
                    problems.add(where + ": the flag '" + flags + "' of " + value + " is not admitted (ATD §4.1).");
                }
                String body = value.substring(1, value.length() - flags.length() - 1);
                for (String problem : regexProblems(body)) {
                    problems.add(where + ": the terminal " + value + " uses " + problem + ", outside the subset of ATD §3.5.");
                }
            }
            int end = match.end();
            if (match.group("directive") != null) {
                checkDirective(text, value, end, importable, where, problems);
            }
            if (match.group("word") != null && atLineStart) {
                checkDefinition(text, value, end, where, problems);
            }
            if (match.group("range") != null) {
                problems.add(where + ": the range '..' is not admitted (ATD §4.1).");
            }
            if (match.group("punctuation") != null && value.equals("~")) {
                problems.add(where + ": the repetition '~' is not admitted (ATD §4.1).");
            }
            if (match.group("newline") != null) {
                line++;
                atLineStart = true;
            } else if (match.group("space") == null && match.group("comment") == null) {
                atLineStart = false;
            }
            position = end;
        }
        return problems;
    }

    /** The grammar files {@code text} imports, by name without {@code .lark}, each once. */
    static List<String> imports(String text) {
        Set<String> names = new LinkedHashSet<>();
        Matcher matcher = IMPORT_TARGET.matcher(text);
        while (matcher.find()) {
            names.add(matcher.group(1));
        }
        return new ArrayList<>(names);
    }

    /** The rules {@code text} defines or imports, each once. */
    static List<String> ruleNames(String text) {
        Set<String> names = new LinkedHashSet<>();
        Matcher heads = RULE_HEAD.matcher(text);
        while (heads.find()) {
            names.add(heads.group(1));
        }
        Matcher imported = IMPORTED_NAMES.matcher(text);
        while (imported.find()) {
            for (String name : imported.group(1).split("[, \\t]")) {
                if (!name.isEmpty()) {
                    names.add(name);
                }
            }
        }
        return new ArrayList<>(names);
    }

    private static void checkDirective(String text, String value, int end, Collection<String> importable, String where, List<String> problems) {
        if (!value.equals("%import") && !value.equals("%ignore")) {
            problems.add(where + ": '" + value + "' is not admitted; only '%import' and '%ignore' are (ATD §4.1).");
            return;
        }
        if (!value.equals("%import")) {
            return;
        }
        String rest = trimStart(text.substring(end));
        Matcher target = IMPORT_HEAD.matcher(rest);
        if (!target.find() || !importable.contains(target.group(1))) {
            problems.add(where + ": an import from anywhere but a grammar file beside the FBL document is not admitted; write '%import .<file> (names)' (FBL §4.9).");
        }
    }

    private static void checkDefinition(String text, String value, int end, String where, List<String> problems) {
        Matcher head = HEAD.matcher(value);
        String after = trimStart(text.substring(end));
        if (!(after.startsWith(":") || after.startsWith("{"))) {
            return;
        }
        if (!head.matches()) {
            return;
        }
        if (head.group(1).equals("!")) {
            problems.add(where + ": the keep-all-tokens rule '" + value + "' is not admitted (ATD §4.1).");
        }
        if (head.group(3) != null && Character.isLowerCase(head.group(2).charAt(0))) {
            problems.add(where + ": the rule priority of '" + value + "' is not admitted (ATD §4.1).");
        }
        if (after.startsWith("{")) {
            problems.add(where + ": the template '" + value + "{…}' is not admitted (ATD §4.1).");
        }
    }

    private static String trimStart(String text) {
        int i = 0;
        while (i < text.length() && (text.charAt(i) == ' ' || text.charAt(i) == '\t')) {
            i++;
        }
        return text.substring(i);
    }

    private static List<String> regexProblems(String pattern) {
        List<String> problems = new ArrayList<>();
        int i = 0;
        boolean inClass = false;
        boolean afterAtom = false;
        while (i < pattern.length()) {
            char c = pattern.charAt(i);
            if (c == '\\') {
                if (i + 1 >= pattern.length()) {
                    problems.add("a trailing backslash");
                    break;
                }
                char e = pattern.charAt(i + 1);
                if (e >= '0' && e <= '9') {
                    problems.add("the backreference '\\" + e + "'");
                } else if (Character.isLetter(e) && ADMITTED_ESCAPES.indexOf(e) < 0) {
                    problems.add("the escape '\\" + e + "'");
                }
                i += 2;
                afterAtom = true;
                continue;
            }
            if (inClass) {
                if (c == ']') {
                    inClass = false;
                }
                i++;
                continue;
            }
            if (c == '[') {
                inClass = true;
                if (at(pattern, i + 1) == '^') {
                    i++;
                }
                if (at(pattern, i + 1) == ']') {
                    i++;
                }
                i++;
                afterAtom = true;
                continue;
            }
            if (c == '^' || c == '$') {
                problems.add("the anchor '" + c + "'");
            } else if (c == '.') {
                problems.add("'.' outside a character class (write the class: engines differ on which line ends '.' takes)");
            } else if (c == '(' && at(pattern, i + 1) == '?' && at(pattern, i + 2) != ':') {
                problems.add("the group '" + pattern.substring(i, Math.min(i + 3, pattern.length())) + "' (only '(…)' and '(?:…)' are admitted)");
            } else if ((c == '*' || c == '+' || c == '?' || c == '}') && (at(pattern, i + 1) == '?' || at(pattern, i + 1) == '+') && afterAtom) {
                problems.add("the lazy or possessive quantifier '" + c + pattern.charAt(i + 1) + "'");
                i++;
            }
            afterAtom = c != '(' && c != '|';
            i++;
        }
        return problems;
    }

    private static char at(String text, int index) {
        return index < text.length() ? text.charAt(index) : '\0';
    }
}
