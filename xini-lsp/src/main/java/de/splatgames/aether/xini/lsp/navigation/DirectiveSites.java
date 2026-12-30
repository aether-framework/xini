/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.lsp.analysis.XiniEditorLoad;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.syntax.diagnostic.MissingPieces;
import de.splatgames.aether.xini.syntax.diagnostic.XiniDirectiveCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.xini.syntax.view.condition.ConditionExpressionView;
import de.splatgames.aether.xini.syntax.view.condition.ConditionalDirectiveView;
import de.splatgames.aether.xini.syntax.view.directive.DefineDirectiveView;
import de.splatgames.aether.xini.syntax.view.directive.DirectiveView;
import de.splatgames.aether.xini.syntax.view.directive.ScriptsDirectiveView;
import de.splatgames.aether.xini.syntax.view.directive.UndefDirectiveView;
import de.splatgames.aether.xini.syntax.view.directive.XiniDirectiveView;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.entry.KeyPathView;
import de.splatgames.aether.xini.syntax.view.entry.ModifierView;
import de.splatgames.aether.xini.syntax.view.item.CheckItemView;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import de.splatgames.aether.xini.syntax.view.value.ComputedValueView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Finds the sites of header directives, conditions, symbol values and {@code override} words of one file.
 *
 * <p>The syntax is walked once. The walk collects the directives that define and remove symbols and the places that
 * read them; each place is resolved afterwards against the directives in front of it. As in the model, every condition
 * of a conditional group reads the symbols at the start of the group, and a value reads them after all directives.
 * Whether the model refuses a directive is read from its diagnostics and not decided a second time; a refused one
 * changes nothing. A file of the INI level has no directives and so no sites.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class DirectiveSites {

    /**
     * Steps between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Words that a computed value reads as a value of the language although they are written like a name.
     */
    @NotNull
    private static final Set<String> LITERALS = Set.of("true", "false", "NaN", "Infinity");

    /**
     * The file.
     */
    @NotNull
    private final ResourceId file;

    /**
     * The model unit of the file.
     */
    @NotNull
    private final SourceId unit;

    /**
     * The branches that are taken and the symbols after all directives.
     */
    @NotNull
    private final ActiveItems active;

    /**
     * The symbols in front of the first directive.
     */
    @NotNull
    private final XiniSymbols host;

    /**
     * Request cancellation.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Starts of the errors that the model reports in the file.
     */
    @NotNull
    private final NavigableSet<Integer> refused = new TreeSet<>();

    /**
     * The effective {@code #define} and {@code #undef} directives of each symbol by their start.
     */
    @NotNull
    private final Map<String, TreeMap<Integer, Step>> steps = new HashMap<>();

    /**
     * Places that read a symbol.
     */
    @NotNull
    private final List<Use> uses = new ArrayList<>();

    /**
     * The sites found so far.
     */
    @NotNull
    private final List<Site> found = new ArrayList<>();

    /**
     * Steps since the start, for the cancellation polls.
     */
    private int count;

    /**
     * Creates the walk of one file.
     *
     * @param file the file
     * @param unit the model unit of the file
     * @param active the branches that are taken and the symbols after all directives
     * @param host the symbols in front of the first directive
     * @param cancellation request cancellation
     */
    private DirectiveSites(@NotNull final ResourceId file, @NotNull final SourceId unit,
                           @NotNull final ActiveItems active, @NotNull final XiniSymbols host,
                           @NotNull final Cancellation cancellation) {
        this.file = file;
        this.unit = unit;
        this.active = active;
        this.host = host;
        this.cancellation = cancellation;
    }

    /**
     * Finds the sites of a file.
     *
     * @param load the load of the provider call
     * @param file a file the load read
     * @param document the parsed file
     * @param entries the entries of the file
     * @param scripts the sites the checked script bodies of the file give; a value they claim is not a symbol
     * @param symbolReads the spans where a checked script body reads a symbol
     * @param cancellation request cancellation
     * @return the sites, none for a file of the INI level
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    static List<Site> of(@NotNull final XiniEditorLoad load, @NotNull final ResourceId file,
                         @NotNull final XiniDocument document, @NotNull final FileEntries entries,
                         @NotNull final List<Site> scripts,
                         @NotNull final List<Span> symbolReads, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(load, "load");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(entries, "entries");
        Objects.requireNonNull(scripts, "scripts");
        Objects.requireNonNull(symbolReads, "symbolReads");
        Objects.requireNonNull(cancellation, "cancellation");
        final ActiveItems active = load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, new FileKey(load.key(), file));
        if (!active.isEvaluated()) {
            return List.of();
        }
        final XiniSymbols host = Objects.requireNonNull(
                load.evaluator().inputOrNull(XiniModelQueries.LOAD_OPTIONS, load.key()), "options").symbols()
                .withMinor(Math.max(0, document.detection().markerMinor()));
        final DirectiveSites sites = new DirectiveSites(file, document.unit().id(), active, host, cancellation);
        for (final Diagnostic diagnostic : load.evaluator().accumulated(XiniModelQueries.ACTIVE_ITEMS,
                new FileKey(load.key(), file), Accumulator.DIAGNOSTICS)) {
            // the editor places a forgotten sign at the end of its line
            final Span anchor = MissingPieces.atLineEnd(diagnostic).anchorSpan();
            if (diagnostic.severity() == Severity.ERROR && anchor != null && anchor.unit().equals(sites.unit)) {
                sites.refused.add(anchor.start());
            }
        }
        sites.walk(document, sites.keys(entries), XiniPaths.headers(entries));
        sites.values(document, entries, scripts, symbolReads);
        sites.resolve();
        return List.copyOf(sites.found);
    }

    /**
     * Maps the start of each key to its declaration.
     *
     * @param entries the entries of the file
     * @return the declarations by the start of their key
     */
    @NotNull
    private Map<Integer, Declaration> keys(@NotNull final FileEntries entries) {
        final Map<Integer, Declaration> keys = new HashMap<>();
        for (final Declaration declaration : SiteIndex.lines(entries)) {
            this.poll();
            final Span key = declaration.keySpan();
            if (declaration.resource().equals(this.file) && key.unit().equals(this.unit)) {
                keys.put(key.start(), declaration);
            }
        }
        return keys;
    }

    /**
     * Collects the values that read a symbol: a computed value that is one name, and the names that a checked script
     * body reads.
     *
     * <p>A computed value that the script bodies claim reads a key. A name that only a key has, in no directive and
     * unknown to the host, is left without a site rather than called a symbol.
     *
     * @param document the parsed file
     * @param entries the entries of the file
     * @param scripts the sites of the checked script bodies
     * @param symbolReads the spans where a checked script body reads a symbol
     */
    private void values(@NotNull final XiniDocument document, @NotNull final FileEntries entries,
                        @NotNull final List<Site> scripts, @NotNull final List<Span> symbolReads) {
        final Set<Integer> seen = new HashSet<>();
        final NavigableSet<Integer> claimed = new TreeSet<>();
        for (final Site site : scripts) {
            this.poll();
            claimed.add(site.span().start());
        }
        final Set<String> keys = new HashSet<>();
        for (final Declaration declaration : entries.declarations()) {
            this.poll();
            keys.add(declaration.path().last());
        }
        for (final Span read : symbolReads) {
            this.poll();
            if (read.unit().equals(this.unit) && seen.add(read.start())) {
                this.uses.add(new Use(document.text().substring(read.start(), read.end()), Integer.MAX_VALUE, true,
                        read));
            }
        }
        for (final SyntaxNode node : document.syntax().root().descendants()) {
            this.poll();
            if (!node.kind().equals(XiniKind.COMPUTED_VALUE.kind())) {
                continue;
            }
            final TextRange whole = wholeName(document.text(), node);
            if (whole == null) {
                continue;
            }
            final int start = whole.start();
            final int end = whole.end();
            final String name = document.text().substring(start, end);
            final boolean known = this.steps.containsKey(name) || this.host.find(name) != null;
            if ((known || !keys.contains(name) && !LITERALS.contains(name))
                    && claimed.subSet(start, true, end, false).isEmpty()
                    && seen.add(start)) {
                this.uses.add(new Use(name, Integer.MAX_VALUE, this.active.isActive(node.range().start()),
                        Span.of(this.unit, start, end)));
            }
        }
    }

    /**
     * Finds the name in a computed value that is one name and nothing else.
     *
     * @param text the text of the file
     * @param node the computed value
     * @return the range of the name, or {@code null} when the value is anything else than the name of a symbol
     */
    @Nullable
    static TextRange wholeName(@NotNull final String text, @NotNull final SyntaxNode node) {
        final ComputedValueView computed = new ComputedValueView(node);
        final SyntaxToken open = computed.open();
        final SyntaxToken close = computed.close();
        if (open == null || close == null) {
            return null;
        }
        int start = open.range().end();
        int end = close.range().start();
        while (start < end && isSpace(text.charAt(start))) {
            start++;
        }
        while (end > start && isSpace(text.charAt(end - 1))) {
            end--;
        }
        return XiniSymbols.isValidName(text.substring(start, end)) ? TextRange.of(start, end) : null;
    }

    /**
     * Reports whether a character is blank within a line.
     *
     * @param character the character
     * @return whether it is a space or a tab
     */
    private static boolean isSpace(final char character) {
        return character == ' ' || character == '\t';
    }

    /**
     * Walks the file once.
     *
     * @param document the parsed file
     * @param keys the declarations by the start of their key
     * @param headers the section paths by the start of their header
     */
    private void walk(@NotNull final XiniDocument document, @NotNull final Map<Integer, Declaration> keys,
                      @NotNull final Map<Integer, XiniPath> headers) {
        final Set<Integer> misplaced = new HashSet<>();
        for (final Diagnostic diagnostic : document.diagnostics()) {
            this.poll();
            final Span anchor = diagnostic.anchorSpan();
            if (diagnostic.code() == XiniDirectiveCodes.MISPLACED_DIRECTIVE && anchor != null) {
                misplaced.add(anchor.start());
            }
        }
        int group = 0;
        for (final SyntaxNode node : document.syntax().root().descendants()) {
            this.poll();
            switch (XiniKind.of(node.kind())) {
                case XINI_DIRECTIVE -> {
                    final XiniDirectiveView view = new XiniDirectiveView(node);
                    this.word(Site.Directive.XINI, view.keyword());
                    this.word(Site.Directive.XINI, view.version());
                }
                case SCRIPTS_DIRECTIVE -> {
                    final ScriptsDirectiveView view = new ScriptsDirectiveView(node);
                    this.word(Site.Directive.SCRIPTS, view.keyword());
                    this.word(Site.Directive.SCRIPTS, view.mode());
                }
                case DEFINE_DIRECTIVE -> {
                    final DefineDirectiveView view = new DefineDirectiveView(node);
                    this.word(Site.Directive.DEFINE, view.keyword());
                    this.step(view, view.name(), view, misplaced);
                }
                case UNDEF_DIRECTIVE -> {
                    final UndefDirectiveView view = new UndefDirectiveView(node);
                    this.word(Site.Directive.UNDEF, view.keyword());
                    final SyntaxToken name = view.name();
                    if (name != null) {
                        this.use(name.text(), node.range().start(), name, name);
                    }
                    this.step(view, name, null, misplaced);
                }
                case IF_DIRECTIVE, ELIF_DIRECTIVE -> {
                    this.word(Site.Directive.IF, keyword(node));
                    group = groupStart(node);
                    final SyntaxToken symbol = new ConditionalDirectiveView(node).symbol();
                    if (symbol != null) {
                        this.use(symbol.text(), group, symbol, symbol);
                    }
                }
                case SYMBOL_REF -> {
                    final ConditionExpressionView view = new ConditionExpressionView(node);
                    final List<SyntaxToken> parts = view.symbolParts();
                    if (!parts.isEmpty()) {
                        this.use(Objects.requireNonNull(view.symbolName(), "symbolName"), group, parts.getFirst(),
                                parts.getLast());
                    }
                }
                case ELSE_DIRECTIVE, ENDIF_DIRECTIVE -> this.word(Site.Directive.IF, keyword(node));
                case INCLUDE_DIRECTIVE -> this.word(Site.Directive.INCLUDE, keyword(node));
                case MODULE_DIRECTIVE -> this.word(Site.Directive.MODULE, keyword(node));
                case FEATURE_DIRECTIVE -> this.word(Site.Directive.FEATURE, keyword(node));
                case ENTRY -> this.overrides(new EntryView(node), keys);
                case FN_ITEM -> {
                    final FunctionItemView view = new FunctionItemView(node);
                    this.overrides(Site.Overriding.FUNCTION, view.modifiers(),
                            XiniPaths.item(node, view.name(), headers));
                }
                case CHECK_ITEM -> {
                    final CheckItemView view = new CheckItemView(node);
                    this.overrides(Site.Overriding.CHECK, view.modifiers(),
                            XiniPaths.item(node, view.name(), headers));
                }
                case SECTION -> this.overrides(Site.Overriding.SECTION, new SectionView(node).modifiers(),
                        headers.get(node.range().start()));
                default -> {
                    // Every other node names nothing here.
                }
            }
        }
    }

    /**
     * Finds the start of the conditional group that a branch directive belongs to, where its condition is decided.
     *
     * @param directive the directive of a branch
     * @return the start of the group, or of the directive when it stands in no group
     */
    private static int groupStart(@NotNull final SyntaxNode directive) {
        final SyntaxNode branch = directive.parent();
        final SyntaxNode group = branch == null ? null : branch.parent();
        return group != null && group.kind().equals(XiniKind.CONDITIONAL_GROUP.kind()) ? group.range().start()
                : directive.range().start();
    }

    /**
     * Returns the word that starts a directive.
     *
     * @param directive the node of the directive
     * @return the word, or {@code null} without one
     */
    @Nullable
    private static SyntaxToken keyword(@NotNull final SyntaxNode directive) {
        for (int index = 0; index < directive.elementCount(); index++) {
            if (directive.element(index) instanceof final SyntaxToken token && !token.text().isBlank()) {
                return token;
            }
        }
        return null;
    }

    /**
     * Adds a word of a directive.
     *
     * @param directive the directive
     * @param token the word, or {@code null} when it is missing
     */
    private void word(@NotNull final Site.Directive directive, @Nullable final SyntaxToken token) {
        if (token != null) {
            this.add(new Site.DirectiveWord(directive, Span.of(this.unit, token.range()), this.file));
        }
    }

    /**
     * Adds the {@code override} words of an entry.
     *
     * @param entry the entry
     * @param keys the declarations by the start of their key
     */
    private void overrides(@NotNull final EntryView entry, @NotNull final Map<Integer, Declaration> keys) {
        final KeyPathView path = entry.keyPath();
        final Declaration declaration = path == null ? null : keys.get(path.syntax().range().start());
        if (declaration == null) {
            return;
        }
        for (final ModifierView modifier : entry.modifiers()) {
            final SyntaxToken word = modifier.nameToken();
            if (modifier.keyword() == XiniKind.OVERRIDE && word != null) {
                this.add(new Site.OverrideWord(Site.Overriding.KEY, declaration.path(), declaration,
                        Span.of(this.unit, word.range()), this.file));
            }
        }
    }

    /**
     * Adds the {@code override} words of a function, a check or a section header that is read.
     *
     * @param what the kind of the definition
     * @param modifiers its modifiers
     * @param path its path, or {@code null} when it has none
     */
    private void overrides(@NotNull final Site.Overriding what, @NotNull final List<ModifierView> modifiers,
                           @Nullable final XiniPath path) {
        if (path == null) {
            return;
        }
        for (final ModifierView modifier : modifiers) {
            final SyntaxToken word = modifier.nameToken();
            if (modifier.keyword() == XiniKind.OVERRIDE && word != null
                    && this.active.isActive(word.range().start())) {
                this.add(new Site.OverrideWord(what, path, null, Span.of(this.unit, word.range()), this.file));
            }
        }
    }

    /**
     * Remembers a directive that defines or removes a symbol, unless the model does not read it or refuses it.
     *
     * @param directive the directive
     * @param token the name of the symbol, or {@code null} when it is missing
     * @param define the directive when it defines the symbol, {@code null} when it removes it
     * @param misplaced the starts of the keywords that stand where no such directive may
     */
    private void step(@NotNull final DirectiveView directive, @Nullable final SyntaxToken token,
                      @Nullable final DefineDirectiveView define, @NotNull final Set<Integer> misplaced) {
        final SyntaxToken keyword = directive.keyword();
        final int start = directive.syntax().range().start();
        if (token == null || keyword == null || !directive.isWellFormed()
                || misplaced.contains(keyword.range().start()) || !this.active.isActive(keyword.range().start())) {
            return;
        }
        if (!this.refused.subSet(start, true, directive.syntax().range().end(), false).isEmpty()) {
            return;
        }
        this.steps.computeIfAbsent(token.text(), _ -> new TreeMap<>())
                .put(start, new Step(define == null ? null : written(define), Span.of(this.unit, token.range())));
    }

    /**
     * Returns the value that a {@code #define} writes.
     *
     * @param define the directive
     * @return the written value, empty for a directive without one, which means {@code true}
     */
    @NotNull
    private static String written(@NotNull final DefineDirectiveView define) {
        final List<SyntaxToken> body = define.body();
        return body.isEmpty() ? "" : body.getFirst().text();
    }

    /**
     * Remembers a place in a directive that reads a symbol.
     *
     * @param name the name of the symbol
     * @param decided the offset whose symbols the place reads
     * @param first the first token of the name
     * @param last the last token of the name
     */
    private void use(@NotNull final String name, final int decided, @NotNull final SyntaxToken first,
                     @NotNull final SyntaxToken last) {
        this.uses.add(new Use(name, decided, this.active.isActive(decided),
                Span.of(this.unit, first.range().start(), last.range().end())));
    }

    /**
     * Resolves every place that reads a symbol.
     */
    private void resolve() {
        for (final Use use : this.uses) {
            this.poll();
            if (XiniSymbols.isValidName(use.name())) {
                this.add(this.site(use));
            }
        }
    }

    /**
     * Resolves one place that reads a symbol.
     *
     * @param use the place
     * @return the site
     */
    @NotNull
    private Site.SymbolUse site(@NotNull final Use use) {
        if (!use.active()) {
            return this.site(use, Site.SymbolState.INACTIVE, null, null);
        }
        final TreeMap<Integer, Step> directives = this.steps.get(use.name());
        final Map.Entry<Integer, Step> before = directives == null ? null : directives.lowerEntry(use.decided());
        if (before == null) {
            final SymbolValue value = this.host.find(use.name());
            if (value == null) {
                return this.site(use, Site.SymbolState.UNDEFINED, null, null);
            }
            return this.site(use, this.host.originOf(use.name()) == XiniSymbols.Origin.BUILT_IN
                    ? Site.SymbolState.BUILT_IN : Site.SymbolState.HOST, value, null);
        }
        final Step step = before.getValue();
        if (step.written() == null) {
            return this.site(use, Site.SymbolState.UNDEFINED, null, null);
        }
        if (directives.higherKey(before.getKey()) != null) {
            if (step.written().isEmpty()) {
                return this.site(use, Site.SymbolState.FILE, SymbolValue.ofBool(true), step.name());
            }
            return new Site.SymbolUse(use.name(), Site.SymbolState.FILE, type(step.written()), step.written(),
                    step.name(), use.span(), this.file);
        }
        // Past the symbol limit the model defines nothing and reports it only once.
        final SymbolValue value = this.active.symbols().find(use.name());
        return value == null ? this.site(use, Site.SymbolState.UNDEFINED, null, null)
                : this.site(use, Site.SymbolState.FILE, value, step.name());
    }

    /**
     * Names the type of a value that the model accepted, which is a boolean, a number or a string.
     *
     * @param written the value as written, not empty
     * @return the keyword of its type
     */
    @NotNull
    private static String type(@NotNull final String written) {
        if (written.equals("true") || written.equals("false")) {
            return "bool";
        }
        final char first = written.charAt(0);
        return first >= '0' && first <= '9' || first == '-' || first == '+' ? "long" : "string";
    }

    /**
     * Creates the site of a place that reads a symbol.
     *
     * @param use the place
     * @param state where the symbol comes from
     * @param value the value of the symbol, or {@code null} when it is not known
     * @param define the name in the directive in force, or {@code null}
     * @return the site
     */
    @NotNull
    private Site.SymbolUse site(@NotNull final Use use, @NotNull final Site.SymbolState state,
                                @Nullable final SymbolValue value, @Nullable final Span define) {
        final SymbolValue.Constant constant = value instanceof final SymbolValue.Constant known ? known : null;
        return new Site.SymbolUse(use.name(), state, constant == null ? null : constant.type().keyword(),
                constant == null ? null : constant.literal(), define, use.span(), this.file);
    }

    /**
     * Adds a site unless it is empty.
     *
     * @param site the site
     */
    private void add(@NotNull final Site site) {
        if (site.span().length() > 0) {
            this.found.add(site);
        }
    }

    /**
     * Counts a step and polls the cancellation from time to time.
     *
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private void poll() {
        if (++this.count % POLL_INTERVAL == 0) {
            this.cancellation.checkCancelled();
        }
    }

    /**
     * A directive that defines or removes a symbol.
     *
     * @param written the value as written, empty for a directive without one, or {@code null} for a directive that
     *                removes the symbol
     * @param name the span of the name in the directive
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Step(@Nullable String written, @NotNull Span name) {
    }

    /**
     * A place that reads a symbol.
     *
     * @param name the name of the symbol
     * @param decided the offset whose symbols the place reads
     * @param active whether the place is evaluated
     * @param span the span of the name
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Use(@NotNull String name, int decided, boolean active, @NotNull Span span) {
    }
}
