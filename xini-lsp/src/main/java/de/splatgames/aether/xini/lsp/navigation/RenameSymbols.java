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

import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlightKind;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.type.PreludeNames;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import de.splatgames.aether.xini.syntax.view.script.declaration.ConstDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.EnumDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ExternCapabilityDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ExternFnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.FnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.StructDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.TypeAliasDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.UseDeclView;
import de.splatgames.aether.xini.syntax.view.unit.UnitDeclarationView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Finds what a rename of a preprocessor symbol changes, and what is in its way.
 *
 * <p>A symbol lives in one file. Directives name nothing but symbols and a value {@code ${NAME}} whose name the file
 * defines reads that symbol, so both change in every branch. In a script a name can mean many things, so only the
 * places that the load resolved to the symbol change and every other place with the name that has no known meaning
 * refuses the rename. A value that a condition can turn into a read of something else refuses it too.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class RenameSymbols {

    /**
     * Tokens visited between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Words that a script reads as a number.
     */
    @NotNull
    private static final Set<String> NUMBERS = Set.of("NaN", "Infinity");

    /**
     * The load of the file.
     */
    @NotNull
    private final NavigationLoad load;

    /**
     * The file of the symbol.
     */
    @NotNull
    private final ResourceId file;

    /**
     * The parsed file.
     */
    @NotNull
    private final XiniDocument document;

    /**
     * The branches of the file.
     */
    @NotNull
    private final ActiveItems items;

    /**
     * The name that the symbol has.
     */
    @NotNull
    private final String name;

    /**
     * The name that the symbol gets.
     */
    @NotNull
    private final String newName;

    /**
     * Receives what is in the way.
     */
    @NotNull
    private final List<NameObstacle> obstacles;

    /**
     * The places to write, by the start of the name.
     */
    @NotNull
    private final Map<Integer, NamePlace> places = new LinkedHashMap<>();

    /**
     * The sites that are not symbols and not whole values, by the packed range of their name.
     */
    @NotNull
    private final Map<Long, List<Site>> others = new HashMap<>();

    /**
     * The names that a script reads as the symbol, by their start.
     */
    @NotNull
    private final Map<Integer, Site.SymbolUse> reads = new LinkedHashMap<>();

    /**
     * The symbols that a {@code #define} of the file names.
     */
    @NotNull
    private final Set<String> defined = new HashSet<>();

    /**
     * Whether a branch of a condition holds a directive or a whole value with the present name, or a declaration of it.
     */
    private boolean branched;

    /**
     * The starts of the places that read another symbol, whose name can begin like the renamed one.
     */
    @NotNull
    private final Set<Integer> longer = new HashSet<>();

    /**
     * The values that are nothing but the present name, whatever they read.
     */
    @NotNull
    private final List<TextRange> whole = new ArrayList<>();

    /**
     * Declarations and uses of something else with the present name.
     */
    @NotNull
    private final List<SyntaxToken> rivals = new ArrayList<>();

    /**
     * Creates a search.
     *
     * @param load the load of the file
     * @param target the renamed symbol
     * @param document the parsed file
     * @param newName the name that the symbol gets
     * @param obstacles receives what is in the way
     */
    private RenameSymbols(@NotNull final NavigationLoad load, @NotNull final NameTarget.SymbolTarget target,
                          @NotNull final XiniDocument document, @NotNull final String newName,
                          @NotNull final List<NameObstacle> obstacles) {
        this.load = load;
        this.file = target.resource();
        this.document = document;
        this.items = load.load().evaluator().get(XiniModelQueries.ACTIVE_ITEMS,
                new FileKey(load.load().key(), this.file));
        this.name = target.name();
        this.newName = newName;
        this.obstacles = obstacles;
    }

    /**
     * Says why a symbol cannot be renamed, whatever the new name is.
     *
     * @param load the load of the requesting document
     * @param symbol the symbol
     * @return whose name it is, or {@code null} for a symbol of the file
     */
    @Nullable
    static String owner(@NotNull final NavigationLoad load, @NotNull final PreprocessorSymbols.Symbol symbol) {
        final XiniSymbols host = host(load);
        if (host.find(symbol.name()) != null) {
            return "`" + symbol.name() + (host.originOf(symbol.name()) == XiniSymbols.Origin.BUILT_IN
                    ? "` belongs to XINI and cannot be renamed."
                    : "` is set by the application under this name.");
        }
        return symbol.defined() ? null : "`" + symbol.name() + "` has no `#define` in this file: only the application "
                + "can give it another name.";
    }

    /**
     * Says why a text cannot be the new name of a symbol, whatever the file holds.
     *
     * @param newName the text
     * @return the reason, or {@code null} when a {@code #define} accepts it
     */
    @Nullable
    static String wrong(@NotNull final String newName) {
        if (!XiniSymbols.isValidName(newName)) {
            return "`" + newName + "` cannot be the name of a symbol: use letters a to z, digits, `_` and dots between "
                    + "its parts.";
        }
        return XiniSymbols.isReservedForFiles(newName) ? "Names that start with `" + first(newName)
                + "` belong to XINI, and a file cannot define them." : null;
    }

    /**
     * Says that the application may set a symbol too.
     *
     * <p>It cannot when the file defines the symbol first and without a condition: that would be an error.
     *
     * @param load the load of the requesting document
     * @param name the name that the symbol had
     * @return the sentence, or {@code null} when the symbol belongs to the file alone
     */
    @Nullable
    static String notice(@NotNull final NavigationLoad load, @NotNull final String name) {
        final XiniDocument document = PreprocessorSymbols.document(load);
        if (document == null) {
            return null;
        }
        final ActiveItems items = load.load().evaluator().get(XiniModelQueries.ACTIVE_ITEMS,
                new FileKey(load.load().key(), load.document()));
        for (final PreprocessorSymbols.Occurrence occurrence : PreprocessorSymbols.occurrences(
                document.syntax().root(), load.cancellation())) {
            if (occurrence.name().equals(name)) {
                return occurrence.defines() && items.branchAt(occurrence.range().start()) < 0 ? null
                        : "This file also reads `" + name + "` where no `#define` came before. If your application "
                        + "sets it, change it there too.";
            }
        }
        return null;
    }

    /**
     * Collects the places of a symbol.
     *
     * @param load the load of the file
     * @param target the renamed symbol
     * @param newName the name that it gets
     * @param obstacles receives what is in the way
     * @return the places in no particular order
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    static List<NamePlace> collect(@NotNull final NavigationLoad load, @NotNull final NameTarget.SymbolTarget target,
                                   @NotNull final String newName, @NotNull final List<NameObstacle> obstacles) {
        final XiniDocument document = Objects.requireNonNull(PreprocessorSymbols.document(load), "document");
        final RenameSymbols search = new RenameSymbols(load, target, document, newName, obstacles);
        final SiteIndex index = load.index(target.resource());
        if (index.all().size() >= ScriptSites.MAX_USES) {
            obstacles.add(new NameObstacle(target.resource(), TextRange.empty(0), null, "`" + document.unit().name()
                    + "` has too many names to change one of them safely.", true));
            return List.of();
        }
        if (host(load).find(newName) != null) {
            obstacles.add(new NameObstacle(target.resource(), TextRange.empty(0), null, "`" + newName
                    + "` is a symbol that the application sets, so nothing was renamed.", true));
            return List.of();
        }
        search.sites(index);
        final boolean conditional = search.directives();
        search.values();
        search.scripts(NameScan.known(index), conditional);
        return List.copyOf(search.places.values());
    }

    /**
     * Returns the symbols that a file has before its first line.
     *
     * @param load the load of the requesting document
     * @return the symbols of the application and of the language
     */
    @NotNull
    private static XiniSymbols host(@NotNull final NavigationLoad load) {
        final XiniDocument document = PreprocessorSymbols.document(load);
        final XiniSymbols symbols = Objects.requireNonNull(load.load().evaluator().inputOrNull(
                XiniModelQueries.LOAD_OPTIONS, load.load().key()), "options").symbols();
        return document == null ? symbols : symbols.withMinor(Math.max(0, document.detection().markerMinor()));
    }

    /**
     * Sorts the sites of the file into reads of the symbol and everything else.
     *
     * @param index the sites
     */
    private void sites(@NotNull final SiteIndex index) {
        for (final Site site : index.all()) {
            if (site instanceof final Site.SymbolUse use) {
                if (PreprocessorSymbols.plain(use.name()).equals(this.name)) {
                    this.reads.put(use.span().start(), use);
                } else if (use.state() != Site.SymbolState.INACTIVE) {
                    this.longer.add(use.span().start());
                }
            } else if (!(site instanceof Site.KeyValue)) {
                this.others.computeIfAbsent(site.nameSpan().range().packed(), _ -> new ArrayList<>(1)).add(site);
            }
        }
    }

    /**
     * Takes the names in directives, which name nothing but symbols.
     *
     * @return whether a condition decides if the symbol is defined
     */
    private boolean directives() {
        boolean conditional = false;
        for (final PreprocessorSymbols.Occurrence occurrence : PreprocessorSymbols.occurrences(
                this.document.syntax().root(), this.load.cancellation())) {
            if (occurrence.defines()) {
                this.defined.add(occurrence.name());
            }
            this.branched |= occurrence.name().equals(this.name) && this.isBranched(occurrence.range());
            if (occurrence.name().equals(this.newName)) {
                this.obstacle(occurrence.range(), "`" + this.newName + "` is a symbol of this file already, so nothing "
                        + "was renamed.");
            } else if (occurrence.name().equals(this.name)) {
                conditional |= occurrence.kind() == DocumentHighlightKind.WRITE
                        && this.items.branchAt(occurrence.range().start()) >= 0;
                this.place(occurrence.range(), this.newName, false);
            }
        }
        return conditional;
    }

    /**
     * Takes the values that are nothing but the name.
     */
    private void values() {
        for (final PreprocessorSymbols.Occurrence value : PreprocessorSymbols.values(this.document,
                this.load.cancellation())) {
            if (value.name().equals(this.name)) {
                this.branched |= this.isBranched(value.range());
                this.whole.add(value.range());
            }
            if (value.name().equals(this.newName)) {
                this.obstacle(value.range(), "`" + this.newName + "` is read here already and would mean this symbol, "
                        + "so nothing was renamed.");
            } else if (value.name().equals(this.name) && !this.others.containsKey(first(value).packed())) {
                this.readable(value.range());
                this.place(value.range(), this.newName, false);
            } else if (this.defined.contains(value.name())) {
                this.longer.add(value.range().start());
            }
        }
    }

    /**
     * Searches the scripts and everything that an error hides.
     *
     * @param known the ranges of the names whose meaning is known
     * @param conditional whether a condition decides if the symbol is defined
     */
    private void scripts(@NotNull final Set<Long> known, final boolean conditional) {
        final String[] old = this.name.split("\\.");
        final String[] fresh = this.newName.split("\\.");
        final Pattern hidden = Pattern.compile("(?<![\\w.])" + Pattern.quote(this.name) + "(?!\\w)");
        final List<SyntaxToken> declared = new ArrayList<>();
        boolean other = PreludeNames.minorOf(this.name) != PreludeNames.ABSENT;
        SyntaxToken start = null;
        final Set<Integer> done = new HashSet<>(this.places.keySet());
        int count = 0;
        for (final SyntaxToken token : NameScan.syntax(this.load, this.file, this.document).root()
                .descendantTokens()) {
            if (++count % POLL_INTERVAL == 0) {
                this.load.cancellation().checkCancelled();
            }
            if (!token.span().unit().equals(this.document.unit().id()) || NameScan.COMMENTS.contains(token.kind())
                    || done.contains(token.range().start()) || this.longer.contains(token.range().start())) {
                continue;
            }
            if (declares(token)) {
                final String text = ScriptIdentifiers.normalize(token.text());
                if (text.equals(old[0])) {
                    other = true;
                    this.branched |= this.isBranched(token.range());
                }
                if (text.equals(this.newName)) {
                    this.obstacle(token.range(), "`" + this.newName + "` is declared in this file, and a symbol cannot "
                            + "have the name of a declaration, so nothing was renamed.");
                } else if (text.equals(this.name)) {
                    declared.add(token);
                } else if (fresh.length > 1 && text.equals(fresh[0])) {
                    start = token;
                }
                continue;
            }
            if (!ScriptSites.inScript(token.parent())) {
                if ((isBroken(token) || PreprocessorSymbols.isMalformed(token))
                        && hidden.matcher(token.text()).find()) {
                    this.obstacle(token.range(), "`" + this.name + "` also stands here, and an error in this file "
                            + "hides what it means.");
                }
                continue;
            }
            if (canRead(token)) {
                if (end(token, old) >= 0) {
                    this.read(token, end(token, old), known);
                } else if (end(token, fresh) >= 0) {
                    this.taken(token, known);
                }
            }
        }
        if (other && this.branched && !this.whole.isEmpty()) {
            this.obstacle(this.whole.getFirst(), "`" + this.name + "` has another meaning in this file too, and a "
                    + "condition decides which of the two is read here, so nothing was renamed.");
        }
        if (conditional && !(this.reads.isEmpty() && this.rivals.isEmpty())) {
            for (final SyntaxToken rival : declared.isEmpty() ? this.rivals : declared) {
                this.obstacle(rival.range(), "This is another `" + this.name + "`, and a condition decides which of "
                        + "the two this file means, so nothing was renamed.");
            }
        }
        if (start != null && !this.reads.isEmpty()) {
            this.obstacle(start.range(), "`" + fresh[0] + "` is declared in this file, and `" + this.newName
                    + "` would mean a part of it, so nothing was renamed.");
        }
        for (final Site.SymbolUse use : this.reads.values()) {
            if (!this.places.containsKey(use.span().start())) {
                this.unclear(use.span().range());
            }
        }
    }

    /**
     * Decides what a present name in a script needs.
     *
     * @param token the name or its first part
     * @param end the end of the name
     * @param known the ranges of the names whose meaning is known
     */
    private void read(@NotNull final SyntaxToken token, final int end, @NotNull final Set<Long> known) {
        final TextRange range = TextRange.of(token.range().start(), end);
        final Site.SymbolUse use = this.reads.get(range.start());
        if (use != null && use.state() != Site.SymbolState.INACTIVE) {
            if (range.length() != this.name.length()) {
                this.unclear(range);
                return;
            }
            this.readable(range);
            final boolean pair = this.load.index(this.file).isShorthand(use.span());
            this.place(range, pair ? this.name + ": " + this.newName : this.newName, pair);
        } else if (!known.contains(token.range().packed())) {
            if (this.items.isActive(range.start())) {
                this.unclear(range);
            } else {
                this.obstacle(range, "`" + this.name + "` also stands in this branch, which is not active, so its "
                        + "meaning is not known.");
            }
        } else if (this.isShared(token)) {
            this.rivals.add(token);
        }
    }

    /**
     * Notes a new name that already stands in a script and would get, or take away, the meaning of the symbol.
     *
     * @param token the name or its first part
     * @param known the ranges of the names whose meaning is known
     */
    private void taken(@NotNull final SyntaxToken token, @NotNull final Set<Long> known) {
        if (!known.contains(token.range().packed())) {
            this.obstacle(token.range(), this.items.isActive(token.range().start())
                    ? "`" + this.newName + "` stands here already, and it is not known what it means."
                    : "`" + this.newName + "` stands in this branch already, which is not active, so nothing was "
                    + "renamed.");
        } else if (this.isShared(token)) {
            this.obstacle(token.range(), "`" + this.newName + "` means something else here already, so nothing was "
                    + "renamed.");
        }
    }

    /**
     * Reports whether a name in a script means something that a symbol of the same name can hide: an item, an import
     * or a name of the standard library. A local hides the symbol instead, and a field is never read by its bare name.
     *
     * @param token the name
     * @return whether it does
     */
    private boolean isShared(@NotNull final SyntaxToken token) {
        for (final Site site : this.others.getOrDefault(token.range().packed(), List.of())) {
            if (site instanceof Site.ItemUse || site instanceof Site.BuiltInName || site instanceof Site.QuantityName
                    || site instanceof final Site.CallName call && !call.method() && !call.declaration()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a place stands in a branch of a condition, active or not.
     *
     * @param range the place
     * @return whether it does
     */
    private boolean isBranched(@NotNull final TextRange range) {
        return this.items.isConditional(range.start());
    }

    /**
     * Refuses a new name that no script and no value can read.
     *
     * @param range the place that reads the symbol
     */
    private void readable(@NotNull final TextRange range) {
        final String first = first(this.newName);
        if (XiniKindSets.SCRIPT_RESERVED_WORDS.contains(first) || NUMBERS.contains(first)) {
            this.obstacle(range, "`" + first + "` is a word of the language and cannot be read as a symbol.");
        }
    }

    /**
     * Notes a place that nobody can tell the meaning of.
     *
     * @param range the place
     */
    private void unclear(@NotNull final TextRange range) {
        this.obstacle(range, "`" + this.name + "` also stands here, and it is not known what it names.");
    }

    /**
     * Adds a place to write.
     *
     * @param range the range of the name
     * @param replacement the text that takes its place
     * @param pair whether a shorthand becomes a pair
     */
    private void place(@NotNull final TextRange range, @NotNull final String replacement, final boolean pair) {
        final FileRange host = this.host(range);
        if (host == null) {
            this.unclear(range);
        } else {
            this.places.put(range.start(), new NamePlace(this.file, range, replacement, pair, host));
        }
    }

    /**
     * Adds a place in the way.
     *
     * @param range the place
     * @param reason why it is in the way
     */
    private void obstacle(@NotNull final TextRange range, @NotNull final String reason) {
        this.obstacles.add(new NameObstacle(this.file, range, this.host(range), reason, true));
    }

    /**
     * Returns a range as the editor knows it.
     *
     * @param range the range in the file
     * @return the range, or {@code null} when the editor does not know it
     */
    @Nullable
    private FileRange host(@NotNull final TextRange range) {
        return this.load.load().locate(Span.of(this.document.unit().id(), range));
    }

    /**
     * Returns the first part of a name.
     *
     * @param name the name
     * @return the part before the first dot
     */
    @NotNull
    private static String first(@NotNull final String name) {
        final int dot = name.indexOf('.');
        return dot < 0 ? name : name.substring(0, dot);
    }

    /**
     * Returns the range of the first part of a value that is one name.
     *
     * @param value the value
     * @return the range before the first dot
     */
    @NotNull
    private static TextRange first(@NotNull final PreprocessorSymbols.Occurrence value) {
        final int start = value.range().start();
        return TextRange.of(start, start + first(value.name()).length());
    }

    /**
     * Compares the names from a token on with the parts of a symbol.
     *
     * @param token the first name
     * @param parts the parts
     * @return the end of the last part, or {@code -1} when the names are others
     */
    private static int end(@NotNull final SyntaxToken token, @NotNull final String @NotNull [] parts) {
        SyntaxToken at = token;
        for (int part = 0; part < parts.length; part++) {
            if (part > 0) {
                final SyntaxToken dot = at.nextToken();
                at = dot == null || !dot.kind().equals(XiniKind.DOT.kind()) ? null : dot.nextToken();
            }
            if (at == null || !ScriptIdentifiers.normalize(at.text()).equals(parts[part])) {
                return -1;
            }
        }
        return at.range().end();
    }

    /**
     * Reports whether a name in a script can read a symbol where it stands.
     *
     * @param token a token
     * @return {@code false} for a member, for the name of a type or module, and for everything that is no name
     */
    private static boolean canRead(@NotNull final SyntaxToken token) {
        if (!token.kind().equals(XiniKind.IDENT.kind())
                || token.parent().kind().equals(XiniKind.TYPE_REFERENCE.kind())
                || token.parent().kind().equals(XiniKind.TYPE_QUALIFIER.kind())) {
            return false;
        }
        final SyntaxToken before = token.previousToken();
        final SyntaxToken after = token.nextToken();
        return (before == null || !before.kind().equals(XiniKind.DOT.kind())
                && !before.kind().equals(XiniKind.COLON_COLON.kind()))
                && (after == null || !after.kind().equals(XiniKind.COLON_COLON.kind()));
    }

    /**
     * Reports whether a token is the name that an item, an import or a quantity type gets in this file.
     *
     * @param token the token
     * @return whether it is
     */
    private static boolean declares(@NotNull final SyntaxToken token) {
        final SyntaxNode node = token.parent();
        final XiniKind kind = XiniKind.of(node.kind());
        if (kind == null) {
            return false;
        }
        final SyntaxToken name = switch (kind) {
            case CONST_DECL -> new ConstDeclView(node).nameToken();
            case STRUCT_DECL -> new StructDeclView(node).nameToken();
            case ENUM_DECL -> new EnumDeclView(node).nameToken();
            case TYPE_ALIAS_DECL -> new TypeAliasDeclView(node).nameToken();
            case EXTERN_FN_DECL -> new ExternFnDeclView(node).nameToken();
            case EXTERN_CAPABILITY_DECL -> new ExternCapabilityDeclView(node).nameToken();
            case UNIT_DECLARATION -> new UnitDeclarationView(node).nameToken();
            case USE_DECL -> {
                final UseDeclView use = new UseDeclView(node);
                yield use.aliasToken() == null ? use.nameToken() : use.aliasToken();
            }
            case FN_DECL -> node.parent() != null && node.parent().kind().equals(XiniKind.IMPL_DECL.kind()) ? null
                    : new FnDeclView(node).nameToken();
            default -> null;
        };
        return name != null && name.range().equals(token.range());
    }

    /**
     * Reports whether a token stands in a part of the file that could not be read.
     *
     * @param token the token
     * @return whether it does
     */
    private static boolean isBroken(@NotNull final SyntaxToken token) {
        for (final SyntaxNode node : token.ancestors()) {
            if (node.kind().equals(XiniKind.ERROR.kind())) {
                return true;
            }
        }
        return false;
    }
}
