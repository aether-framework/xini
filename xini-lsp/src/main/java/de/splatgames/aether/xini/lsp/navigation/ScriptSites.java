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
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.xini.lsp.analysis.InactiveRegions;
import de.splatgames.aether.xini.lsp.analysis.XiniEditorLoad;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.CheckedScript;
import de.splatgames.aether.xini.script.ItemRef;
import de.splatgames.aether.xini.script.ScriptSyntax;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.check.CheckedBody;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirFunction;
import de.splatgames.aether.xini.script.hir.HirMethod;
import de.splatgames.aether.xini.script.hir.HirPattern;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.name.ReadSet;
import de.splatgames.aether.xini.script.name.ReadSite;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.ScriptModuleNames;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.name.WriteSite;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.BuiltinDeclaration;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.KeyFacts;
import de.splatgames.aether.xini.script.type.PreludeNames;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import de.splatgames.aether.xini.syntax.view.item.CheckItemView;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import de.splatgames.aether.xini.syntax.view.entry.ModifierView;
import de.splatgames.aether.xini.syntax.view.script.pattern.BindingPatternView;
import de.splatgames.aether.xini.syntax.view.script.expression.AnchorExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.CallExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.FieldExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.IndexExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ParenExprView;
import de.splatgames.aether.xini.syntax.view.script.statement.AssignStmtView;
import de.splatgames.aether.xini.syntax.view.script.expression.MethodCallExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.NameExprView;
import de.splatgames.aether.xini.syntax.view.script.pattern.NamePatternView;
import de.splatgames.aether.xini.syntax.view.script.type.NamedTypeView;
import de.splatgames.aether.xini.syntax.view.script.pattern.PatternView;
import de.splatgames.aether.xini.syntax.view.script.declaration.AttributeView;
import de.splatgames.aether.xini.syntax.view.script.declaration.FieldDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ParamView;
import de.splatgames.aether.xini.syntax.view.script.declaration.UseDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.VariantView;
import de.splatgames.aether.xini.syntax.view.script.type.TypeView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;

/**
 * The sites inside the checked script bodies of one file: key and section reads, uses of items and the names of items.
 *
 * <p>The bodies are those the script checker produces, never run: the computed value of every key definition of the
 * file, every function and check of a section, and every function, method and constant of a {@code script} block. One
 * iterative walk with an explicit stack visits the typed tree of each body, so a body at the parser's nesting limit
 * needs no deeper Java stack. A typed node spans its whole expression; the name of the item it refers to is the
 * matching identifier at the front of that span. The names of {@code use} items and the type names in script
 * annotations come from the script syntax, resolved through the file's own items, its {@code use} items and the
 * modules it can see. The names of the standard library come from {@link BuiltInSites}, those of
 * fields and methods from {@link MemberSites}.
 *
 * <p>Nothing of a secret body becomes a site: the computed value of a secret key and the body of a secret function
 * are skipped whole, and every site that overlaps a masked range of the file is dropped.
 *
 * <p>The walk over typed bodies duplicates the one of
 * {@code de.splatgames.aether.xini.script.internal.graph.HirMentions}, which is internal to its module and collects
 * other facts; a new form of typed node has to be added to both. The functions and checks of sections are found by the
 * same walk over the document tree as in {@code de.splatgames.aether.xini.script.internal.item.SectionItems}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptSites {

    /**
     * Steps between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Largest number of sites of one file; more are left out. A site is a few words of memory (about 150 bytes with its
     * span and its place in the set), so the limit costs about 150 MB at most, while a site covers at least two
     * characters of text: it answers every file up to about two megabytes completely, far beyond what the editors
     * open.
     */
    static final int MAX_SITES = 1_000_000;

    /**
     * Number of sites from which the uses of locals, variants, calls, methods, fields and keys are no longer taken;
     * the rest of {@link #MAX_SITES} is reserved for every other site, declarations and types among them, so that a
     * full collection loses those uses and never a declaration or a type.
     */
    static final int MAX_USES = 750_000;

    /**
     * Length of the slashes that start a documentation comment.
     */
    private static final int DOC_PREFIX = 3;

    /**
     * The load of the provider call.
     */
    @NotNull
    private final XiniEditorLoad load;

    /**
     * The file whose sites are collected.
     */
    @NotNull
    private final ResourceId file;

    /**
     * The file's model key.
     */
    @NotNull
    private final FileKey key;

    /**
     * The parsed file.
     */
    @NotNull
    private final XiniDocument document;

    /**
     * Masked ranges of the file.
     */
    @NotNull
    private final SecretView secrets;

    /**
     * Request cancellation.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * The query evaluator of the load.
     */
    @NotNull
    private final QueryEvaluator evaluator;

    /**
     * Name resolution of the load.
     */
    @NotNull
    private final ScriptScopes scopes;

    /**
     * The file's script items.
     */
    @NotNull
    private final ScriptItems items;

    /**
     * Significant tokens of the script syntax in offset order, or empty without one.
     */
    @NotNull
    private final List<SyntaxToken> tokens;

    /**
     * The names of the paths in the syntax tree.
     */
    @NotNull
    private final PathNames pathNames;

    /**
     * Finds the sites of fields and methods, or {@code null} when the checker gave no type table.
     */
    @Nullable
    private final MemberSites members;

    /**
     * Ranges of secret bodies as start and end pairs.
     */
    @NotNull
    private final List<int[]> secretBodies = new ArrayList<>();

    /**
     * The values that the body being walked assigns to secret keys, as disjoint ranges from start to end; their amounts
     * and units have no sites.
     */
    @NotNull
    private final TreeMap<Integer, Integer> secretAmounts = new TreeMap<>();

    /**
     * {@link #secretBodies} sorted and merged into disjoint ranges, or {@code null} while a body was added since.
     */
    private int @Nullable [] mergedBodies;

    /**
     * The parameters of the body being walked, closure parameters included.
     */
    @NotNull
    private final Set<LocalId> parameters = new HashSet<>();

    /**
     * Start offsets of the pattern nodes the checker typed as a binding.
     */
    @NotNull
    private final Set<Integer> bindingStarts = new HashSet<>();

    /**
     * Start offsets of the patterns the checker typed as anything but a binding: constants, literals, variants.
     */
    @NotNull
    private final Set<Integer> otherPatternStarts = new HashSet<>();

    /**
     * Start offsets of the names that a closure parameter binds, found in the syntax.
     */
    @NotNull
    private final Set<Integer> closureParameterStarts = new HashSet<>();

    /**
     * Start offsets of the names in binding and shorthand field patterns, by normalised name.
     */
    @NotNull
    private final Map<String, TreeSet<Integer>> patternNames = new HashMap<>();

    /**
     * Start offsets of the parameter names of functions and methods, by normalised name.
     */
    @NotNull
    private final Map<String, TreeSet<Integer>> parameterNames = new HashMap<>();

    /**
     * The locals that the body being walked binds, by the start offset of the binding name.
     */
    @NotNull
    private final Map<Integer, LocalId> bound = new HashMap<>();

    /**
     * The binding of every binding name that shares its local with an earlier one, such as the second {@code v} in
     * {@code A(v) | B(v)}, by the start offset of the name.
     */
    @NotNull
    private final Map<Integer, Integer> sharedBindings = new HashMap<>();

    /**
     * Reads and assignments of locals in the body being walked, resolved when the body is done.
     */
    @NotNull
    private final List<PendingLocal> pendingLocals = new ArrayList<>();

    /**
     * Changed places of the body being read, whose fields are known once the type of the local is.
     */
    @NotNull
    private final List<PendingPlace> pendingPlaces = new ArrayList<>();

    /**
     * Types of the locals of the body being read.
     */
    @NotNull
    private final Map<LocalId, CheckType> localTypes = new HashMap<>();

    /**
     * Written types of the locals of all bodies read so far, by the start of the first name that binds them.
     */
    @NotNull
    private final Map<Integer, String> typesByBinding = new HashMap<>();

    /**
     * The accepted declarations of the file by the start of their name, read on the first variant declaration.
     */
    @Nullable
    private TreeMap<Integer, ScriptItems.Declaration> declarationsByName;

    /**
     * Built-in names that the file declares once more, which is an error.
     */
    @NotNull
    private final Set<String> redeclared;

    /**
     * Members of the library by the normalised name that a {@code use} item of the file gives them.
     */
    @NotNull
    private final Map<String, String> libraryNames = new HashMap<>();

    /**
     * Ranges of the root document's inactive branches, empty for any other file.
     */
    @NotNull
    private final List<TextRange> inactive;

    /**
     * The file's {@code use} items, read on first need.
     */
    @Nullable
    private List<UseBinding> useBindings;

    /**
     * The aliases that the {@code use} items of the file introduce, by name, or {@code null} before the first question.
     */
    @Nullable
    private Map<String, Span> aliases;

    /**
     * Items an unqualified type name resolved to through the {@code use} items, by name; a name that resolved to
     * nothing maps to {@code null}.
     */
    @NotNull
    private final Map<String, XiniSymbol.Item> importedTypes = new HashMap<>();

    /**
     * Quantity types an unqualified type name resolved to through the {@code use} items, by name.
     */
    @NotNull
    private final Map<String, QuantityDeclaration> importedQuantities = new HashMap<>();

    /**
     * Collected sites, without duplicates, in discovery order.
     */
    @NotNull
    private final Set<Site> found = new LinkedHashSet<>();

    /**
     * Steps taken, for the cancellation poll.
     */
    private int steps;

    /**
     * Spans where a body reads a symbol.
     */
    @NotNull
    private final List<Span> symbolReads = new ArrayList<>();

    /**
     * Prepares a collection.
     *
     * @param load the load of the provider call
     * @param file the file whose sites are collected
     * @param document the parsed file
     * @param secrets masked ranges of the file
     * @param scopes name resolution of the load
     * @param tree the script syntax of the file, or {@code null}
     */
    private ScriptSites(@NotNull final XiniEditorLoad load, @NotNull final ResourceId file,
                        @NotNull final XiniDocument document, @NotNull final SecretView secrets,
                        @NotNull final ScriptScopes scopes, @Nullable final SyntaxTree tree) {
        this.load = load;
        this.file = file;
        this.key = new FileKey(load.key(), file);
        this.document = document;
        this.secrets = secrets;
        this.cancellation = load.cancellation();
        this.evaluator = load.evaluator();
        this.scopes = scopes;
        this.items = this.evaluator.get(XiniScriptQueries.SCRIPT_ITEMS, this.key);
        this.redeclared = redeclared(this.items);
        this.items.preludeUses().forEach(use -> this.libraryNames.put(use.localName().text(), use.name().text()));
        this.inactive = file.equals(load.rootFile().resource()) ? InactiveRegions.of(load) : List.of();
        this.tokens = tree == null ? List.of() : this.tokensOf(tree);
        this.pathNames = new PathNames(tree == null ? null : tree.root(), document.unit().id(), this.cancellation);
        final TypeTable table = this.guarded(() -> this.evaluator.get(XiniScriptQueries.TYPE_TABLE, load.key()));
        this.members = table == null ? null : new MemberSites(table, this.pathNames, file);
    }

    /**
     * Collects the script sites of one file of a load.
     *
     * @param load the load of the provider call; loaded
     * @param file a file the load read
     * @param document the parsed file
     * @param entries the model's entries of the file
     * @param secrets masked ranges of the file
     * @param symbolReads receives the spans where a body reads a symbol
     * @return the sites in discovery order, empty when the file's scripts are not analysed
     * @throws NullPointerException if an argument is {@code null}
     * @throws CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    static List<Site> of(@NotNull final XiniEditorLoad load, @NotNull final ResourceId file,
                         @NotNull final XiniDocument document, @NotNull final FileEntries entries,
                         @NotNull final SecretView secrets, @NotNull final List<Span> symbolReads) {
        Objects.requireNonNull(load, "load");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(entries, "entries");
        Objects.requireNonNull(secrets, "secrets");
        Objects.requireNonNull(symbolReads, "symbolReads");
        final ScriptScopes scopes = load.evaluator().get(XiniScriptQueries.SCOPES, load.key());
        if (!scopes.analysedFiles().contains(file)) {
            return List.of();
        }
        final ScriptSyntax syntax = load.evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX,
                new FileKey(load.key(), file));
        final ScriptSites sites = new ScriptSites(load, file, document, secrets, scopes, syntax.tree());
        if (syntax.tree() != null) {
            sites.closureParameters(syntax.tree().root());
            sites.bindingNames(syntax.tree().root());
        }
        sites.keys(entries);
        sites.sectionItems(syntax.tree() == null ? document.syntax().root() : syntax.tree().root(), entries);
        sites.blockItems();
        if (syntax.tree() != null) {
            sites.typeNames(syntax.tree().root());
            sites.wildcards();
        }
        symbolReads.addAll(sites.symbolReads);
        return sites.result();
    }

    /**
     * Returns the source spelling of an item's name, read at its declaration.
     *
     * @param load the load that declares the item
     * @param item an item of the load
     * @return the normalised name, or {@code null} when the declaration is not found
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    static String nameOf(@NotNull final XiniEditorLoad load, @NotNull final XiniSymbol.Item item) {
        Objects.requireNonNull(load, "load");
        Objects.requireNonNull(item, "item");
        final XiniDocument declaring = load.graph().find(item.file());
        if (declaring == null) {
            return null;
        }
        final ScriptItems declared = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS,
                new FileKey(load.key(), item.file()));
        for (final ScriptItems.Declaration declaration : declared.declarations()) {
            if (declaration.symbol().equals(item)) {
                final String text = textOf(declaring, declaration.nameSpan());
                return text == null ? null : ScriptIdentifiers.normalize(text);
            }
        }
        return null;
    }

    /**
     * Walks the computed value of every key definition of the file.
     *
     * @param entries the model's entries of the file
     */
    private void keys(@NotNull final FileEntries entries) {
        final Set<XiniPath> seen = new LinkedHashSet<>();
        for (final Declaration declaration : entries.declarations()) {
            this.poll();
            if (!declaration.resource().equals(this.file) || !(declaration.value() instanceof XiniValue.Script)) {
                continue;
            }
            final Span value = declaration.valueSpan();
            final KeyDefinition definition = new KeyDefinition(this.key, declaration.path());
            if (declaration.isSecret() || this.evaluator.get(XiniScriptQueries.KEY_FACTS, definition).secret()) {
                this.secret(value == null ? declaration.span() : value);
                continue;
            }
            if (seen.add(declaration.path())) {
                this.checkedKey(definition);
            }
        }
    }

    /**
     * Walks the body of every function and check of a section.
     *
     * @param root the root of the file's syntax
     * @param entries the model's entries of the file, which know the decoded section paths
     */
    private void sectionItems(@NotNull final SyntaxNode root, @NotNull final FileEntries entries) {
        final Map<Integer, XiniPath> headers = new HashMap<>();
        for (final SectionDeclaration section : entries.sections()) {
            headers.put(section.span().start(), section.path());
        }
        for (final SyntaxNode node : root.descendants()) {
            this.poll();
            if (node.kind().equals(XiniKind.ENTRY.kind())) {
                final EntryView entry = new EntryView(node);
                if (hasSecret(entry.modifiers()) && entry.value() != null) {
                    this.secret(entry.value().syntax().span());
                }
                continue;
            }
            final boolean check = node.kind().equals(XiniKind.CHECK_ITEM.kind());
            if (!check && !node.kind().equals(XiniKind.FN_ITEM.kind())) {
                continue;
            }
            final boolean written = check ? hasSecret(new CheckItemView(node).modifiers())
                    : hasSecret(new FunctionItemView(node).modifiers());
            if (written) {
                this.secret(node.span());
            }
            final SyntaxToken nameToken = check ? new CheckItemView(node).nameToken()
                    : new FunctionItemView(node).nameToken();
            final XiniPath section = sectionOf(node, headers);
            final String name = check ? new CheckItemView(node).name() : new FunctionItemView(node).name();
            final XiniPath path = section == null || name == null || name.isEmpty()
                    || section.length() == XiniPath.MAX_LENGTH ? null
                    : section.child(ScriptIdentifiers.normalize(name));
            if (!written && nameToken != null && nameToken.kind().equals(XiniKind.IDENT.kind())) {
                this.add(new Site.CallName(false, true, false, check ? null : path, nameToken.span(), this.file));
            }
            if (written || path == null) {
                continue;
            }
            final KeyDefinition definition = new KeyDefinition(this.key, path);
            if (this.evaluator.get(XiniScriptQueries.KEY_FACTS, definition).secret()) {
                this.secret(node.span());
                continue;
            }
            this.secretWrites(node, section);
            this.checkedKey(definition);
        }
    }

    /**
     * Masks the value of every assignment in a body whose target is a secret key of the section, written as
     * {@code self.key} or {@code self.key[index]}.
     *
     * <p>The checked body keeps only an assignment it accepts; a refused one, such as an element assignment to a key
     * or a write outside a {@code mut fn}, leaves no trace there. The value is masked from the syntax, so that no
     * name inside it answers, whatever the checker made of the write.
     *
     * @param body the function or check
     * @param section the section the body belongs to
     */
    private void secretWrites(@NotNull final SyntaxNode body, @NotNull final XiniPath section) {
        for (final SyntaxNode node : body.descendants()) {
            this.poll();
            if (!node.kind().equals(XiniKind.ASSIGN_STMT.kind())) {
                continue;
            }
            final AssignStmtView assignment = new AssignStmtView(node);
            if (assignment.value() != null && assignment.place() != null
                    && this.isSecretKey(selfKey(assignment.place(), section))) {
                this.secret(assignment.value().syntax().span());
            }
        }
    }

    /**
     * Finds the key that a place writes through {@code self}.
     *
     * @param place the target of an assignment
     * @param section the section that {@code self} stands for
     * @return the key path, or {@code null} when the place is no field path of {@code self}
     */
    @Nullable
    private static XiniPath selfKey(@NotNull final ExprView place, @NotNull final XiniPath section) {
        final List<String> names = new ArrayList<>();
        ExprView at = place;
        while (true) {
            if (at instanceof final IndexExprView index) {
                names.clear();
                at = index.receiver();
            } else if (at instanceof final FieldExprView field && field.nameToken() != null) {
                names.addFirst(ScriptIdentifiers.normalize(field.nameToken().text()));
                at = field.receiver();
            } else if (at instanceof final ParenExprView paren) {
                at = paren.inner();
            } else {
                break;
            }
        }
        if (!(at instanceof final AnchorExprView anchor) || anchor.anchor() != AnchorExprView.Anchor.SELF
                || names.isEmpty()) {
            return null;
        }
        XiniPath path = section;
        for (final String name : names) {
            if (path.length() == XiniPath.MAX_LENGTH || name.isEmpty()) {
                return null;
            }
            path = path.child(name);
        }
        return path;
    }

    /**
     * Reports whether a path names a secret key, by the definition that the checker uses for it.
     *
     * @param path the key path, or {@code null}
     * @return whether the path is a secret key
     */
    private boolean isSecretKey(@Nullable final XiniPath path) {
        if (path == null) {
            return false;
        }
        final KeyFacts facts = this.guarded(() -> this.evaluator.get(XiniScriptQueries.KEY_TYPE,
                new KeyRef(this.load.key(), path)));
        return facts != null && facts.secret();
    }

    /**
     * Walks the items of the file's {@code script} blocks: their names, bodies, reads and {@code use} items.
     */
    private void blockItems() {
        if (!this.items.isAnalysed()) {
            return;
        }
        for (final ScriptItems.Declaration capability : this.items.capabilities()) {
            this.add(new Site.ModulePart(capability.symbol().name().text(), null, capability.nameSpan(), this.file,
                    false, false));
        }
        for (final ScriptItems.Declaration declaration : this.items.declarations()) {
            this.poll();
            if (!declaration.isAccepted()) {
                continue;
            }
            final XiniSymbol.Item item = declaration.symbol();
            this.add(new Site.ItemName(item, declaration.nameSpan()));
            final String name = textOf(this.document, declaration.nameSpan());
            if (name == null) {
                continue;
            }
            final ItemRef ref = new ItemRef(this.key, ScriptIdentifiers.normalize(name));
            if (item.kind() == ItemKind.FN) {
                final HirFunction function = this.guarded(
                        () -> this.evaluator.get(XiniScriptQueries.FUNCTION_BODY, ref));
                if (function != null && function.signature().isSecret()) {
                    this.secret(function.body().span());
                } else if (function != null) {
                    this.body(function.body(), function.parameters());
                    this.reads(this.guarded(() -> this.evaluator.get(XiniScriptQueries.ITEM_READS, ref)));
                }
            } else if (item.kind() == ItemKind.CONST) {
                final CheckedBody constant = this.guarded(
                        () -> this.evaluator.get(XiniScriptQueries.CONSTANT_BODY, ref));
                if (constant != null) {
                    this.body(constant.body(), List.of());
                    this.reads(this.guarded(() -> this.evaluator.get(XiniScriptQueries.ITEM_READS, ref)));
                }
            }
        }
        for (final ScriptItems.ImplBlock block : this.items.impls()) {
            this.poll();
            this.methods(block);
        }
        for (final ScriptItems.UseItem use : this.items.uses()) {
            this.poll();
            final String name = use.name().text();
            final XiniSymbol.Item target = this.exported(use.module(), name, null);
            if (target != null) {
                this.add(new Site.ItemUse(target, null, use.nameSpan(), this.file));
                if (use.aliasSpan() != null) {
                    this.add(new Site.ItemUse(target, use.aliasSpan(), use.aliasSpan(), this.file));
                }
                continue;
            }
            final QuantityDeclaration quantity = "*".equals(name) ? null
                    : QuantitySites.resolve(this.load, this.file, use.module().toString(), name);
            if (quantity != null) {
                this.add(new Site.QuantityName(quantity, null, use.nameSpan(), this.file));
                if (use.aliasSpan() != null) {
                    this.add(new Site.QuantityName(quantity, use.aliasSpan(), use.aliasSpan(), this.file));
                }
            }
        }
        for (final ScriptItems.PreludeUse use : this.items.preludeUses()) {
            this.poll();
            final BuiltinDeclaration type = CheckType.isBuiltInName(use.name().text())
                    ? BuiltinSignatures.standard().typeDeclaration(use.name().text()) : null;
            if (type != null) {
                this.add(new Site.BuiltInType(type, false, use.nameSpan(), this.file));
                if (use.aliasSpan() != null) {
                    this.add(new Site.BuiltInType(type, false, use.aliasSpan(), this.file));
                }
                continue;
            }
            this.builtIn(BuiltInSites.imported(use, use.nameSpan(), this.file));
            if (use.aliasSpan() != null) {
                this.builtIn(BuiltInSites.imported(use, use.aliasSpan(), this.file));
            }
        }
    }

    /**
     * Walks the methods of one implementation block and adds the use of its type.
     *
     * @param block the implementation block
     */
    private void methods(@NotNull final ScriptItems.ImplBlock block) {
        final String typeName = textOf(this.document, block.typeNameSpan());
        if (typeName == null) {
            return;
        }
        final String owner = ScriptIdentifiers.normalize(typeName);
        final ScriptItems.Declaration type = this.items.find(owner, XiniNamespace.TYPE);
        if (type == null || (type.symbol().kind() != ItemKind.STRUCT && type.symbol().kind() != ItemKind.ENUM)) {
            return;
        }
        this.add(new Site.ItemUse(type.symbol(), null, block.typeNameSpan(), this.file));
        for (final ScriptItems.Method method : block.methods()) {
            this.poll();
            final String name = textOf(this.document, method.nameSpan());
            if (name == null || this.items.findMethod(owner, ScriptIdentifiers.normalize(name)) == null) {
                continue;
            }
            this.add(new Site.MethodName(type.symbol(), ScriptIdentifiers.normalize(name), method.hasSelf(), true,
                    method.nameSpan(), this.file));
            final ItemRef ref = new ItemRef(this.key, owner, ScriptIdentifiers.normalize(name));
            final HirMethod checked = this.guarded(() -> this.evaluator.get(XiniScriptQueries.METHOD_BODY, ref));
            if (checked != null && checked.signature().isSecret()) {
                this.secret(checked.body().span());
            } else if (checked != null) {
                this.body(checked.body(), checked.parameters());
                this.reads(this.guarded(() -> this.evaluator.get(XiniScriptQueries.ITEM_READS, ref)));
            }
        }
    }

    /**
     * Adds the names the script syntax alone decides: the uses of items and built-in types by the type names in
     * script annotations, and the parameters, local variables and enum variants where they are declared.
     *
     * @param root the root of the file's script syntax
     */
    private void typeNames(@NotNull final SyntaxNode root) {
        for (final SyntaxNode node : root.descendants()) {
            this.poll();
            if (!node.kind().equals(XiniKind.TYPE_REFERENCE.kind())) {
                this.declaredName(node);
                this.callsAndPaths(node);
                this.allow(node);
                continue;
            }
            if (!inScript(node)) {
                continue;
            }
            final NamedTypeView view = new NamedTypeView(node);
            this.moduleParts(view.qualifier(), false);
            if (view.nameToken() != null) {
                this.typeName(view.qualifier(), view.nameToken(), false);
            }
        }
    }

    /**
     * Adds the type that a name in a script means, if it means one.
     *
     * @param qualifier the parts of the module before the name; empty when the name stands alone
     * @param token the name
     * @param owner whether the name stands before a {@code ::}, where a visible module of that name hides a built-in
     *              type that a file can take, and where in a file older than 1.1 a {@code use} item that binds the
     *              name wins over a built-in type, as it does in the checker
     * @return {@code true} when the name is a type
     */
    private boolean typeName(@NotNull final List<SyntaxToken> qualifier, @NotNull final SyntaxToken token,
                             final boolean owner) {
        final String name = ScriptIdentifiers.normalize(token.text());
        final String module = moduleName(qualifier);
        final boolean prelude = ScriptModuleNames.isPrelude(module);
        final boolean rebound = owner && this.scopes.minor(this.file) < PreludeNames.RANKED_SINCE
                && this.imports(name);
        final String builtIn;
        if (prelude) {
            builtIn = CheckType.isBuiltInName(name) ? name : null;
        } else if (!qualifier.isEmpty() || rebound) {
            builtIn = null;
        } else {
            builtIn = owner ? PreludeNames.typeBeforeModule(this.scopes, this.file, name,
                    ModuleName.check(name) == null ? ModuleName.of(name) : null)
                    : PreludeNames.typeOf(this.scopes, this.file, name);
        }
        if (builtIn != null) {
            final BuiltinDeclaration declaration = BuiltinSignatures.standard().typeDeclaration(builtIn);
            if (declaration != null) {
                this.add(new Site.BuiltInType(declaration, false, token.span(), this.file));
            }
            return true;
        }
        if (prelude || !qualifier.isEmpty() && ModuleName.check(module) != null) {
            return false;
        }
        final XiniSymbol.Item item = qualifier.isEmpty() ? this.localType(name, rebound)
                : this.exported(ModuleName.of(module), name, XiniNamespace.TYPE);
        final Span alias = qualifier.isEmpty() ? this.alias(name, XiniNamespace.TYPE) : null;
        if (item != null) {
            this.add(new Site.ItemUse(item, alias, token.span(), this.file));
            return true;
        }
        final QuantityDeclaration quantity = qualifier.isEmpty() ? this.localQuantity(name, rebound)
                : QuantitySites.resolve(this.load, this.file, module, name);
        if (quantity == null) {
            return false;
        }
        this.add(new Site.QuantityName(quantity, alias, token.span(), this.file));
        return true;
    }

    /**
     * Adds the owner type or the module before the names of a path, such as {@code Mode} of {@code Mode::Fast}.
     *
     * <p>One name before one name is a type when such a type is in scope; otherwise the names before the first
     * {@code ::} are a module and a type can follow them.
     *
     * @param qualifier the parts before the first {@code ::}
     * @param names the names after it
     */
    private void owner(@NotNull final List<SyntaxToken> qualifier, @NotNull final List<SyntaxToken> names) {
        if (qualifier.isEmpty() || qualifier.size() == 1 && names.size() == 1
                && this.typeName(List.of(), qualifier.getFirst(), true)) {
            return;
        }
        this.moduleParts(qualifier, false);
        if (names.size() > 1) {
            this.typeName(qualifier, names.getFirst(), false);
        }
    }

    /**
     * Adds the names a call, a qualified name or a {@code use} item writes: the called function or method, and the
     * module path in front of a {@code ::}.
     *
     * <p>A single name in front of {@code ::} that names a type, such as an enum in front of its variant, is no
     * module.
     *
     * @param node a node of the script syntax
     */
    private void callsAndPaths(@NotNull final SyntaxNode node) {
        final SyntaxKind kind = node.kind();
        if (kind.equals(XiniKind.METHOD_CALL_EXPR.kind())) {
            final SyntaxToken name = new MethodCallExprView(node).nameToken();
            if (name != null && name.kind().equals(XiniKind.IDENT.kind())) {
                this.add(new Site.CallName(true, false, true, null, name.span(), this.file));
            }
        } else if (kind.equals(XiniKind.CALL_EXPR.kind())) {
            if (new CallExprView(node).callee() instanceof final NameExprView callee && !callee.names().isEmpty()) {
                final SyntaxToken name = callee.names().getLast();
                if (name.kind().equals(XiniKind.IDENT.kind())) {
                    this.add(new Site.CallName(false, false, true, null, name.span(), this.file));
                }
            }
        } else if (kind.equals(XiniKind.NAME_EXPR.kind())) {
            final NameExprView path = new NameExprView(node);
            this.owner(path.qualifier(), path.names());
        } else if (kind.equals(XiniKind.NAME_PATTERN.kind())) {
            final NamePatternView path = new NamePatternView(node);
            this.owner(path.qualifier(), path.names());
        } else if (kind.equals(XiniKind.USE_DECL.kind())) {
            this.moduleParts(new UseDeclView(node).module(), true);
        }
    }

    /**
     * Adds the word and the arguments of an {@code @allow} attribute.
     *
     * <p>Every argument counts, as in {@code de.splatgames.aether.xini.script.internal.item.ItemCollector} and
     * {@code de.splatgames.aether.xini.lsp.analysis.UnusedNames}, which read the same attribute.
     *
     * @param node a node of the script syntax
     */
    private void allow(@NotNull final SyntaxNode node) {
        if (!node.kind().equals(XiniKind.ATTRIBUTE.kind())) {
            return;
        }
        final AttributeView attribute = new AttributeView(node);
        final SyntaxToken name = attribute.nameToken();
        if (name == null || !ScriptIdentifiers.normalize(name.text()).equals("allow")) {
            return;
        }
        final List<SyntaxToken> arguments = attribute.arguments();
        this.add(new Site.AllowAttribute(arguments.stream().map(ScriptSites::unquoted).toList(), name.span(),
                this.file));
        for (final SyntaxToken argument : arguments) {
            this.add(new Site.AllowAttribute(List.of(unquoted(argument)), argument.span(), this.file));
        }
    }

    /**
     * Returns the text of a string token between its quotes.
     *
     * @param token the string token
     * @return the text, empty for a string without an end
     */
    @NotNull
    private static String unquoted(@NotNull final SyntaxToken token) {
        final String text = token.text();
        return text.length() < 2 ? "" : text.substring(1, text.length() - 1);
    }

    /**
     * Adds a module part for every identifier of a module path.
     *
     * @param qualifier the tokens in front of the {@code ::}
     * @param imported whether the path is the one of a {@code use} declaration
     */
    private void moduleParts(@NotNull final List<SyntaxToken> qualifier, final boolean imported) {
        if (qualifier.isEmpty()) {
            return;
        }
        final String module = moduleName(qualifier);
        final ResourceId target = this.module(qualifier);
        for (final SyntaxToken part : qualifier) {
            if (part.kind().equals(XiniKind.IDENT.kind())) {
                this.add(new Site.ModulePart(module, target, part.span(), this.file, imported, false));
            }
        }
    }

    /**
     * Adds a wildcard site for every {@code _} of the script syntax.
     */
    private void wildcards() {
        final SyntaxKind underscore = XiniKind.UNDERSCORE.kind();
        for (final SyntaxToken token : this.tokens) {
            this.poll();
            if (token.kind().equals(underscore)) {
                this.add(new Site.Wildcard(token.span(), this.file));
            }
        }
    }

    /**
     * Adds the declaration of a parameter, a local variable or an enum variant at its name token.
     *
     * <p>A parameter and a variant are named by the first token of their node, a binding by its identifier; a closure
     * parameter's binding is a parameter. A field pattern without {@code :} binds a local of its field's name, so its
     * name is a declaration once the checker bound it; the field name of the long form is no local and has no site.
     * A variant whose enum is not an accepted item of the file gets no site.
     *
     * @param node a node of the script syntax
     */
    private void declaredName(@NotNull final SyntaxNode node) {
        final SyntaxKind kind = node.kind();
        if (kind.equals(XiniKind.FIELD_DECL.kind())) {
            this.declaredField(node);
            return;
        }
        final boolean parameter = kind.equals(XiniKind.PARAM.kind());
        final boolean variant = kind.equals(XiniKind.VARIANT.kind());
        final boolean shorthand = kind.equals(XiniKind.FIELD_PATTERN.kind()) && isShorthand(node);
        if (!parameter && !variant && !shorthand && !kind.equals(XiniKind.BINDING_PATTERN.kind())) {
            return;
        }
        final SyntaxToken name = node.firstToken();
        if (name == null || !name.kind().equals(XiniKind.IDENT.kind()) || this.isInactive(name.span())) {
            return;
        }
        final int start = name.span().start();
        if (shorthand && !this.bindingStarts.contains(start)) {
            return;
        }
        if (!parameter && !variant && this.otherPatternStarts.contains(start)
                && !this.bindingStarts.contains(start)) {
            return;
        }
        if (variant) {
            final XiniSymbol.Item item = this.declarationAround(node, XiniKind.ENUM_DECL);
            if (item != null) {
                this.add(new Site.VariantName(item, ScriptIdentifiers.normalize(name.text()), true, name.span(),
                        this.file));
            }
            return;
        }
        final int binding = this.sharedBindings.getOrDefault(start, start);
        final TypeView annotation = parameter ? new ParamView(node).type() : null;
        final String checked = this.typesByBinding.get(binding);
        this.add(new Site.LocalName(parameter || this.closureParameterStarts.contains(start), true, false, binding,
                checked != null || annotation == null ? checked : textOf(this.document,
                annotation.syntax().span()), name.span(), this.file));
    }

    /**
     * Adds the name of a field where a struct or a variant declares it.
     *
     * @param node the declaration of the field
     */
    private void declaredField(@NotNull final SyntaxNode node) {
        final SyntaxToken name = new FieldDeclView(node).nameToken();
        final SyntaxNode holder = node.parent();
        if (name == null || !name.kind().equals(XiniKind.IDENT.kind()) || holder == null) {
            return;
        }
        final boolean payload = holder.kind().equals(XiniKind.VARIANT.kind());
        final SyntaxToken variant = payload ? new VariantView(holder).nameToken() : null;
        final XiniSymbol.Item owner = this.declarationAround(node, payload ? XiniKind.ENUM_DECL : XiniKind.STRUCT_DECL);
        if (owner == null || payload && variant == null) {
            return;
        }
        this.add(new Site.FieldName(owner, variant == null ? null : ScriptIdentifiers.normalize(variant.text()),
                ScriptIdentifiers.normalize(name.text()), true, false, false, documentation(node), name.span(),
                this.file));
    }

    /**
     * Returns the text of the documentation comment in front of a declaration.
     *
     * @param node the declaration
     * @return the lines without their slashes, or {@code null} when no such comment stands there
     */
    @Nullable
    static String documentation(@NotNull final SyntaxNode node) {
        final SyntaxToken first = node.firstToken();
        if (first == null) {
            return null;
        }
        final StringBuilder text = new StringBuilder();
        for (final SyntaxTrivia trivia : first.leadingTrivia()) {
            if (trivia.kind().equals(XiniKind.DOC_COMMENT.kind())) {
                text.append(text.isEmpty() ? "" : "\n").append(trivia.text().substring(DOC_PREFIX).strip());
            }
        }
        return text.toString().isBlank() ? null : text.toString().strip();
    }

    /**
     * Reports whether a field pattern is the shorthand form, a lone name without {@code :} and a pattern.
     *
     * @param field a {@code FIELD_PATTERN} node
     * @return whether the field binds its own name
     */
    private static boolean isShorthand(@NotNull final SyntaxNode field) {
        for (final SyntaxToken token : field.descendantTokens()) {
            if (token.kind().equals(XiniKind.COLON.kind())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Finds the names that closure parameters bind, however deep a destructuring pattern nests them.
     *
     * @param root the root of the file's script syntax
     */
    private void closureParameters(@NotNull final SyntaxNode root) {
        for (final SyntaxNode node : root.descendants()) {
            this.poll();
            if (!node.kind().equals(XiniKind.BINDING_PATTERN.kind())) {
                continue;
            }
            SyntaxNode up = node.parent();
            while (up != null && !up.kind().equals(XiniKind.CLOSURE_PARAM.kind()) && isPattern(up.kind())) {
                up = up.parent();
            }
            final SyntaxToken name = node.firstToken();
            if (up != null && up.kind().equals(XiniKind.CLOSURE_PARAM.kind()) && name != null) {
                this.closureParameterStarts.add(name.span().start());
            }
        }
    }

    /**
     * Records where the syntax binds names, so that a typed local finds the name it was declared with.
     *
     * @param root the root of the file's script syntax
     */
    private void bindingNames(@NotNull final SyntaxNode root) {
        for (final SyntaxNode node : root.descendants()) {
            this.poll();
            final boolean parameter = node.kind().equals(XiniKind.PARAM.kind());
            if (!parameter && !node.kind().equals(XiniKind.BINDING_PATTERN.kind())
                    && !(node.kind().equals(XiniKind.FIELD_PATTERN.kind()) && isShorthand(node))) {
                continue;
            }
            final SyntaxToken name = node.firstToken();
            if (name != null && name.kind().equals(XiniKind.IDENT.kind())) {
                (parameter ? this.parameterNames : this.patternNames)
                        .computeIfAbsent(ScriptIdentifiers.normalize(name.text()), _ -> new TreeSet<>())
                        .add(name.span().start());
            }
        }
    }

    /**
     * Notes where a {@code let} or a loop binds its local.
     *
     * @param local the bound local, or {@code null} when none is bound
     * @param span the span of the statement or loop
     */
    private void bindOnly(@Nullable final LocalId local, @NotNull final Span span) {
        final List<@Nullable PatternView> patterns = this.pathNames.patterns(span);
        if (patterns.size() == 1) {
            this.bind(local, patterns.getFirst());
        }
    }

    /**
     * Notes the name that a pattern binds directly; the names inside a larger pattern are bound by its checked form.
     *
     * @param local the bound local, or {@code null} when none is bound
     * @param pattern the written pattern, or {@code null} under recovery
     */
    private void bind(@Nullable final LocalId local, @Nullable final PatternView pattern) {
        if (local == null || !(pattern instanceof final BindingPatternView binding)) {
            return;
        }
        final SyntaxToken name = binding.syntax().firstToken();
        if (name != null && name.kind().equals(XiniKind.IDENT.kind())) {
            this.bound.putIfAbsent(name.span().start(), local);
        }
    }

    /**
     * Records the name that declares a local, the first of its spelling in the node that declares it.
     *
     * @param local the declared local, or {@code null} when the source names none, as in {@code let _ = 1}; a hidden
     *              one has no name in the syntax and is skipped
     * @param span the span of the declaring node
     */
    private void bindWithin(@Nullable final LocalId local, @NotNull final Span span) {
        if (local == null) {
            return;
        }
        final TreeSet<Integer> starts = this.patternNames.get(local.name());
        final Integer start = starts == null ? null : starts.ceiling(span.start());
        if (start != null && start < span.end()) {
            this.bound.putIfAbsent(start, local);
        }
    }

    /**
     * Finds the binding of a local that no node of its body declares: a parameter of the function around the body.
     *
     * @param local the local
     * @param body the span of the body
     * @param use the span of the name that uses the local
     * @return the start offset of the parameter's name, or of the use itself when the syntax holds no such parameter
     */
    private int parameterOf(@NotNull final LocalId local, @NotNull final Span body, @NotNull final Span use) {
        final TreeSet<Integer> starts = this.parameterNames.get(local.name());
        final Integer start = starts == null ? null : starts.floor(body.start());
        return start == null ? use.start() : start;
    }

    /**
     * Reports whether a node kind is a pattern node, which may enclose bindings.
     *
     * @param kind a node kind
     * @return whether the node is a pattern
     */
    private static boolean isPattern(@NotNull final SyntaxKind kind) {
        return kind.name().endsWith("_PATTERN") || kind.name().startsWith("FIELD_PATTERN");
    }

    /**
     * Reports whether a span lies in an inactive branch of the root document.
     *
     * @param span a span of the file
     * @return whether the span is greyed
     */
    private boolean isInactive(@NotNull final Span span) {
        for (final TextRange range : this.inactive) {
            if (span.start() < range.end() && range.start() < span.end()) {
                return true;
            }
        }
        return false;
    }

    /**
     * A read or an assignment of a local, held until the parameters of the body are known.
     *
     * @param local the local
     * @param assigned whether a statement assigns the local
     * @param span the span of its name token
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record PendingLocal(@NotNull LocalId local, boolean assigned, @NotNull Span span) {
    }

    /**
     * A changed place of the body being read.
     *
     * @param local the local that the place starts with
     * @param path the checked steps from the local to the place
     * @param span the span of the statement or call
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record PendingPlace(@NotNull LocalId local, @NotNull @Unmodifiable List<HirStmt.Update.Step> path,
                                @NotNull Span span) {
    }

    /**
     * Finds the accepted item whose declaration encloses a variant or field.
     *
     * @param member the node of the variant or field
     * @param kind the kind of the declaration to look for
     * @return the struct or enum, or {@code null} when no accepted item of the file is declared there
     */
    @Nullable
    private XiniSymbol.Item declarationAround(@NotNull final SyntaxNode member, @NotNull final XiniKind kind) {
        SyntaxNode declaration = member.parent();
        while (declaration != null && !declaration.kind().equals(kind.kind())) {
            declaration = declaration.parent();
        }
        if (declaration == null || !this.items.isAnalysed()) {
            return null;
        }
        final Span enclosing = declaration.span();
        final Span own = member.span();
        if (this.declarationsByName == null) {
            this.declarationsByName = new TreeMap<>();
            for (final ScriptItems.Declaration candidate : this.items.declarations()) {
                if (candidate.isAccepted() && candidate.nameSpan().unit().equals(own.unit())) {
                    this.declarationsByName.putIfAbsent(candidate.nameSpan().start(), candidate);
                }
            }
        }
        final Map.Entry<Integer, ScriptItems.Declaration> first = this.declarationsByName
                .ceilingEntry(enclosing.start());
        if (first != null && first.getValue().nameSpan().end() <= own.start()) {
            return first.getValue().symbol();
        }
        return null;
    }
    /**
     * Resolves an unqualified type name that names no script item to a quantity type: one of the file itself, else
     * one a {@code use} item imports.
     *
     * @param name the normalised name
     * @param rebound whether a {@code use} item binds the name in place of a built-in type of that name
     * @return the declaration, or {@code null} when the name names no quantity type
     */
    @Nullable
    private QuantityDeclaration localQuantity(@NotNull final String name, final boolean rebound) {
        if (!rebound && PreludeNames.typeOf(this.scopes, this.file, name) != null) {
            return null;
        }
        final QuantityDeclaration own = QuantitySites.resolve(this.load, this.file, null, name);
        if (own != null) {
            return own;
        }
        if (this.importedQuantities.containsKey(name)) {
            return this.importedQuantities.get(name);
        }
        QuantityDeclaration found = null;
        for (final UseBinding use : this.bindings()) {
            if (use.matches(name)) {
                final QuantityDeclaration imported = QuantitySites.resolve(this.load, this.file,
                        use.module().toString(), use.star() ? name : use.target());
                if (imported != null) {
                    found = imported;
                    break;
                }
            }
        }
        this.importedQuantities.put(name, found);
        return found;
    }

    /**
     * Adds the unit sites of a quantity or built-in unit literal.
     *
     * <p>A literal written as a number with units splits into one site per unit. The postfix form {@code 30.sec} and
     * the constructor form {@code Ticks::sec(30)} lower to a product whose factor is a literal spanning the bare unit
     * name; that name is one unit site, and the type name in front of a constructor's unit is a site of the type.
     *
     * @param type the type of the literal
     * @param span the span of the literal
     */
    private void literal(@NotNull final CheckType type, @NotNull final Span span) {
        final XiniType atom = type.atom();
        if (atom == null || this.inSecretAmount(span)) {
            return;
        }
        final ResourceId origin = type.origin();
        final QuantityDeclaration quantity = origin == null ? null
                : QuantitySites.declared(this.load, origin, atom.name());
        final XiniType builtIn = origin == null ? QuantitySites.builtIn(atom) : null;
        if (quantity == null && builtIn == null) {
            return;
        }
        final String text = textOf(this.document, span);
        if (text == null) {
            return;
        }
        if (ScriptIdentifiers.isIdentifier(text)) {
            this.postfix(quantity, builtIn, span, ScriptIdentifiers.normalize(text));
            return;
        }
        for (final Site site : QuantitySites.literal(quantity, builtIn, span, text, this.file)) {
            this.add(site);
        }
    }

    /**
     * Adds the site of a unit applied by name, in the postfix or the constructor form, and the type name in front of
     * a constructor's unit.
     *
     * @param quantity the quantity type of the factor, or {@code null} for a built-in type
     * @param builtIn the built-in type of the factor when {@code quantity} is {@code null}
     * @param span the span of the unit name
     * @param name the normalised unit name
     */
    private void postfix(@Nullable final QuantityDeclaration quantity, @Nullable final XiniType builtIn,
                         @NotNull final Span span, @NotNull final String name) {
        if (quantity == null) {
            if (builtIn != null && (XiniType.DURATION.equals(builtIn) ? UnitLiteralShape.isDurationUnit(name)
                    : UnitLiteralShape.isSizeUnit(name))) {
                this.add(new Site.BuiltInUnit(name, builtIn, span, this.file, null));
            }
            return;
        }
        final QuantityDeclaration.UnitSite unit = QuantitySites.unit(quantity, name);
        if (unit == null) {
            return;
        }
        this.add(new Site.UnitName(quantity, unit, span, this.file, null, null, null));
    }

    /**
     * Joins written qualifier tokens into a dotted module name.
     *
     * @param qualifier the qualifier tokens
     * @return the module name as written
     */
    @NotNull
    private static String moduleName(@NotNull final List<SyntaxToken> qualifier) {
        final StringBuilder module = new StringBuilder();
        for (final SyntaxToken part : qualifier) {
            module.append(module.isEmpty() ? "" : ".").append(part.text());
        }
        return module.toString();
    }

    /**
     * Resolves an unqualified type name that means no built-in type the way the checker does: the file's own items
     * first, then its {@code use} items.
     *
     * @param name the normalised name
     * @param rebound whether a {@code use} item binds the name in place of a built-in type of that name
     * @return the item, or {@code null} when the name means a built-in type or resolves to no item
     */
    @Nullable
    private XiniSymbol.Item localType(@NotNull final String name, final boolean rebound) {
        if (!rebound && PreludeNames.typeOf(this.scopes, this.file, name) != null) {
            return null;
        }
        final ScriptItems.Declaration own = this.items.find(name, XiniNamespace.TYPE);
        if (own != null) {
            return own.symbol();
        }
        if (this.importedTypes.containsKey(name)) {
            return this.importedTypes.get(name);
        }
        XiniSymbol.Item found = null;
        for (final UseBinding use : this.bindings()) {
            if (use.matches(name)) {
                final XiniSymbol.Item item = this.exported(use.module(), use.star() ? name : use.target(),
                        XiniNamespace.TYPE);
                if (item != null) {
                    found = item;
                    break;
                }
            }
        }
        this.importedTypes.put(name, found);
        return found;
    }

    /**
     * Reports whether a {@code use} item of the file binds a name, by an alias or by the imported name itself.
     *
     * @param name the normalised name
     * @return whether some import that is no wildcard binds the name
     */
    private boolean imports(@NotNull final String name) {
        for (final UseBinding use : this.bindings()) {
            if (!use.star() && use.local().equals(name)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reads the file's {@code use} items once: the spelling of what each imports and the name it binds.
     *
     * @return the bindings in source order
     */
    @NotNull
    private List<UseBinding> bindings() {
        if (this.useBindings == null) {
            final List<UseBinding> list = new ArrayList<>();
            for (final ScriptItems.UseItem use : this.items.uses()) {
                this.poll();
                list.add(new UseBinding(use.module(), use.name().text(), use.localName().text(), use.aliasSpan()));
            }
            this.useBindings = List.copyOf(list);
        }
        return this.useBindings;
    }

    /**
     * One {@code use} item as the name resolution reads it.
     *
     * @param module the imported module
     * @param target the spelling of the imported name, {@code *} for all of them
     * @param local the normalised name the import binds
     * @param alias the span of the written alias, or {@code null} without one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record UseBinding(@NotNull ModuleName module, @NotNull String target, @NotNull String local,
                              @Nullable Span alias) {

        /**
         * Reports whether the import is a wildcard.
         *
         * @return whether it imports every exported name
         */
        boolean star() {
            return "*".equals(this.target);
        }

        /**
         * Reports whether the import can bind a name.
         *
         * @param name the normalised name
         * @return whether the import is a wildcard or binds the name
         */
        boolean matches(@NotNull final String name) {
            return this.star() || this.local.equals(name);
        }
    }

    /**
     * Returns the alias that a name standing alone writes.
     *
     * @param name the normalized name
     * @param namespace the namespace the name is used in
     * @return the span of the alias in its {@code use} item, or {@code null} when the name is no alias
     */
    @Nullable
    private Span alias(@NotNull final String name, @NotNull final XiniNamespace namespace) {
        if (this.aliases == null) {
            this.aliases = new HashMap<>();
            for (final UseBinding use : this.bindings()) {
                if (use.alias() != null) {
                    this.aliases.putIfAbsent(use.local(), use.alias());
                }
            }
        }
        final Span alias = this.aliases.get(name);
        return alias == null || this.items.find(name, namespace) != null
                || namespace == XiniNamespace.TYPE
                && QuantitySites.resolve(this.load, this.file, null, name) != null ? null : alias;
    }

    /**
     * Finds a public accepted item of a module the file can see.
     *
     * @param module the module name
     * @param name the item's spelling
     * @param namespace the namespace, or {@code null} for the first one that has the name
     * @return the item, or {@code null}
     */
    @Nullable
    private XiniSymbol.Item exported(@NotNull final ModuleName module, @NotNull final String name,
                                     @Nullable final XiniNamespace namespace) {
        final ResourceId target = this.scopes.module(this.file, module);
        if (target == null) {
            return null;
        }
        final ScriptItems declared = this.evaluator.get(XiniScriptQueries.SCRIPT_ITEMS,
                new FileKey(this.load.key(), target));
        for (final XiniNamespace candidate : namespace == null ? XiniNamespace.values()
                : new XiniNamespace[] {namespace}) {
            final ScriptItems.Declaration found = declared.find(name, candidate);
            if (found != null && found.isPublic()) {
                return found.symbol();
            }
        }
        return null;
    }

    /**
     * Walks the checked script of one key definition and its reads.
     *
     * @param definition the definition
     */
    private void checkedKey(@NotNull final KeyDefinition definition) {
        final CheckedScript checked = this.guarded(() -> this.evaluator.get(XiniScriptQueries.CHECKED_KEY, definition));
        if (checked != null) {
            this.body(checked.body().body(), List.of());
            this.reads(checked.reads());
        }
    }

    /**
     * Adds the key and section reads of a body and the keys it assigns.
     *
     * @param reads the reads, or {@code null} when the query failed
     */
    private void reads(@Nullable final ReadSet reads) {
        if (reads == null) {
            return;
        }
        for (final ReadSite read : reads.sites()) {
            this.poll();
            this.read(read.target(), read.span(), false);
        }
        for (final WriteSite write : reads.writes()) {
            this.poll();
            this.read(write.target(), write.span(), true);
        }
    }

    /**
     * Adds the key or section that a path reads or assigns, and the sections on the way to it.
     *
     * @param target the key or section the path names
     * @param span the span of the path
     * @param assigned whether the path is assigned
     */
    private void read(@NotNull final ConfigurationTarget target, @NotNull final Span span, final boolean assigned) {
        final PathNames.KeyPath written = this.pathNames.keyPath(span);
        final List<SyntaxToken> names = written.names();
        final Span name = names.isEmpty() ? Span.of(span.unit(), span.start(), span.start()) : names.getLast().span();
        final ResourceId definingFile = written.module().isEmpty() ? null : this.module(written.module());
        XiniPath path;
        switch (target) {
            case final ConfigurationTarget.Key key -> {
                path = key.path();
                this.add(assigned ? new Site.KeyWrite(key, span, name, this.file)
                        : new Site.KeyRead(key, span, name, this.file));
            }
            case final ConfigurationTarget.Section section -> {
                path = section.path();
                if (!assigned) {
                    this.add(new Site.SectionRead(section, definingFile, span, name, this.file));
                }
            }
        }
        for (int index = names.size() - 2; index >= 0 && path.length() > 1; index--) {
            path = path.parent();
            final Span part = names.get(index).span();
            this.add(new Site.SectionRead(new ConfigurationTarget.Section(path), definingFile, part, part, this.file));
        }
    }

    /**
     * Returns the file of a module that a path names.
     *
     * @param parts the parts of the module name
     * @return the file, or {@code null} when the module is not visible here
     */
    @Nullable
    private ResourceId module(@NotNull final List<SyntaxToken> parts) {
        final String module = moduleName(parts);
        return ModuleName.check(module) != null ? null : this.scopes.module(this.file, ModuleName.of(module));
    }

    /**
     * Walks one typed body iteratively and adds a use for every node that names an item.
     *
     * @param root the body
     * @param parameters the parameters of the function or method whose body it is
     */
    private void body(@NotNull final HirExpr root, @NotNull final List<LocalId> parameters) {
        this.parameters.clear();
        this.parameters.addAll(parameters);
        this.pendingLocals.clear();
        this.pendingPlaces.clear();
        this.localTypes.clear();
        this.secretAmounts.clear();
        this.bound.clear();
        final ArrayDeque<Object> open = new ArrayDeque<>();
        open.push(root);
        while (!open.isEmpty()) {
            this.poll();
            switch (open.pop()) {
                case final HirExpr expression -> this.expression(expression, open);
                case final HirStmt statement -> this.statement(statement, open);
                case final HirPattern pattern -> this.pattern(pattern, open);
                default -> {
                    // only typed nodes are queued
                }
            }
        }
        for (final PendingPlace place : this.pendingPlaces) {
            final CheckType type = this.localTypes.get(place.local());
            if (type != null && this.members != null) {
                this.members.changed(type, place.path(), place.span()).forEach(this::add);
            }
        }
        this.pendingPlaces.clear();
        final Map<LocalId, Integer> bindings = new HashMap<>();
        this.bound.forEach((start, local) -> bindings.merge(local, start, Math::min));
        this.bound.forEach((start, local) -> {
            final int first = bindings.get(local);
            if (first != start) {
                this.sharedBindings.put(start, first);
            }
        });
        bindings.forEach((local, start) -> {
            final String type = written(this.localTypes.get(local));
            if (type != null) {
                this.typesByBinding.put(start, type);
            }
        });
        for (final PendingLocal pending : this.pendingLocals) {
            final Integer start = bindings.get(pending.local());
            final int binding = start == null ? this.parameterOf(pending.local(), root.span(), pending.span()) : start;
            final boolean parameter = this.parameters.contains(pending.local())
                    || start == null && binding != pending.span().start();
            this.add(new Site.LocalName(parameter, false, pending.assigned(), binding,
                    written(this.localTypes.get(pending.local())), pending.span(), this.file));
        }
        this.pendingLocals.clear();
    }

    /**
     * Returns a type as a script writes it.
     *
     * @param type the type, or {@code null} when it is not known
     * @return the written type, or {@code null} when the checker could not decide the type
     */
    @Nullable
    private static String written(@Nullable final CheckType type) {
        return type == null || type.hasError() || !type.isResolved() ? null : type.name();
    }

    /**
     * Keeps the type of a local unless a better source gave it before.
     *
     * @param local the local, or {@code null} when nothing is bound
     * @param type the type of the value that binds it
     */
    private void type(@Nullable final LocalId local, @NotNull final CheckType type) {
        if (local != null) {
            this.localTypes.putIfAbsent(local, type);
        }
    }

    /**
     * Visits one expression.
     *
     * @param node the expression
     * @param open the nodes still to visit
     */
    private void expression(@NotNull final HirExpr node, @NotNull final ArrayDeque<Object> open) {
        this.builtIn(BuiltInSites.of(node, this.pathNames, this::imports, this.libraryNames, this.file));
        if (this.members != null) {
            this.members.of(node).forEach(this::add);
        }
        switch (node) {
            case final HirExpr.Call call -> {
                this.use(call.function(), call.span());
                all(open, call.arguments());
            }
            case final HirExpr.FunctionValue value -> this.use(value.function(), value.span());
            case final HirExpr.Constant constant -> this.use(constant.item(), constant.span());
            case final HirExpr.CallHost call -> {
                this.use(call.function(), call.span());
                all(open, call.arguments());
            }
            case final HirExpr.StructOf struct -> {
                this.struct(struct.declaration(), struct.span());
                struct.fields().forEach(field -> later(open, field.value()));
                later(open, struct.base());
            }
            case final HirExpr.VariantOf variant -> {
                this.variant(variant.declaration(), variant.variant(), variant.span());
                variant.fields().forEach(field -> later(open, field.value()));
            }
            case final HirExpr.CallMethod call -> all(open, call.arguments());
            case final HirExpr.Unary unary -> later(open, unary.operand());
            case final HirExpr.Binary binary -> {
                // a method call of the quantity members, such as count(), is checked as a division by a literal
                // that spans the method name; the literal is no unit written there
                if (this.pathNames.method(binary.span()) == null) {
                    later(open, binary.left(), binary.right());
                } else {
                    later(open, binary.left());
                }
            }
            case final HirExpr.Block block -> {
                all(open, block.statements());
                later(open, block.tail());
            }
            case final HirExpr.If choice -> {
                choice.branches().forEach(branch -> later(open, branch.condition(), branch.block()));
                later(open, choice.otherwise());
            }
            case final HirExpr.Return jump -> later(open, jump.value());
            case final HirExpr.ListOf list -> all(open, list.elements());
            case final HirExpr.MapOf map -> map.entries().forEach(entry -> later(open, entry.key(), entry.value()));
            case final HirExpr.TupleOf tuple -> all(open, tuple.elements());
            case final HirExpr.OptionalOf optional -> later(open, optional.value());
            case final HirExpr.ResultOf result -> later(open, result.value());
            case final HirExpr.Field field -> later(open, field.receiver());
            case final HirExpr.Index index -> later(open, index.receiver(), index.index());
            case final HirExpr.Coalesce either -> later(open, either.left(), either.right());
            case final HirExpr.Interpolation text -> all(open, text.parts());
            case final HirExpr.CallBuiltin call -> all(open, call.arguments());
            case final HirExpr.CallCapability call -> all(open, call.arguments());
            case final HirExpr.UpdateBuiltin call -> {
                this.assigned(call.target(), call.span());
                this.pendingPlaces.add(new PendingPlace(call.target(), call.path(), call.span()));
                steps(open, call.path());
                all(open, call.arguments());
            }
            case final HirExpr.CallValue call -> {
                later(open, call.callee());
                all(open, call.arguments());
            }
            case final HirExpr.Closure closure -> {
                this.parameters.addAll(closure.parameters());
                final List<@Nullable PatternView> patterns = this.pathNames.patterns(closure.span());
                for (int index = 0; index < Math.min(patterns.size(), closure.parameters().size()); index++) {
                    this.bind(closure.parameters().get(index), patterns.get(index));
                }
                for (int index = 0; index < closure.parameters().size()
                        && index < closure.type().arguments().size(); index++) {
                    this.type(closure.parameters().get(index), closure.type().arguments().get(index));
                }
                later(open, closure.body());
            }
            case final HirExpr.Local local -> {
                this.localTypes.put(local.local(), local.type());
                this.local(local);
            }
            case final HirExpr.Try attempt -> later(open, attempt.operand());
            case final HirExpr.Loop loop -> later(open, loop.body());
            case final HirExpr.While loop -> later(open, loop.condition(), loop.body());
            case final HirExpr.ForEach loop -> {
                this.bindOnly(loop.element(), loop.span());
                this.type(loop.element(), loop.elementType());
                later(open, loop.iterable(), loop.body());
            }
            case final HirExpr.ForRange loop -> {
                this.bindOnly(loop.element(), loop.span());
                this.type(loop.element(), loop.start().type());
                later(open, loop.start(), loop.end(), loop.body());
            }
            case final HirExpr.Break jump -> later(open, jump.value());
            case final HirExpr.Match match -> {
                later(open, match.scrutinee());
                match.arms().forEach(arm -> later(open, arm.pattern(), arm.guard(), arm.body()));
            }
            case final HirExpr.Matches test -> later(open, test.value(), test.pattern());
            case final HirExpr.Literal literal -> this.literal(literal.type(), literal.span());
            case final HirExpr.Symbol symbol -> this.symbolReads.add(symbol.span());
            case final HirExpr.Unit _, final HirExpr.Continue _, final HirExpr.Error _, final HirExpr.KeyRead _,
                    final HirExpr.SectionRead _ -> {
                // names no item; reads come from the read set, which knows the span of the path
            }
        }
    }

    /**
     * Visits one statement.
     *
     * @param node the statement
     * @param open the nodes still to visit
     */
    private void statement(@NotNull final HirStmt node, @NotNull final ArrayDeque<Object> open) {
        switch (node) {
            case final HirStmt.Let let -> {
                this.bindOnly(let.local(), let.span());
                this.type(let.local(), let.value().type());
                later(open, let.value());
            }
            case final HirStmt.Destructure let -> later(open, let.pattern(), let.value());
            case final HirStmt.Assign assignment -> {
                this.assigned(assignment.target(), assignment.span());
                later(open, assignment.value());
            }
            case final HirStmt.Update update -> {
                this.assigned(update.target(), update.span());
                this.pendingPlaces.add(new PendingPlace(update.target(), update.path(), update.span()));
                steps(open, update.path());
                later(open, update.value());
            }
            case final HirStmt.Expr expression -> later(open, expression.expression());
            case final HirStmt.WriteKey write -> {
                final Span value = write.value().span();
                if (!this.inSecretAmount(value) && this.isSecret(write.target())) {
                    this.secretAmounts.put(value.start(), value.end());
                    this.secret(value);
                }
                later(open, write.value());
            }
        }
    }

    /**
     * Visits one pattern.
     *
     * @param node the pattern
     * @param open the nodes still to visit
     */
    private void pattern(@NotNull final HirPattern node, @NotNull final ArrayDeque<Object> open) {
        if (node instanceof final HirPattern.Binding binding) {
            this.bindingStarts.add(binding.span().start());
            this.bound.put(binding.span().start(), binding.local());
            this.type(binding.local(), binding.type());
            if (this.closureParameterStarts.contains(binding.span().start())) {
                this.parameters.add(binding.local());
            }
        } else {
            this.otherPatternStarts.add(node.span().start());
        }
        this.builtIn(BuiltInSites.of(node, this.pathNames, this::imports, this.libraryNames, this.file));
        if (this.members != null) {
            this.members.of(node).forEach(this::add);
        }
        switch (node) {
            case final HirPattern.Struct struct -> {
                this.struct(struct.declaration(), struct.span());
                struct.fields().forEach(field -> later(open, field.pattern()));
            }
            case final HirPattern.Variant variant -> {
                this.variant(variant.declaration(), variant.variant(), variant.span());
                variant.fields().forEach(field -> later(open, field.pattern()));
            }
            case final HirPattern.Binding binding -> later(open, binding.pattern());
            case final HirPattern.Constant constant -> later(open, constant.value());
            case final HirPattern.Range range -> later(open, range.start(), range.end());
            case final HirPattern.Tuple tuple -> all(open, tuple.elements());
            case final HirPattern.OptionalOf optional -> later(open, optional.value());
            case final HirPattern.ResultOf result -> later(open, result.value());
            case final HirPattern.DynamicValue dynamic -> later(open, dynamic.value());
            case final HirPattern.Or either -> all(open, either.alternatives());
            case final HirPattern.Never never -> never.locals().forEach(local -> this.bindWithin(local, never.span()));
            case final HirPattern.Literal literal -> this.literal(literal.type(), literal.span());
            case final HirPattern.Wildcard _, final HirPattern.Error _ -> {
                // names no item
            }
        }
    }

    /**
     * Adds a built-in name, unless it stands in a value that is assigned to a secret key or the file declares the
     * name once more.
     *
     * @param site the site, or {@code null} for a node that writes no built-in name
     */
    private void builtIn(@Nullable final Site.BuiltInName site) {
        if (site != null && !this.inSecretAmount(site.span())) {
            final String written = textOf(this.document, site.span());
            if (written == null || site.kind() != Site.BuiltInName.Kind.FUNCTION
                    || !this.redeclared.contains(ScriptIdentifiers.normalize(written))) {
                this.add(site);
            }
        }
    }

    /**
     * Finds the built-in functions that the file declares once more.
     *
     * <p>Such a declaration is an error, and a call keeps the built-in meaning. Its author means the own item, so the
     * name leads nowhere instead of into the library. Only a call written as a function is affected; a method of the
     * same name is looked up on its receiver and stays what it is.
     *
     * @param items the script items of the file
     * @return the names
     */
    @NotNull
    private static Set<String> redeclared(@NotNull final ScriptItems items) {
        final Set<String> names = new HashSet<>();
        for (final ScriptItems.Declaration declaration : items.declarations()) {
            final String name = declaration.symbol().name().text();
            if (!declaration.isAccepted() && BuiltinSignatures.standard().preludeNames().contains(name)) {
                names.add(name);
            }
        }
        return names;
    }

    /**
     * Queues the index expressions of an update path.
     *
     * @param open the nodes still to visit
     * @param steps the steps of the path
     */
    private static void steps(@NotNull final ArrayDeque<Object> open, @NotNull final List<HirStmt.Update.Step> steps) {
        for (final HirStmt.Update.Step step : steps) {
            if (step instanceof final HirStmt.Update.Step.Index index) {
                open.push(index.index());
            }
        }
    }

    /**
     * Queues the nodes that are present.
     *
     * @param open the nodes still to visit
     * @param nodes typed nodes, each possibly {@code null}
     */
    private static void later(@NotNull final ArrayDeque<Object> open, @Nullable final Object... nodes) {
        if (nodes == null) {
            return;
        }
        for (final Object node : nodes) {
            if (node != null) {
                open.push(node);
            }
        }
    }

    /**
     * Queues every node of a list.
     *
     * @param open the nodes still to visit
     * @param nodes typed nodes
     */
    private static void all(@NotNull final ArrayDeque<Object> open, @NotNull final Collection<?> nodes) {
        nodes.forEach(open::push);
    }

    /**
     * Adds the use of an item.
     *
     * @param item the used item
     * @param span the span of the expression or pattern that names it
     */
    private void use(@NotNull final XiniSymbol.Item item, @NotNull final Span span) {
        final PathNames.ItemName name = this.pathNames.item(span);
        if (name != null) {
            final XiniNamespace namespace = item.kind() == ItemKind.STRUCT || item.kind() == ItemKind.TYPE_ALIAS
                    ? XiniNamespace.TYPE : XiniNamespace.VALUE;
            final Span alias = name.qualified() ? null
                    : this.alias(ScriptIdentifiers.normalize(name.token().text()), namespace);
            this.add(new Site.ItemUse(item, alias, name.token().span(), this.file));
        }
    }

    /**
     * Adds the use of a struct, or of the type alias it is written through.
     *
     * @param item the struct
     * @param span the span of the literal or pattern that names it
     */
    private void struct(@NotNull final XiniSymbol.Item item, @NotNull final Span span) {
        final PathNames.ItemName written = this.pathNames.item(span);
        XiniSymbol.Item named = null;
        if (written != null) {
            final String name = ScriptIdentifiers.normalize(written.token().text());
            final String module = moduleName(written.module());
            if (!written.qualified()) {
                named = this.localType(name, false);
            } else if (!written.module().isEmpty() && ModuleName.check(module) == null) {
                named = this.exported(ModuleName.of(module), name, XiniNamespace.TYPE);
            }
        }
        this.use(named != null && named.kind() == ItemKind.TYPE_ALIAS ? named : item, span);
    }

    /**
     * Notes the use of a local.
     *
     * @param local the expression that reads the local
     */
    private void local(@NotNull final HirExpr.Local local) {
        final PathNames.ItemName name = this.pathNames.item(local.span());
        if (name != null && !name.qualified() && name.token().span().equals(local.span())) {
            this.pendingLocals.add(new PendingLocal(local.local(), false, local.span()));
        }
    }

    /**
     * Notes a local that an assignment or an updating call changes.
     *
     * @param target the changed local
     * @param span the span of the statement or call
     */
    private void assigned(@NotNull final LocalId target, @NotNull final Span span) {
        final SyntaxToken name = target.name() == null ? null : this.pathNames.place(span, target.name());
        if (name != null) {
            this.pendingLocals.add(new PendingLocal(target, true, name.span()));
        }
    }

    /**
     * Adds the name of a variant that a literal or a pattern names.
     *
     * @param item the enum that declares the variant
     * @param index the position of the variant in the enum
     * @param span the span of the literal or pattern
     */
    private void variant(@NotNull final XiniSymbol.Item item, final int index, @NotNull final Span span) {
        final PathNames.ItemName name = this.pathNames.item(span);
        final String variant = name == null || this.members == null ? null : this.members.variantName(item, index);
        if (variant != null) {
            this.add(new Site.VariantName(item, variant, false, name.token().span(), this.file));
        }
    }

    /**
     * Lists the significant tokens of the script syntax that lie in the file's own unit, in offset order.
     *
     * @param tree the script syntax
     * @return the tokens
     */
    @NotNull
    private List<SyntaxToken> tokensOf(@NotNull final SyntaxTree tree) {
        final SourceId unit = this.document.unit().id();
        final List<SyntaxToken> result = new ArrayList<>();
        for (final SyntaxToken token : tree.root().descendantTokens()) {
            this.poll();
            if (token.span().unit().equals(unit)) {
                result.add(token);
            }
        }
        return result;
    }

    /**
     * Runs a body query; a body the checker refuses to give yields nothing.
     *
     * @param <T> the result type
     * @param query the query
     * @return the result, or {@code null} when the query failed
     * @throws CancelledException if the query was cancelled
     */
    @Nullable
    private <T> T guarded(@NotNull final Supplier<T> query) {
        try {
            return query.get();
        } catch (final QueryFailedException failed) {
            if (failed.getCause() instanceof final CancelledException cancelled) {
                throw cancelled;
            }
            this.cancellation.checkCancelled();
            return null;
        }
    }

    /**
     * Reports whether a key is secret, by the definition that the checker uses for it.
     *
     * @param key the assigned key
     * @return whether the key is secret
     */
    private boolean isSecret(@NotNull final ConfigurationTarget.Key key) {
        final ResourceId file = key.definingFile();
        return file == null
                ? this.evaluator.get(XiniScriptQueries.KEY_TYPE, new KeyRef(this.load.key(), key.path())).secret()
                : this.evaluator.get(XiniScriptQueries.KEY_FACTS,
                        new KeyDefinition(new FileKey(this.load.key(), file), key.path())).secret();
    }

    /**
     * Reports whether a span lies in a value that is assigned to a secret key.
     *
     * @param span a span of the body being walked
     * @return whether the span lies in such a value
     */
    private boolean inSecretAmount(@NotNull final Span span) {
        final Map.Entry<Integer, Integer> value = this.secretAmounts.floorEntry(span.start());
        return value != null && span.end() <= value.getValue();
    }

    /**
     * Records a secret body, whose range no site may overlap.
     *
     * @param span the body
     */
    private void secret(@NotNull final Span span) {
        this.secretBodies.add(new int[] {span.start(), span.end()});
        this.mergedBodies = null;
    }

    /**
     * Adds a site unless the collection is full.
     *
     * @param site the site
     */
    private void add(@NotNull final Site site) {
        final int size = this.found.size();
        if (size < MAX_USES || size < MAX_SITES && !isUse(site)) {
            this.found.add(site);
        }
    }

    /**
     * Reports whether a site is a use of a name, which yields to declarations and types when the collection fills up.
     *
     * @param site a site
     * @return whether the site is a use
     */
    private static boolean isUse(@NotNull final Site site) {
        return switch (site) {
            case final Site.LocalName local -> !local.declaration();
            case final Site.VariantName variant -> !variant.declaration();
            case final Site.CallName call -> !call.declaration();
            case final Site.MethodName method -> !method.declaration();
            case final Site.FieldName field -> !field.declaration();
            case Site.KeyRead _, Site.KeyWrite _ -> true;
            default -> false;
        };
    }

    /**
     * Returns the sites that lie in the file's own text and overlap no masked range and no secret body.
     *
     * @return the sites in discovery order
     */
    @NotNull
    @Unmodifiable
    private List<Site> result() {
        final SourceId unit = this.document.unit().id();
        final int length = this.document.text().length();
        final List<Site> result = new ArrayList<>(this.found.size());
        final Set<Long> strong = new HashSet<>();
        for (final Site site : this.found) {
            if (!isWeak(site)) {
                strong.add(spanKey(site.span()));
            }
        }
        for (final Site site : this.found) {
            this.poll();
            final Span span = site.span();
            if (isWeak(site) && strong.contains(spanKey(span))) {
                continue;
            }
            if (site.file().equals(this.file) && span.unit().equals(unit) && span.end() <= length
                    && !this.secrets.opaque(span.start(), span.end()) && !this.inSecretBody(span)
                    && !this.isInactive(span)) {
                result.add(site);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Packs the offsets of a span into one value, so that two sites of the same extent compare equal.
     *
     * @param span the span
     * @return the start in the high and the end in the low half
     */
    private static long spanKey(@NotNull final Span span) {
        return ((long) span.start() << Integer.SIZE) | (span.end() & 0xFFFF_FFFFL);
    }

    /**
     * Reports whether a site yields to another script site of the same span.
     *
     * @param site a site
     * @return whether the site is weak
     */
    private static boolean isWeak(@NotNull final Site site) {
        return site instanceof Site.ModulePart || site instanceof final Site.CallName call && call.weak();
    }

    /**
     * Reports whether a span overlaps a secret body.
     *
     * @param span a span of the file
     * @return whether the span may not be a site
     */
    private boolean inSecretBody(@NotNull final Span span) {
        if (this.mergedBodies == null) {
            this.mergedBodies = SecretView.merge(this.secretBodies);
        }
        return SecretView.overlaps(this.mergedBodies, span.start(), span.end());
    }

    /**
     * Polls cancellation every {@value #POLL_INTERVAL} steps.
     *
     * @throws CancelledException if cancellation is observed
     */
    private void poll() {
        if (++this.steps % POLL_INTERVAL == 0) {
            this.cancellation.checkCancelled();
        }
    }

    /**
     * Finds the path of the section around a function or check.
     *
     * @param node the item node
     * @param headers section paths by the start of their header
     * @return the path, or {@code null} when the item stands in no active section
     */
    @Nullable
    static XiniPath sectionOf(@NotNull final SyntaxNode node,
                                      @NotNull final Map<Integer, XiniPath> headers) {
        for (final SyntaxNode ancestor : node.ancestors()) {
            if (ancestor.kind().equals(XiniKind.SECTION.kind())) {
                final SyntaxNode header = ancestor.child(XiniKind.SECTION_HEADER.kind());
                return header == null ? null : headers.get(header.span().start());
            }
            if (ancestor.kind().equals(XiniKind.ROOT_SECTION.kind())) {
                return XiniPath.root();
            }
        }
        return null;
    }

    /**
     * Reports whether a type reference stands in script code rather than in the annotation of an entry.
     *
     * @param node the type reference
     * @return whether a script construct encloses it
     */
    static boolean inScript(@NotNull final SyntaxNode node) {
        for (final SyntaxNode ancestor : node.ancestors()) {
            final SyntaxKind kind = ancestor.kind();
            if (kind.equals(XiniKind.SCRIPT_BLOCK.kind()) || kind.equals(XiniKind.SCRIPT_BODY.kind())
                    || kind.equals(XiniKind.FN_ITEM.kind()) || kind.equals(XiniKind.CHECK_ITEM.kind())
                    || kind.equals(XiniKind.COMPUTED_VALUE.kind())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a modifier list holds {@code secret}.
     *
     * @param modifiers the written modifiers
     * @return whether one of them is {@code secret}
     */
    private static boolean hasSecret(@NotNull final List<ModifierView> modifiers) {
        for (final ModifierView modifier : modifiers) {
            if (modifier.keyword() == XiniKind.SECRET) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reads the text of a span of a document.
     *
     * @param document the document
     * @param span a span in the document's unit
     * @return the text, or {@code null} when the span lies elsewhere
     */
    @Nullable
    private static String textOf(@NotNull final XiniDocument document, @NotNull final Span span) {
        final String text = document.text();
        if (!span.unit().equals(document.unit().id()) || span.end() > text.length()) {
            return null;
        }
        return text.substring(span.start(), span.end());
    }
}
