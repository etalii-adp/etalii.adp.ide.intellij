package etalii.adp.fbl.family.grammar;

import java.io.UncheckedIOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.PatternSyntaxException;

import etalii.adp.fbl.document.GrammarBody;
import etalii.adp.fbl.document.Problem;
import etalii.adp.fbl.document.ProblemSeverity;
import etalii.lark.GrammarLoader;
import etalii.lark.InteractiveParser;
import etalii.lark.Lark;
import etalii.lark.LarkException;
import etalii.lark.LarkOptions;
import etalii.lark.LarkPattern;
import etalii.lark.PostLex;
import etalii.lark.Rule;
import etalii.lark.Symbol;
import etalii.lark.TerminalDef;
import etalii.lark.TextSlice;
import etalii.lark.Token;
import etalii.lark.Tree;
import etalii.lark.UnexpectedInput;

/**
 * A binding's grammar, built once as the binding loads (FBL 0.9 §4.9, §14.1): an LALR(1) automaton by EtAlii.Lark, with
 * the names a selector may use, and the reading of a body by it, whole or, with {@code recover}, unit by unit.
 */
public final class GrammarBuild {

    /** The most bytes a binding's grammar may hold with its imports (FBL §16). */
    public static final int MAX_TEXT_BYTES = 256 * 1024;

    /** The most rules a binding's grammar may build into (FBL §16). */
    public static final int MAX_RULES = 4096;

    /** The most states a binding's grammar's automaton may have (FBL §16). */
    public static final int MAX_STATES = 32768;

    private final Lark lark;
    private final String start;
    private final GrammarBody.Recover recover;
    private final Set<String> terminals;
    private final Set<String> ignored;
    private final Map<String, String> stringTerminals;
    private final Set<String> names;
    private Lark reader;
    private GrammarScanner scanner;
    private Map<Integer, Token> cut = new HashMap<>();

    private GrammarBuild(Lark lark, String start, GrammarBody.Recover recover) {
        this.lark = lark;
        this.start = start;
        this.recover = recover;
        Set<String> terminalNames = new LinkedHashSet<>();
        Map<String, String> strings = new HashMap<>();
        for (TerminalDef terminal : lark.terminals) {
            terminalNames.add(terminal.name);
            if (terminal.pattern instanceof LarkPattern.Str) {
                strings.putIfAbsent(terminal.pattern.value(), terminal.name);
            }
        }
        terminals = Collections.unmodifiableSet(terminalNames);
        ignored = Set.copyOf(lark.ignoreTokens);
        stringTerminals = Map.copyOf(strings);
        Set<String> all = new HashSet<>();
        for (Rule rule : lark.rules) {
            all.add(rule.origin().name());
            if (rule.alias() != null) {
                all.add(rule.alias());
            }
        }
        all.addAll(terminals);
        names = Set.copyOf(all);
    }

    /** The start rule a body is read by. */
    public String start() {
        return start;
    }

    /** How a body that does not parse is read in part; null without. */
    public GrammarBody.Recover recover() {
        return recover;
    }

    /** The terminals the grammar ignores. */
    Set<String> ignored() {
        return ignored;
    }

    /** Every name a selector may use: the rules, the aliases and the terminals. */
    public Set<String> names() {
        return names;
    }

    /** The terminal an entry of {@code recover} names: a terminal by its name, or an anonymous string terminal by its text; null for none. */
    String terminal(String entry) {
        return terminals.contains(entry) ? entry : stringTerminals.get(entry);
    }

    /** A body read whole: its tree and its tokens by where they start. */
    record Parsed(Tree tree, Map<Integer, Token> tokens) {
    }

    /** Reads {@code text} whole by {@code startRule}; throws {@link UnexpectedInput} when it does not read. */
    synchronized Parsed parse(String text, String startRule) {
        if (reader == null) {
            reader = reader();
        }
        cut = new HashMap<>();
        Tree tree = reader.parse(text, startRule);
        return new Parsed(tree, cut);
    }

    /** A skip (FBL 0.9 §4.9): from where the unit started, where reading stopped, and the end of the text skipped. */
    record Skip(int start, int stop, int end, boolean unmatched) {
    }

    /** A body read unit by unit: the units' trees, the text skipped, the tokens by where they start, and the blocks never closed. */
    record Units(List<Object> units, List<Skip> skips, Map<Integer, Token> tokens, List<Integer> unclosed) {
    }

    /** One unit's reading: its tree, or where reading stopped. */
    record UnitRead(Object tree, int start, Integer stop, int end) {
    }

    /**
     * Reads {@code text} unit by unit by {@code recover.unit} (FBL 0.9 §4.9): a unit that does not read is skipped up to
     * the end of the next token of {@code recover.sync}, and reading goes on after it.
     */
    synchronized Units parseUnits(String text) {
        if (recover == null) {
            throw new IllegalStateException("The grammar has no recover to read a body in part by.");
        }
        if (reader == null) {
            reader = reader();
        }
        if (scanner == null) {
            scanner = new GrammarScanner(lark.terminals, lark.lexerConf.regexFlags);
        }
        cut = new HashMap<>();
        Set<String> sync = new LinkedHashSet<>();
        for (String entry : recover.sync()) {
            String terminal = terminal(entry);
            if (terminal != null) {
                sync.add(terminal);
            }
        }
        NestedUnitReader nested = null;
        String close = null;
        if (recover.nested() != null) {
            String open = terminal(recover.nested().open());
            close = terminal(recover.nested().close());
            if (open != null && close != null) {
                nested = new NestedUnitReader(reader, scanner, text, recover.unit(), sync, open, close);
            }
        }
        List<Object> units = new ArrayList<>();
        List<Skip> skips = new ArrayList<>();
        int position = 0;
        while (position < text.length()) {
            UnitRead unit = nested != null ? nested.read(position) : readUnit(reader, text, position, recover.unit());
            if (unit.tree() != null) {
                units.add(unit.tree());
                position = unit.end();
                continue;
            }
            if (unit.stop() == null) {
                break;
            }
            int stop = unit.stop();
            // A close token that closes no block is skipped alone (FBL 0.11 §4.9, rule 7).
            GrammarScanner.Found token = nested != null && unit.start() == stop ? scanner.tokenAt(text, stop) : null;
            if (token != null && token.terminal().equals(close)) {
                skips.add(new Skip(stop, stop, stop + token.length(), true));
                position = stop + token.length();
                continue;
            }
            Integer found = scanner.endOfSync(text, stop, sync);
            int end = found != null ? found : text.length();
            skips.add(new Skip(unit.start(), stop, end, false));
            position = end;
        }
        if (nested != null) {
            skips.addAll(nested.skips());
        }
        skips.sort((a, b) -> Integer.compare(a.start(), b.start()));
        for (Skip skip : skips) {
            cut.keySet().removeIf(at -> at >= skip.start() && at < skip.end());
        }
        return new Units(units, skips, cut, nested != null ? List.copyOf(nested.unclosed()) : List.of());
    }

    /**
     * One unit from {@code position}: the parser fed token by token, a copy kept before each token, so that where the
     * input stops reading the unit that read up to the last shifted token is still taken when it is complete.
     */
    private static UnitRead readUnit(Lark reader, String text, int position, String unit) {
        InteractiveParser parser = reader.parseInteractive(new TextSlice(text, position), unit);
        InteractiveParser before = ParserSnapshot.of(parser);
        Token last = null;
        Integer first = null;
        Integer stop = null;
        int shifted = 0;
        int end = position;
        Iterator<Token> tokens = parser.lexerThread.lex(parser.parserState);
        try {
            while (tokens.hasNext()) {
                Token token = tokens.next();
                if (last != null) {
                    shifted++;
                    end = last.endPos != null ? last.endPos : end;
                }
                before = ParserSnapshot.of(parser);
                if (first == null) {
                    first = token.startPos;
                }
                last = token;
                parser.feedToken(token);
            }
            if (last != null) {
                shifted++;
                end = last.endPos != null ? last.endPos : end;
                before = parser;
            }
        } catch (UnexpectedInput e) {
            stop = e.posInStream != null ? e.posInStream : text.length();
            // The lexer failing after the last token means the parser shifted it; the parser failing on it means it did not.
            if (last != null && last.startPos != null && stop > last.startPos) {
                shifted++;
                end = last.endPos != null ? last.endPos : end;
                before = parser;
            }
        }
        if (shifted > 0) {
            Object tree = accepted(before);
            if (tree != null) {
                return new UnitRead(tree, first != null ? first : position, null, end);
            }
        }
        if (last == null && stop == null) {
            return new UnitRead(null, position, null, position);
        }
        int at = stop != null ? stop : text.length();
        return new UnitRead(null, Math.min(first != null ? first : at, at), at, end);
    }

    /** The tree the parser gives at the end of its input, or null when it is no complete unit there. */
    static Object accepted(InteractiveParser parser) {
        try {
            return parser.feedEof();
        } catch (UnexpectedInput e) {
            return null;
        }
    }

    /** The parser that records every token it reads, by where it starts, for the reading to place them. */
    private Lark reader() {
        Map<String, UnaryOperator<Token>> callbacks = new LinkedHashMap<>();
        for (String name : terminals) {
            callbacks.put(name, this::record);
        }
        PostLex recorder = stream -> new Iterator<>() {
            @Override
            public boolean hasNext() {
                return stream.hasNext();
            }

            @Override
            public Token next() {
                return record(stream.next());
            }
        };
        return lark.with(callbacks, recorder, true);
    }

    private Token record(Token token) {
        if (token.startPos != null) {
            cut.put(token.startPos, token);
        }
        return token;
    }

    /**
     * Builds the grammar of {@code body} (FBL 0.9 §4.9, §14.1): the text the binding carries or the file beside it, with
     * the files it imports, checked against ATD's notation and FBL's limits, as an LALR(1) automaton; null, with the
     * problems added, when it does not build.
     */
    public static GrammarBuild build(GrammarBody body, BesideFiles files, String pointer, List<Problem> problems) {
        String at = pointer + "/grammar";
        String text = body.text();
        String source = "the binding's grammar";
        if (body.file() != null) {
            String file = body.file();
            if (!isBesideFile(file) || files == null || !files.exists(file)) {
                problems.add(error(at + "/file", "The grammar file '" + file + "' is not a file beside the FBL document (FBL 0.9 4.9)."));
                return null;
            }
            text = files.read(file);
            source = file;
        }
        if (text == null) {
            return null;
        }
        Set<String> siblings = files != null ? files.grammars() : Set.of();
        List<String[]> texts = new ArrayList<>();
        texts.add(new String[] {source, text});
        if (!readImports(text, files, siblings, texts, at, problems)) {
            return null;
        }
        int size = 0;
        for (String[] t : texts) {
            size += Utf8.length(t[1]);
        }
        if (size > MAX_TEXT_BYTES) {
            problems.add(error(at, "The grammar is " + size + " bytes with its imports, more than the " + MAX_TEXT_BYTES + " a binding may carry (FBL 16)."));
            return null;
        }
        boolean refused = false;
        for (String[] t : texts) {
            for (String problem : GrammarNotation.problems(t[1], siblings)) {
                problems.add(error(at, t[0] + ", " + problem));
                refused = true;
            }
        }
        if (refused) {
            return null;
        }
        GrammarBody.Recover recover = body.recover();
        if (recover != null && texts.stream().noneMatch(t -> GrammarNotation.ruleNames(t[1]).contains(recover.unit()))) {
            // The unit is a start symbol of the build, so it is checked first: Lark would refuse it as an unknown start.
            problems.add(error(pointer + "/recover/unit", unitIsNoRule(recover.unit())));
            return null;
        }
        Lark lark;
        try {
            lark = new Lark(text, options(body, files));
        } catch (LarkException | UncheckedIOException | IllegalStateException | IllegalArgumentException e) {
            problems.add(error(at, "The grammar does not build as an LALR(1) automaton from '" + body.start() + "': " + oneLine(String.valueOf(e.getMessage()))
                    + " (FBL 0.9 4.9, 14.1)."));
            return null;
        }
        if (lark.rules.size() > MAX_RULES) {
            problems.add(error(at, "The grammar builds into " + lark.rules.size() + " rules, more than the " + MAX_RULES + " a binding's grammar may have (FBL 16)."));
            return null;
        }
        int states = lark.parseTable().states.size();
        if (states > MAX_STATES) {
            problems.add(error(at, "The grammar's automaton has " + states + " states, more than the " + MAX_STATES + " a binding's grammar may have (FBL 16)."));
            return null;
        }
        GrammarBuild build = new GrammarBuild(lark, body.start(), recover);
        return build.checkRecover(pointer + "/recover", problems) ? build : null;
    }

    private boolean checkRecover(String pointer, List<Problem> problems) {
        if (recover == null) {
            return true;
        }
        boolean ok = true;
        if (lark.rules.stream().noneMatch(rule -> rule.origin().name().equals(recover.unit()))) {
            problems.add(error(pointer + "/unit", unitIsNoRule(recover.unit())));
            ok = false;
        } else if (!startIsUnitStar(recover.unit())) {
            problems.add(error(pointer + "/unit", "The start rule '" + start + "' is not '" + recover.unit() + "*', which recover asks for (FBL 0.9 4.9)."));
            ok = false;
        }
        for (int i = 0; i < recover.sync().size(); i++) {
            if (terminal(recover.sync().get(i)) != null) {
                continue;
            }
            problems.add(error(pointer + "/sync/" + i, "recover.sync names '" + recover.sync().get(i) + "', no terminal of the grammar (FBL 0.9 4.9)."));
            ok = false;
        }
        if (recover.nested() != null) {
            for (String side : List.of("open", "close")) {
                String token = side.equals("open") ? recover.nested().open() : recover.nested().close();
                if (token == null || terminal(token) != null) {
                    continue;
                }
                problems.add(error(pointer + "/nested/" + side, "recover.nested." + side + " names '" + token
                        + "', neither a terminal of the grammar nor the text of one of its anonymous string terminals, so a block's ends cannot be told (FBL 0.11 4.9)."));
                ok = false;
            }
        }
        return ok;
    }

    /** Whether the start rule is {@code unit*}: an empty expansion, and one of a helper whose only expansion is the unit. */
    private boolean startIsUnitStar(String unit) {
        List<List<String>> shapes = new ArrayList<>();
        for (Rule rule : lark.rules) {
            if (rule.origin().name().equals(start)) {
                shapes.add(rule.expansion().stream().map(Symbol::name).toList());
            }
        }
        List<List<String>> repetition = shapes.stream().filter(shape -> !shape.isEmpty()).toList();
        if (shapes.size() != 2 || shapes.stream().noneMatch(List::isEmpty) || repetition.size() != 1 || repetition.get(0).size() != 1) {
            return false;
        }
        String helper = repetition.get(0).get(0);
        return lark.rules.stream().anyMatch(rule -> rule.origin().name().equals(helper) && rule.expansion().size() == 1 && rule.expansion().get(0).name().equals(unit));
    }

    private static LarkOptions options(GrammarBody body, BesideFiles files) {
        List<String> starts = new ArrayList<>();
        starts.add(body.start());
        if (body.recover() != null && !body.recover().unit().equals(body.start())) {
            starts.add(body.recover().unit());
        }
        LarkOptions options = new LarkOptions();
        options.lexer = LarkOptions.LexerKind.CONTEXTUAL;
        options.strict = true;
        options.maybePlaceholders = true;
        options.propagatePositions = true;
        options.keepAllTokens = false;
        options.start = starts;
        options.importPaths = new ArrayList<>(List.of(besideLoader(files)));
        options.sourcePath = files != null ? files.sourcePath() : null;
        return options;
    }

    /** The loader of an import: only a grammar file beside the FBL document. */
    private static GrammarLoader besideLoader(BesideFiles files) {
        return (basePath, grammarPath) -> {
            if (files == null || !isBesideFile(grammarPath) || !files.exists(grammarPath)) {
                return null;
            }
            String full = files.sourcePath() != null ? GrammarLoader.directoryOf(files.sourcePath()) + "/" + grammarPath : grammarPath;
            return new GrammarLoader.Loaded(full, files.read(grammarPath));
        };
    }

    private static boolean readImports(String text, BesideFiles files, Set<String> siblings, List<String[]> texts, String at, List<Problem> problems) {
        Deque<String> pending = new ArrayDeque<>(GrammarNotation.imports(text));
        Set<String> seen = new HashSet<>();
        while (!pending.isEmpty()) {
            String name = pending.poll();
            if (!seen.add(name)) {
                continue;
            }
            if (files == null || !siblings.contains(name)) {
                problems.add(error(at, "The grammar imports '" + name + "', which is no grammar file beside the FBL document (FBL 0.9 4.9)."));
                return false;
            }
            String imported = files.read(name + ".lark");
            texts.add(new String[] {name + ".lark", imported});
            pending.addAll(GrammarNotation.imports(imported));
        }
        return true;
    }

    private static boolean isBesideFile(String file) {
        return file.endsWith(".lark") && file.indexOf('/') < 0 && file.indexOf('\\') < 0 && file.indexOf(':') < 0 && !file.equals(".lark");
    }

    private static String unitIsNoRule(String unit) {
        return "recover.unit names '" + unit + "', which is no rule of the grammar (FBL 0.9 4.9).";
    }

    private static String oneLine(String message) {
        List<String> parts = new ArrayList<>();
        for (String part : message.split("[\\r\\n\\t]")) {
            if (!part.isBlank()) {
                parts.add(part.strip());
            }
        }
        return String.join(" ", parts);
    }

    private static Problem error(String pointer, String message) {
        return new Problem(pointer, ProblemSeverity.ERROR, message);
    }
}
