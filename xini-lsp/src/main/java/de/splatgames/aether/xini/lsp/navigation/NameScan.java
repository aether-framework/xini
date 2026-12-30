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

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.IntPredicate;

/**
 * Finds the places where a name is written and nobody can say what it means there.
 *
 * <p>A name in a branch that is not taken, in a file with a syntax error or in a script that is not checked has no
 * meaning that could be looked up, and neither has a name that does not resolve. A value whose type is an enum can name
 * a variant as text. A rename that passed over such a place could change what the file means. The same holds for a
 * place without a meaning where the new name stands already, and for a name that is declared under a condition and read
 * outside of it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class NameScan {

    /**
     * Tokens visited between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Kinds of tokens that only document.
     */
    static final Set<SyntaxKind> COMMENTS = kinds(XiniKind.HASH_COMMENT, XiniKind.SEMI_COMMENT,
            XiniKind.LINE_COMMENT, XiniKind.BLOCK_COMMENT, XiniKind.DOC_COMMENT, XiniKind.DOC_LINE,
            XiniKind.INNER_DOC_LINE);

    /**
     * Kinds of tokens that hold plain text; in a script they never name anything.
     */
    private static final Set<SyntaxKind> TEXTS = kinds(XiniKind.STRING, XiniKind.RAW_STRING, XiniKind.TEXT_BLOCK,
            XiniKind.RAW_TEXT_BLOCK, XiniKind.TEMPLATE_TEXT);

    /**
     * Kinds of nodes outside a script whose names belong to types and units.
     */
    private static final Set<SyntaxKind> TYPES = kinds(XiniKind.TYPE_ANNOTATION, XiniKind.UNIT_DECLARATION,
            XiniKind.ERROR);

    /**
     * Kinds of lines that define a symbol or take it away.
     */
    private static final Set<SyntaxKind> SYMBOLS = kinds(XiniKind.DEFINE_DIRECTIVE, XiniKind.UNDEF_DIRECTIVE);

    /**
     * Kinds of literals that end in the name of a unit.
     */
    private static final Set<SyntaxKind> AMOUNTS = kinds(XiniKind.UNIT_LITERAL, XiniKind.DURATION_LITERAL,
            XiniKind.SIZE_LITERAL);

    /**
     * Kinds of nodes that a local cannot leave.
     */
    private static final Set<SyntaxKind> BODIES = kinds(XiniKind.FN_ITEM, XiniKind.CHECK_ITEM,
            XiniKind.COMPUTED_VALUE);

    /**
     * The load to search.
     */
    @NotNull
    private final NavigationLoad load;

    /**
     * The target whose name is searched.
     */
    @NotNull
    private final NameTarget target;

    /**
     * The normalized name.
     */
    @NotNull
    private final String name;

    /**
     * The name that the target gets, or {@code null} when only the present one is searched.
     */
    @Nullable
    private final String newName;

    /**
     * What was found so far.
     */
    @NotNull
    private final List<NameObstacle> found = new ArrayList<>();

    /**
     * Values whose type may name the target as text, by file and start.
     */
    @NotNull
    private final Map<ResourceId, NavigableMap<Integer, TextRange>> values = new HashMap<>();

    /**
     * Whether the load declares something else of the same name, or {@code null} before anybody asked.
     */
    @Nullable
    private Boolean rival;

    /**
     * Creates a search.
     *
     * @param load the load to search
     * @param target the target whose name is searched
     * @param name the normalized name
     * @param newName the name that the target gets, or {@code null} to search the present one only
     */
    private NameScan(@NotNull final NavigationLoad load, @NotNull final NameTarget target,
                     @NotNull final String name, @Nullable final String newName) {
        this.load = load;
        this.target = target;
        this.name = name;
        this.newName = newName;
    }

    /**
     * Finds the places of a load that nobody can tell the meaning of: where the present name stands, and where the new
     * one stands already.
     *
     * <p>The new name is searched only where names have no known meaning. Everywhere else the comparison of the loads
     * before and after the rename decides.
     *
     * @param load the load to search
     * @param target the target whose name is searched
     * @param name the normalized name
     * @param newName the name that the target gets
     * @param only the file that the target cannot leave, or {@code null} when other files can use the name
     * @return the places in graph order
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    static List<NameObstacle> in(@NotNull final NavigationLoad load, @NotNull final NameTarget target,
                                 @NotNull final String name, @NotNull final String newName,
                                 @Nullable final ResourceId only) {
        final NameScan scan = new NameScan(load, target, name, newName);
        if (scan.canBeText()) {
            scan.collectValues();
        }
        for (final XiniDocument document : load.load().graph().documents()) {
            final ResourceId resource = document.unit().resource();
            // an INI file has neither scripts nor types nor branches
            if (resource != null && (only == null || only.equals(resource)) && document.level() == XiniLevel.XINI) {
                load.cancellation().checkCancelled();
                final String text = ScriptIdentifiers.normalize(document.text());
                if (text.contains(name) || text.contains(newName)) {
                    scan.file(resource, document);
                }
            }
        }
        return List.copyOf(scan.found);
    }

    /**
     * Finds the files of a load that use a name as the target or as something that can take its place.
     *
     * <p>Beside a load that names the target, such a use has no known meaning, or it means what another module of the
     * same name declares. A local, a key or a declaration of another module with this name is no such use.
     *
     * @param load the load to search
     * @param target the target whose name is searched
     * @param name the normalized name
     * @param module the name of the module that declares the target, or {@code null} when it has none
     * @return the files
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static Uses uses(@NotNull final NavigationLoad load, @NotNull final NameTarget target, @NotNull final String name,
                     @Nullable final String module) {
        final Set<ResourceId> own = new HashSet<>();
        final Set<ResourceId> others = new HashSet<>();
        for (final XiniDocument document : load.load().graph().documents()) {
            final ResourceId resource = document.unit().resource();
            if (resource == null || document.level() != XiniLevel.XINI
                    || !ScriptIdentifiers.normalize(document.text()).contains(name)) {
                continue;
            }
            final SiteIndex index = load.index(resource);
            final Set<Long> known = known(index);
            for (final Site site : index.all()) {
                final NameTarget named = NameTarget.nominal(site);
                if (target.equals(named)) {
                    own.add(resource);
                } else if (named != null && named.getClass() == target.getClass()
                        && Objects.equals(module, load.moduleName(NameTarget.home(named)))) {
                    known.remove(site.nameSpan().range().packed());
                }
            }
            final NameScan scan = new NameScan(load, target, name, null);
            int count = 0;
            for (final SyntaxToken token : syntax(load, resource, document).root().descendantTokens()) {
                if (++count % POLL_INTERVAL == 0) {
                    load.cancellation().checkCancelled();
                }
                if (!COMMENTS.contains(token.kind()) && scan.isCode(token, ScriptSites.inScript(token.parent()))) {
                    scan.token(resource, token, name, known, "", true);
                }
            }
            if (!scan.found.isEmpty()) {
                others.add(resource);
            }
        }
        return new Uses(own, others);
    }

    /**
     * Finds the places of one file that hold a name and that the load passes over.
     *
     * <p>A name in a script, a type or a unit is firm, because it means something there. Plain text and the names of
     * keys are not: they may stand for something else.
     *
     * @param load a load that reads the file
     * @param target the target whose name is searched
     * @param name the normalized name
     * @param file the file
     * @param document its document
     * @param hidden tells for an offset whether the load passes over what stands there
     * @return the places in offset order
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    static List<NameObstacle> passedOver(@NotNull final NavigationLoad load, @NotNull final NameTarget target,
                                         @NotNull final String name, @NotNull final ResourceId file,
                                         @NotNull final XiniDocument document, @NotNull final IntPredicate hidden) {
        final NameScan scan = new NameScan(load, target, name, null);
        final boolean path = target instanceof NameTarget.PathTarget;
        int count = 0;
        for (final SyntaxToken token : syntax(load, file, document).root().descendantTokens()) {
            if (++count % POLL_INTERVAL == 0) {
                load.cancellation().checkCancelled();
            }
            if (!token.span().unit().equals(document.unit().id()) || COMMENTS.contains(token.kind())
                    || !hidden.test(token.range().start())) {
                continue;
            }
            final boolean script = ScriptSites.inScript(token.parent());
            if (script ? !TEXTS.contains(token.kind()) : path && isKey(token) || scan.isCode(token, false)) {
                scan.token(file, token, name, Set.of(), "", script || !isText(token) && !isKey(token));
            }
        }
        return List.copyOf(scan.found);
    }

    /**
     * Returns the syntax of a file with its scripts taken apart.
     *
     * @param load the load that reads the file
     * @param file the file
     * @param document its document
     * @return the syntax
     */
    @NotNull
    static SyntaxTree syntax(@NotNull final NavigationLoad load, @NotNull final ResourceId file,
                             @NotNull final XiniDocument document) {
        final SyntaxTree structured = load.load().evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX,
                new FileKey(load.load().key(), file)).tree();
        return structured == null ? document.syntax() : structured;
    }

    /**
     * Collects kinds into a set.
     *
     * @param kinds the kinds
     * @return their set
     */
    @NotNull
    @Unmodifiable
    private static Set<SyntaxKind> kinds(@NotNull final XiniKind... kinds) {
        final Set<SyntaxKind> set = new HashSet<>();
        for (final XiniKind kind : kinds) {
            set.add(kind.kind());
        }
        return Set.copyOf(set);
    }

    /**
     * Reports whether a value outside a script can name the target.
     *
     * @return whether the target is a variant, a field or a unit
     */
    private boolean canBeText() {
        return this.target instanceof NameTarget.VariantTarget || this.target instanceof NameTarget.FieldTarget
                || this.target instanceof NameTarget.UnitTarget;
    }

    /**
     * Notes every value, also one that another file overrides, whose key has a type that a file declares.
     */
    private void collectValues() {
        final Set<XiniPath> seen = new HashSet<>();
        for (final ResourceId file : this.load.files()) {
            for (final XiniPath path : this.load.paths(file)) {
                this.load.cancellation().checkCancelled();
                if (!seen.add(path)) {
                    continue;
                }
                final List<Declaration> all = new ArrayList<>(this.load.occurrences(path));
                all.addAll(this.load.locals(path));
                if (all.stream().anyMatch(this::hasDeclaredType)) {
                    for (final Declaration declaration : all) {
                        final Span value = declaration.valueSpan();
                        if (value != null) {
                            this.values.computeIfAbsent(declaration.resource(), _ -> new TreeMap<>())
                                    .put(value.start(), value.range());
                        }
                    }
                }
            }
        }
    }

    /**
     * Reports whether the type annotation of a key names a type that a file declares.
     *
     * @param declaration the declaration of the key
     * @return whether it does
     */
    private boolean hasDeclaredType(@NotNull final Declaration declaration) {
        final Span type = declaration.typeSpan();
        if (type == null) {
            return false;
        }
        for (final Site site : this.load.index(declaration.resource()).within(type.range())) {
            if (site instanceof Site.ItemUse || site instanceof Site.QuantityName) {
                return true;
            }
        }
        return false;
    }

    /**
     * Searches one file.
     *
     * @param file the file
     * @param document its document
     */
    private void file(@NotNull final ResourceId file, @NotNull final XiniDocument document) {
        final SiteIndex index = this.load.index(file);
        if (index.all().size() >= ScriptSites.MAX_USES) {
            this.found.add(new NameObstacle(file, TextRange.empty(0), null,
                    "`" + document.unit().name() + "` has too many names to change one of them safely.", true));
            return;
        }
        final FileKey key = new FileKey(this.load.load().key(), file);
        final SyntaxTree tree = syntax(this.load, file, document);
        final boolean checked = this.load.load().evaluator().get(XiniScriptQueries.SCOPES, this.load.load().key())
                .analysedFiles().contains(file);
        final ActiveItems items = this.load.load().evaluator().get(XiniModelQueries.ACTIVE_ITEMS, key);
        final boolean broken = !items.isEvaluated()
                || !BrokenElements.syntaxErrors(this.load.load(), file, document).isEmpty();
        final Set<Long> known = known(index);
        final boolean firm = this.hasRival();
        final TextRange around = this.target instanceof final NameTarget.LocalTarget local
                ? body(tree, local.binding()) : null;
        final SourceId unit = document.unit().id();
        int count = 0;
        for (final SyntaxToken token : tree.root().descendantTokens()) {
            if (++count % POLL_INTERVAL == 0) {
                this.load.cancellation().checkCancelled();
            }
            final TextRange range = token.range();
            if (!token.span().unit().equals(unit) || COMMENTS.contains(token.kind())
                    || around != null && !around.contains(range)) {
                continue;
            }
            final boolean script = ScriptSites.inScript(token.parent());
            if (script && TEXTS.contains(token.kind())) {
                continue;
            }
            final boolean inactive = !items.isActive(range.start());
            if (this.newName != null && (inactive || broken || !checked) && !isText(token)
                    && this.isCode(token, script)) {
                this.token(file, token, this.newName, known, inactive
                        ? "`" + this.newName + "` stands in this branch already, which is not active, so nothing was "
                        + "renamed."
                        : "`" + this.newName + "` stands here already, and it is not known what it means.", true);
            }
            final String reason;
            if (this.isTypedValue(file, range) && !script) {
                reason = "This value may mean `" + this.name + "`, and it cannot be told whether it does.";
            } else if (broken && (script || !isText(token) || this.canBeText())) {
                reason = "`" + this.name + "` also stands here, and an error in this file hides what it means.";
            } else if (inactive && this.isCode(token, script)) {
                reason = "`" + this.name + "` also stands in this branch, which is not active, so its meaning is not "
                        + "known.";
            } else if (!checked && this.isCode(token, script)) {
                reason = "`" + this.name + "` also stands here, and the scripts of this file are not checked.";
            } else if (AMOUNTS.contains(token.kind()) || token.kind().equals(XiniKind.IDENT.kind())
                    && (script || token.parent().kind().equals(XiniKind.TYPE_REFERENCE.kind()))) {
                reason = "`" + this.name + "` also stands here, and it is not known what it names.";
            } else {
                // a word that is only text, the name of a key, or punctuation
                continue;
            }
            this.token(file, token, this.name, known, reason, firm);
        }
        this.conditions(file, tree, index, items);
        this.symbols(file, tree, index, items);
    }

    /**
     * Notes a preprocessor symbol with the new name that a condition gives or takes away.
     *
     * <p>A declaration or an import cannot share its name with a symbol of its file. The loads before and after the
     * rename know only the symbols of the present conditions.
     *
     * @param file the file
     * @param tree its syntax
     * @param index its sites
     * @param items its branches
     */
    private void symbols(@NotNull final ResourceId file, @NotNull final SyntaxTree tree,
                         @NotNull final SiteIndex index, @NotNull final ActiveItems items) {
        if (this.newName == null || items.conditions().isEmpty() || !this.isDeclaredByName()) {
            return;
        }
        final Set<Long> own = new HashSet<>();
        for (final Site site : index.all()) {
            if (this.target.equals(NameTarget.nominal(site))) {
                own.add(site.nameSpan().range().packed());
            }
        }
        SyntaxToken symbol = null;
        boolean used = false;
        for (final SyntaxToken token : tree.root().descendantTokens()) {
            if (own.contains(token.range().packed())) {
                used |= !isQualified(token) || isImport(token);
            } else if (symbol == null && token.text().equals(this.newName) && items.branchAt(token.range().start()) >= 0
                    && SYMBOLS.contains(token.parent().kind())) {
                symbol = token;
            }
        }
        if (used && symbol != null) {
            this.add(file, symbol.span(), "`" + this.newName + "` is a symbol in this branch, and nothing else in the "
                    + "file can have its name, so nothing was renamed.", true);
        }
    }

    /**
     * Reports whether the target has a name of its own in a file and not only within a type.
     *
     * @return whether it is an item, a quantity type or an alias
     */
    private boolean isDeclaredByName() {
        return this.target instanceof NameTarget.ItemTarget || this.target instanceof NameTarget.QuantityTarget
                || this.target instanceof NameTarget.AliasTarget;
    }

    /**
     * Reports whether a name stands behind a double colon.
     *
     * @param token the name
     * @return whether a module or a type names it
     */
    private static boolean isQualified(@NotNull final SyntaxToken token) {
        final SyntaxToken before = token.previousToken();
        return before != null && before.kind().equals(XiniKind.COLON_COLON.kind());
    }

    /**
     * Notes the places that read a name outside of the branch that declares or imports it.
     *
     * <p>Without that branch such a place can mean something else that has the same name, such as an imported function.
     * The same holds the other way round: where the file also declares or imports something else of this name, a
     * condition decides which of the two a place means. A name behind a module cannot change its meaning so, and
     * neither can a member of a type.
     *
     * @param file the file
     * @param tree its syntax
     * @param index its sites
     * @param items its branches
     */
    private void conditions(@NotNull final ResourceId file, @NotNull final SyntaxTree tree,
                            @NotNull final SiteIndex index, @NotNull final ActiveItems items) {
        if (items.conditions().isEmpty() || !this.isDeclaredByName()) {
            return;
        }
        final Set<Long> own = new HashSet<>();
        final Set<Long> declaring = new HashSet<>();
        final Set<Long> others = new HashSet<>();
        for (final Site site : index.all()) {
            final NameTarget other = NameTarget.nominal(site);
            final long place = site.nameSpan().range().packed();
            if (this.target.equals(other)) {
                own.add(place);
            } else if (other instanceof NameTarget.ItemTarget || other instanceof NameTarget.QuantityTarget
                    || other instanceof NameTarget.AliasTarget) {
                others.add(place);
            } else {
                continue;
            }
            if (TargetSites.isDeclaration(site)) {
                declaring.add(place);
            }
        }
        final List<SyntaxToken> reads = new ArrayList<>();
        final List<TextRange> branches = new ArrayList<>();
        SyntaxToken rivalling = null;
        boolean declared = false;
        for (final SyntaxToken token : tree.root().descendantTokens()) {
            final long place = token.range().packed();
            final boolean declares = declaring.contains(place) || isImport(token);
            if (!own.contains(place)) {
                if (rivalling == null && declares && others.contains(place)
                        && ScriptIdentifiers.normalize(token.text()).equals(this.name)) {
                    rivalling = token;
                }
                continue;
            }
            if (declares) {
                declared = true;
                final int branch = items.branchAt(token.range().start());
                if (branch >= 0) {
                    branches.add(items.conditions().get(branch).body());
                }
            } else if (!isQualified(token)) {
                reads.add(token);
            }
        }
        if (declared && rivalling != null
                && (!branches.isEmpty() || items.branchAt(rivalling.range().start()) >= 0)) {
            this.add(file, rivalling.span(), "This is another `" + this.name + "`, and a condition decides which of "
                    + "the two this file means, so nothing was renamed.", true);
            return;
        }
        for (final TextRange branch : branches) {
            for (final SyntaxToken read : reads) {
                if (!branch.contains(read.range())) {
                    this.add(file, read.span(), "`" + this.name + "` is declared under a condition, and without it "
                            + "this name means something else, so nothing was renamed.", true);
                    return;
                }
            }
        }
    }

    /**
     * Reports whether a token stands in a {@code use} item.
     *
     * @param token the token
     * @return whether it does
     */
    private static boolean isImport(@NotNull final SyntaxToken token) {
        for (final SyntaxNode node : token.ancestors()) {
            if (node.kind().equals(XiniKind.USE_DECL.kind())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether the load declares something else of the same sort and name. A place that this load cannot tell
     * the meaning of can then mean the other declaration, whatever the place means in another load.
     *
     * @return whether it does
     */
    private boolean hasRival() {
        if (this.rival == null) {
            this.rival = false;
            for (final ResourceId file : this.load.files()) {
                for (final Site site : this.load.index(file).all()) {
                    final NameTarget other = TargetSites.isDeclaration(site) ? NameTarget.nominal(site) : null;
                    if (other != null && other.getClass() == this.target.getClass() && !other.equals(this.target)
                            && ScriptIdentifiers.normalize(this.load.text(file, site.nameSpan())).equals(this.name)) {
                        this.rival = true;
                        return true;
                    }
                }
            }
        }
        return this.rival;
    }

    /**
     * Adds the occurrences of a name in one token.
     *
     * @param file the file of the token
     * @param token the token
     * @param searched the normalized name
     * @param known the ranges of the names whose meaning is known
     * @param reason why an occurrence cannot be passed over
     * @param firm whether it stays in the way even if another load knows what it means
     */
    private void token(@NotNull final ResourceId file, @NotNull final SyntaxToken token, @NotNull final String searched,
                       @NotNull final Set<Long> known, @NotNull final String reason, final boolean firm) {
        final String text = token.text();
        final boolean word = token.kind().equals(XiniKind.IDENT.kind());
        if (word && !this.canStandAt(token)) {
            return;
        }
        if (word || text.indexOf(searched) < 0) {
            if (!known.contains(token.range().packed()) && (word ? ScriptIdentifiers.normalize(text).equals(searched)
                    : this.next(ScriptIdentifiers.normalize(text), 0, searched) >= 0)) {
                this.add(file, token.span(), reason, firm);
            }
            return;
        }
        for (int at = this.next(text, 0, searched); at >= 0; at = this.next(text, at + searched.length(), searched)) {
            final TextRange range = TextRange.of(token.range().start() + at,
                    token.range().start() + at + searched.length());
            if (!known.contains(range.packed())) {
                this.add(file, Span.of(token.span().unit(), range), reason, firm);
            }
        }
    }

    /**
     * Adds one obstacle.
     *
     * @param file the file
     * @param span the place
     * @param reason why it cannot be passed over
     * @param firm whether it stays in the way even if another load knows what it means
     */
    private void add(@NotNull final ResourceId file, @NotNull final Span span, @NotNull final String reason,
                     final boolean firm) {
        this.found.add(new NameObstacle(file, span.range(), this.load.load().locate(span), reason, firm));
    }

    /**
     * Finds the next place where a name is a word of its own.
     *
     * @param text the text
     * @param from the offset to start at
     * @param searched the normalized name
     * @return the offset, or {@code -1} when there is none
     */
    private int next(@NotNull final String text, final int from, @NotNull final String searched) {
        for (int at = text.indexOf(searched, from); at >= 0; at = text.indexOf(searched, at + 1)) {
            final int end = at + searched.length();
            if ((at == 0 || !this.continues(text.codePointBefore(at)))
                    && (end == text.length() || !this.continues(text.codePointAt(end)))) {
                return at;
            }
        }
        return -1;
    }

    /**
     * Reports whether a character beside the name makes it part of a longer one.
     *
     * @param character the character
     * @return whether it does; a unit stands between digits, as in {@code 1min30s}
     */
    private boolean continues(final int character) {
        return this.target instanceof NameTarget.UnitTarget ? Character.isLetter(character)
                : Character.isUnicodeIdentifierPart(character);
    }

    /**
     * Reports whether a name can mean the target where a token stands.
     *
     * @param token a name
     * @return {@code false} behind a dot or a double colon that asks for something else
     */
    private boolean canStandAt(@NotNull final SyntaxToken token) {
        final SyntaxToken before = token.previousToken();
        if (before == null) {
            return true;
        }
        if (before.kind().equals(XiniKind.DOT.kind())) {
            return this.target instanceof NameTarget.FieldTarget || this.target instanceof NameTarget.MethodTarget
                    || this.target instanceof NameTarget.UnitTarget || this.target instanceof NameTarget.PathTarget;
        }
        return !before.kind().equals(XiniKind.COLON_COLON.kind()) || this.target.onlyFile() == null
                && !(this.target instanceof NameTarget.FieldTarget);
    }

    /**
     * Reports whether a token whose meaning is not known can hold the name.
     *
     * @param token the token
     * @param script whether it stands in a script
     * @return whether it is part of a script, a type or a unit, or a value that can name the target
     */
    private boolean isCode(@NotNull final SyntaxToken token, final boolean script) {
        if (script) {
            return true;
        }
        if (isText(token) || token.kind().equals(XiniKind.KEY_TEXT.kind())) {
            return this.canBeText() && !isKey(token);
        }
        for (final SyntaxNode node : token.parent().ancestors()) {
            if (TYPES.contains(node.kind())) {
                return true;
            }
        }
        return TYPES.contains(token.parent().kind()) || AMOUNTS.contains(token.kind());
    }

    /**
     * Reports whether a token is the plain text of a value.
     *
     * @param token the token
     * @return whether it is
     */
    private static boolean isText(@NotNull final SyntaxToken token) {
        return token.kind().equals(XiniKind.BARE_VALUE.kind()) || TEXTS.contains(token.kind());
    }

    /**
     * Reports whether a token belongs to the name of a key.
     *
     * @param token the token
     * @return whether it does
     */
    private static boolean isKey(@NotNull final SyntaxToken token) {
        return token.parent().kind().equals(XiniKind.KEY_PATH.kind())
                || token.parent().kind().equals(XiniKind.SECTION_PATH.kind());
    }

    /**
     * Reports whether a range lies in a value that may name the target as text.
     *
     * @param file the file
     * @param range the range
     * @return whether it does
     */
    private boolean isTypedValue(@NotNull final ResourceId file, @NotNull final TextRange range) {
        final NavigableMap<Integer, TextRange> ranges = this.values.get(file);
        final Map.Entry<Integer, TextRange> value = ranges == null ? null : ranges.floorEntry(range.start());
        return value != null && value.getValue().contains(range);
    }

    /**
     * Collects the ranges of the names whose meaning is known.
     *
     * @param index the sites of a file
     * @return the packed ranges
     */
    @NotNull
    static Set<Long> known(@NotNull final SiteIndex index) {
        final Set<Long> known = new HashSet<>();
        for (final Site site : index.all()) {
            final boolean resolved = switch (site) {
                case Site.KeyValue _, Site.IncludePath _ -> false;
                case final Site.CallName call -> !call.weak() || call.key() != null;
                case final Site.ModulePart part -> part.target() != null;
                case final Site.SymbolUse symbol -> symbol.state() != Site.SymbolState.INACTIVE;
                default -> true;
            };
            if (resolved) {
                known.add(site.nameSpan().range().packed());
            }
        }
        return known;
    }

    /**
     * Finds the function, check or value around a local.
     *
     * @param tree the syntax of the file
     * @param offset the start of the local's first name
     * @return the range of the outermost one, or {@code null} when none is around
     */
    @Nullable
    private static TextRange body(@NotNull final SyntaxTree tree, final int offset) {
        TextRange found = null;
        for (final SyntaxToken token : tree.root().descendantTokens()) {
            if (token.range().start() == offset) {
                for (final SyntaxNode node : token.ancestors()) {
                    if (BODIES.contains(node.kind())) {
                        found = node.range();
                    }
                }
                return found;
            }
        }
        return null;
    }

    /**
     * The files of a load that use a name.
     *
     * @param own the files that name the target
     * @param others the files with a use that may mean the target or takes its place
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Uses(@NotNull @Unmodifiable Set<ResourceId> own, @NotNull @Unmodifiable Set<ResourceId> others) {

        /**
         * Copies the files.
         */
        @SuppressWarnings("RequireJavadocComplete")
        Uses {
            own = Set.copyOf(own);
            others = Set.copyOf(others);
        }
    }
}
