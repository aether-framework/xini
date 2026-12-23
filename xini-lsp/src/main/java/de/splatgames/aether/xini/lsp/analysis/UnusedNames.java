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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.pipeline.query.QueryEngine;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.lsp.diagnostic.XiniLspCodes;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.CheckedScript;
import de.splatgames.aether.xini.script.ItemRef;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.check.CheckedBody;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirFunction;
import de.splatgames.aether.xini.script.hir.HirMethod;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.hir.MethodRef;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.item.CheckItemView;
import de.splatgames.aether.xini.syntax.view.entry.ModifierView;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import de.splatgames.aether.xini.syntax.view.script.declaration.AttributeView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ParamListView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ParamView;
import de.splatgames.aether.xini.syntax.view.script.expression.CallExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ClosureExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ClosureParamView;
import de.splatgames.aether.xini.syntax.view.script.expression.FieldInitView;
import de.splatgames.aether.xini.syntax.view.script.expression.MethodCallExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.NameExprView;
import de.splatgames.aether.xini.syntax.view.script.pattern.BindingPatternView;
import de.splatgames.aether.xini.syntax.view.script.pattern.NamePatternView;
import de.splatgames.aether.xini.syntax.view.script.type.NamedTypeView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the names of the root document that nothing uses, which the editor greys.
 *
 * <p>The declarations of the file form a graph: each points to those that its text names. What the application or the
 * runtime reads - keys, functions of sections, checks, public items of a module - is used, and so is everything that
 * can be reached from there. The rest is unused, so a function that only unused functions call is greyed with them. An
 * import is used as soon as any code names it, and a parameter as soon as its own body reads it.
 *
 * <p>Uses are counted generously. Where the checker gives no answer, such as behind a host function that the editor
 * does not know or in a branch that is not taken, every name that is written counts as a use of whatever bears that
 * name. A greyed name that is in use would be wrong; a name that keeps its colour is only less helpful.
 *
 * <h2>Thread safety</h2>
 * An instance serves one call on one thread.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class UnusedNames {

    /**
     * Number of steps between cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * A word of source text.
     */
    @NotNull
    private static final Pattern WORD = Pattern.compile("[\\p{L}_][\\p{L}\\p{M}\\p{N}_]*");

    /**
     * The letters of a literal or a word, among them the name of a unit.
     */
    @NotNull
    private static final Pattern UNIT = Pattern.compile("\\p{L}+");

    /**
     * The load of the check.
     */
    @NotNull
    private final XiniEditorLoad load;

    /**
     * The query evaluator of the load.
     */
    @NotNull
    private final QueryEngine evaluator;

    /**
     * The root document.
     */
    @NotNull
    private final XiniDocument document;

    /**
     * The root file.
     */
    @NotNull
    private final FileKey file;

    /**
     * The script items of the file.
     */
    @NotNull
    private final ScriptItems items;

    /**
     * The declarations of the file.
     */
    @NotNull
    private final List<Node> nodes = new ArrayList<>();

    /**
     * The declarations apart from methods, by name.
     */
    @NotNull
    private final Map<String, List<Node>> named = new HashMap<>();

    /**
     * The methods by name.
     */
    @NotNull
    private final Map<String, List<Node>> methods = new HashMap<>();

    /**
     * The declarations by the start of their text.
     */
    @NotNull
    private final TreeMap<Integer, Node> byStart = new TreeMap<>();

    /**
     * The quantity types of the file, and the imports of quantity types, by the names of their units.
     */
    @NotNull
    private final Map<String, List<Node>> units = new HashMap<>();

    /**
     * Stands for everything that the application or the runtime reads.
     */
    @NotNull
    private final Node root = new Node("", "", Span.of(0, 0, 0), 0);

    /**
     * Start offsets of the names that the checker resolved to a local.
     */
    @NotNull
    private final Set<Integer> localNames = new HashSet<>();

    /**
     * The callees of the checked calls by the span of the call.
     */
    @NotNull
    private final Map<Span, BodyUses.Callee> calls = new HashMap<>();

    /**
     * The closures of the checked bodies by their span.
     */
    @NotNull
    private final Map<Span, Parameters> closures = new HashMap<>();

    /**
     * The functions, methods and section functions that have a checked body, by the start of their parameter list.
     */
    @NotNull
    private final Map<Integer, Parameters> functions = new HashMap<>();

    /**
     * Start offsets of the names that the checker gives no answer for, by name.
     */
    @NotNull
    private final Map<String, TreeSet<Integer>> unresolved = new HashMap<>();

    /**
     * The hints found so far.
     */
    @NotNull
    private final List<Diagnostic> hints = new ArrayList<>();

    /**
     * The items that carry {@code @allow("unused")}.
     */
    @NotNull
    private List<Span> allowed = List.of();

    /**
     * Steps since the start, for the cancellation polls.
     */
    private int steps;

    /**
     * Creates the analysis of one document.
     *
     * @param load load of the check
     * @param document the root document of the load
     */
    private UnusedNames(@NotNull final XiniEditorLoad load, @NotNull final XiniDocument document) {
        this.load = load;
        this.evaluator = load.evaluator();
        this.document = document;
        this.file = load.rootFile();
        this.items = this.evaluator.get(XiniScriptQueries.SCRIPT_ITEMS, this.file);
    }

    /**
     * Returns one {@code XINI7202} hint for every name of the root document that nothing uses.
     *
     * <p>A document with an error gets no hint: what it uses is not known before the error is repaired.
     *
     * @param load load of the check
     * @param reported the diagnostics of the check that the editor shows
     * @return hints at the names, ascending, in the model's unit of the root document
     * @throws CancelledException if cancellation is observed
     */
    @NotNull
    static List<Diagnostic> hints(@NotNull final XiniEditorLoad load, @NotNull final List<Diagnostic> reported) {
        final XiniDocument document = load.graph().root();
        if (document == null || hasError(document.unit().id(), reported)) {
            return List.of();
        }
        return new UnusedNames(load, document).run();
    }

    /**
     * Reports whether a diagnostic is an error of a document.
     *
     * @param unit the unit of the document
     * @param reported the diagnostics
     * @return whether one is an error in the document or an error without a place
     */
    private static boolean hasError(@NotNull final SourceId unit, @NotNull final List<Diagnostic> reported) {
        for (final Diagnostic diagnostic : reported) {
            if (diagnostic.severity().compareTo(Severity.ERROR) < 0) {
                continue;
            }
            if (diagnostic.labels().isEmpty()) {
                return true;
            }
            for (final Label label : diagnostic.labels()) {
                if (label.span().unit().equals(unit)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Returns the spans of the items of the root document that carry {@code @allow("unused")}.
     *
     * <p>The warning {@code XINI2801} and the hint {@code XINI7202} stay silent inside such an item, however deep.
     *
     * @param load load of the check
     * @return the spans in the model's unit of the root document, empty without a document
     * @throws CancelledException if cancellation is observed
     */
    @NotNull
    static List<Span> allowedItems(@NotNull final XiniEditorLoad load) {
        final XiniDocument document = load.graph().root();
        if (document == null) {
            return List.of();
        }
        final SyntaxTree scripts = load.evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, load.rootFile()).tree();
        return allowedItems((scripts == null ? document.syntax() : scripts).root());
    }

    /**
     * Finds the items with {@code @allow("unused")} below a node.
     *
     * @param tree the root of the syntax
     * @return the spans of the items
     */
    @NotNull
    private static List<Span> allowedItems(@NotNull final SyntaxNode tree) {
        final List<Span> items = new ArrayList<>();
        for (final SyntaxNode node : tree.descendants()) {
            if (!node.kind().equals(XiniKind.ATTRIBUTE.kind())) {
                continue;
            }
            final AttributeView attribute = new AttributeView(node);
            final SyntaxToken name = attribute.nameToken();
            final SyntaxNode item = node.parent();
            if (name == null || item == null || !"allow".equals(ScriptIdentifiers.normalize(name.text()))) {
                continue;
            }
            for (final SyntaxToken argument : attribute.arguments()) {
                final String text = argument.text();
                if (text.length() >= 2 && "unused".equals(text.substring(1, text.length() - 1))) {
                    items.add(item.span());
                    break;
                }
            }
        }
        return items;
    }

    /**
     * Runs the analysis.
     *
     * @return the hints, ascending
     */
    @NotNull
    private List<Diagnostic> run() {
        final SyntaxTree scripts = this.evaluator.get(XiniScriptQueries.SCRIPT_SYNTAX, this.file).tree();
        final SyntaxNode tree = (scripts == null ? this.document.syntax() : scripts).root();
        this.allowed = allowedItems(tree);
        this.declarations();
        this.quantities();
        final List<Node> imports = this.imports();
        if (scripts != null) {
            this.blockBodies();
            this.sectionBodies(tree);
        }
        this.names(tree);
        for (final SyntaxToken token : tree.descendantTokens()) {
            this.poll();
            this.unitsOf(token, scripts == null);
        }
        this.inactiveText();
        this.parameters(tree);
        this.reach();
        for (final Node node : this.nodes) {
            if (!node.used) {
                this.hint(node.phrase, node.name, node.nameSpan, node.whole);
            }
        }
        for (final Node node : imports) {
            if (!node.used && !this.isWritten(node)) {
                this.hint(node.phrase, node.name, node.nameSpan, node.whole);
            }
        }
        this.hints.sort(Comparator.comparingInt(hint -> hint.labels().getFirst().span().start()));
        return this.hints;
    }

    /**
     * Reports whether the name of an import stands somewhere else in the file, also where it is only plain text: it can
     * be a script that lost its braces.
     *
     * @param node the import
     * @return {@code true} if the name stands outside of comments and of the import itself
     */
    private boolean isWritten(@NotNull final Node node) {
        for (final SyntaxToken token : this.document.syntax().root().descendantTokens()) {
            this.poll();
            final Span span = token.span();
            if (node.whole != null && node.whole.start() <= span.start() && span.end() <= node.whole.end()) {
                continue;
            }
            final String text = token.text();
            for (int at = text.indexOf(node.name); at >= 0; at = text.indexOf(node.name, at + 1)) {
                final int end = at + node.name.length();
                final int place = span.start() + at;
                if ((at == 0 || !Character.isUnicodeIdentifierPart(text.charAt(at - 1)))
                        && (end == text.length() || !Character.isUnicodeIdentifierPart(text.charAt(end)))
                        && (node.whole == null || place < node.whole.start() || place >= node.whole.end())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Collects the items and methods of the {@code script} blocks.
     */
    private void declarations() {
        boolean exports = false;
        for (final ScriptItems.Declaration declaration : this.items.declarations()) {
            this.poll();
            exports |= declaration.isPublic();
            final ItemKind kind = declaration.symbol().kind();
            if (!declaration.isAccepted() || !kind.mayBePublic()) {
                continue;
            }
            final Node node = this.declare(kind.phrase(), declaration.symbol().name().text(), declaration.nameSpan(),
                    declaration.span(), declaration.isPublic());
            this.named.computeIfAbsent(node.name, _ -> new ArrayList<>()).add(node);
        }
        for (final ScriptItems.ImplBlock block : this.items.impls()) {
            final String owner = block.typeName().text();
            for (final ScriptItems.Method method : block.methods()) {
                this.poll();
                // another file can get a value of a private type from a public function and call its methods
                final Node node = this.declare(method.hasSelf() ? "method" : "associated function",
                        method.name().text(), method.nameSpan(), method.span(), exports);
                node.owner = owner;
                this.methods.computeIfAbsent(node.name, _ -> new ArrayList<>()).add(node);
            }
        }
    }

    /**
     * Collects the quantity types of the file.
     */
    private void quantities() {
        final boolean module = this.moduleName() != null;
        for (final QuantityDeclaration quantity : this.evaluator.get(XiniModelQueries.QUANTITY_TYPES, this.file)
                .declarations()) {
            this.poll();
            final Node node = this.declare(ItemKind.QUANTITY.phrase(), ScriptIdentifiers.normalize(quantity.name()),
                    quantity.nameSpan(), quantity.span(), module && quantity.isPublic());
            this.named.computeIfAbsent(node.name, _ -> new ArrayList<>()).add(node);
            this.unitsOf(quantity, node);
        }
    }

    /**
     * Collects the imports of the {@code script} blocks, except those of every name of a module.
     *
     * @return the imports
     */
    @NotNull
    private List<Node> imports() {
        final List<Node> imports = new ArrayList<>();
        for (final ScriptItems.UseItem use : this.items.uses()) {
            this.poll();
            final String name = use.name().text();
            if ("*".equals(name)) {
                continue;
            }
            final Span span = use.aliasSpan() == null ? use.nameSpan() : use.aliasSpan();
            final Node node = new Node("import", use.localName().text(), span, use.span().end());
            node.imported = true;
            node.whole = use.span();
            node.used = node.name.startsWith("_");
            imports.add(node);
            this.named.computeIfAbsent(node.name, _ -> new ArrayList<>()).add(node);
            final ResourceId target = this.evaluator.get(XiniModelQueries.MODULE_TABLE, this.load.key())
                    .find(use.module());
            final QuantityDeclaration quantity = target == null ? null : this.evaluator.get(
                    XiniModelQueries.QUANTITY_TYPES, new FileKey(this.load.key(), target)).find(name);
            if (quantity != null) {
                this.unitsOf(quantity, node);
            }
        }
        for (final ScriptItems.PreludeUse use : this.items.preludeUses()) {
            this.poll();
            final Span span = use.aliasSpan() == null ? use.nameSpan() : use.aliasSpan();
            final Node node = new Node("import", use.localName().text(), span, use.span().end());
            node.imported = true;
            node.whole = use.span();
            node.used = node.name.startsWith("_");
            imports.add(node);
            this.named.computeIfAbsent(node.name, _ -> new ArrayList<>()).add(node);
        }
        return imports;
    }

    /**
     * Adds a declaration to the graph.
     *
     * @param phrase what is declared
     * @param name its name
     * @param nameSpan the span of the name
     * @param span the span of the whole declaration
     * @param used whether something outside the file may use it
     * @return the declaration
     */
    @NotNull
    private Node declare(@NotNull final String phrase, @NotNull final String name, @NotNull final Span nameSpan,
                         @NotNull final Span span, final boolean used) {
        final Node node = new Node(phrase, name, nameSpan, span.end());
        if (used || name.startsWith("_")) {
            this.root.uses.add(node);
        }
        this.nodes.add(node);
        this.byStart.put(span.start(), node);
        return node;
    }

    /**
     * Remembers the units of a quantity type.
     *
     * @param quantity the quantity type
     * @param node the declaration or import that a unit uses
     */
    private void unitsOf(@NotNull final QuantityDeclaration quantity, @NotNull final Node node) {
        for (final QuantityDeclaration.UnitSite unit : quantity.units()) {
            this.units.computeIfAbsent(unit.name(), _ -> new ArrayList<>()).add(node);
        }
    }

    /**
     * Walks the checked bodies of the functions, constants and methods of the {@code script} blocks.
     */
    private void blockBodies() {
        for (final ScriptItems.Declaration declaration : this.items.declarations()) {
            this.poll();
            if (!declaration.isAccepted()) {
                continue;
            }
            final ItemRef ref = new ItemRef(this.file, declaration.symbol().name().text());
            if (declaration.symbol().kind() == ItemKind.FN) {
                final HirFunction function = this.guarded(
                        () -> this.evaluator.get(XiniScriptQueries.FUNCTION_BODY, ref));
                if (function != null) {
                    this.body(function.body(), function.parameters(), declaration.span());
                }
            } else if (declaration.symbol().kind() == ItemKind.CONST) {
                final CheckedBody constant = this.guarded(
                        () -> this.evaluator.get(XiniScriptQueries.CONSTANT_BODY, ref));
                if (constant != null) {
                    this.body(constant.body(), List.of(), declaration.span());
                }
            }
        }
        for (final ScriptItems.ImplBlock block : this.items.impls()) {
            final String owner = block.typeName().text();
            final ScriptItems.Declaration type = this.items.find(owner, XiniNamespace.TYPE);
            if (type == null || type.symbol().kind() != ItemKind.STRUCT && type.symbol().kind() != ItemKind.ENUM) {
                continue;
            }
            for (final ScriptItems.Method method : block.methods()) {
                this.poll();
                final ItemRef ref = new ItemRef(this.file, owner, method.name().text());
                final HirMethod checked = this.guarded(() -> this.evaluator.get(XiniScriptQueries.METHOD_BODY, ref));
                if (checked != null) {
                    final int receiver = method.hasSelf() && !checked.parameters().isEmpty() ? 1 : 0;
                    this.body(checked.body(), checked.parameters().subList(receiver, checked.parameters().size()),
                            method.span());
                }
            }
        }
    }

    /**
     * Walks the checked bodies of the keys, functions and checks of sections.
     *
     * @param tree the root of the file's script syntax
     */
    private void sectionBodies(@NotNull final SyntaxNode tree) {
        final FileEntries entries = this.evaluator.get(XiniModelQueries.FILE_ENTRIES, this.file);
        for (final Declaration declaration : entries.declarations()) {
            this.poll();
            if (declaration.resource().equals(this.file.resource())
                    && declaration.value() instanceof XiniValue.Script) {
                this.sectionBody(declaration.path(), declaration.span());
            }
        }
        final Map<Integer, XiniPath> headers = new HashMap<>();
        for (final SectionDeclaration section : entries.sections()) {
            headers.put(section.span().start(), section.path());
        }
        for (final SyntaxNode node : tree.descendants()) {
            this.poll();
            final String name;
            if (node.kind().equals(XiniKind.FN_ITEM.kind())) {
                name = new FunctionItemView(node).name();
            } else if (node.kind().equals(XiniKind.CHECK_ITEM.kind())) {
                name = new CheckItemView(node).name();
            } else {
                continue;
            }
            final XiniPath section = sectionOf(node, headers);
            if (section != null && name != null && !name.isEmpty() && section.length() < XiniPath.MAX_LENGTH) {
                this.sectionBody(section.child(ScriptIdentifiers.normalize(name)), node.span());
            }
        }
    }

    /**
     * Walks the checked body of one key, function or check of a section.
     *
     * @param path the path of the key
     * @param span the text of the key
     */
    private void sectionBody(@NotNull final XiniPath path, @NotNull final Span span) {
        final KeyDefinition definition = new KeyDefinition(this.file, path);
        final CheckedScript checked = this.guarded(() -> this.evaluator.get(XiniScriptQueries.CHECKED_KEY, definition));
        if (checked != null) {
            this.body(checked.body().body(), checked.body().locals(), span);
        }
    }

    /**
     * Walks one checked body.
     *
     * @param body the body
     * @param parameters the locals that begin with the parameters of the body
     * @param span the text of the declaration
     */
    private void body(@NotNull final HirExpr body, @NotNull final List<LocalId> parameters, @NotNull final Span span) {
        if (!span.contains(body.span())) {
            // a later definition of the same key has the checked body
            return;
        }
        final BodyUses uses = BodyUses.of(body, this.localNames, this.calls, this::poll);
        this.functions.put(span.start(), new Parameters(uses, parameters));
        for (final HirExpr.Closure closure : uses.closures()) {
            this.closures.put(closure.span(), new Parameters(uses, closure.parameters()));
        }
    }

    /**
     * Adds the uses that the names of the file's syntax make.
     *
     * @param tree the root of the file's syntax
     */
    private void names(@NotNull final SyntaxNode tree) {
        for (final SyntaxNode node : tree.descendants()) {
            this.poll();
            final SyntaxKind kind = node.kind();
            if (kind.equals(XiniKind.NAME_EXPR.kind())) {
                final NameExprView name = new NameExprView(node);
                this.path(name.qualifier(), name.names());
                final SyntaxNode parent = node.parent();
                if (name.isQualified() && !name.names().isEmpty()
                        && (parent == null || !parent.kind().equals(XiniKind.CALL_EXPR.kind()))) {
                    this.anyMethod(name.names().getLast());
                }
            } else if (kind.equals(XiniKind.CALL_EXPR.kind())) {
                if (new CallExprView(node).callee() instanceof final NameExprView name && name.isQualified()
                        && !name.names().isEmpty()) {
                    this.call(node, name.names().getLast());
                }
            } else if (kind.equals(XiniKind.METHOD_CALL_EXPR.kind())) {
                this.call(node, new MethodCallExprView(node).nameToken());
            } else if (kind.equals(XiniKind.NAME_PATTERN.kind())) {
                final NamePatternView name = new NamePatternView(node);
                this.path(name.qualifier(), name.names());
            } else if (kind.equals(XiniKind.BINDING_PATTERN.kind())) {
                final SyntaxToken name = new BindingPatternView(node).nameToken();
                if (name != null && !alwaysBinds(node)) {
                    this.path(List.of(), List.of(name));
                }
            } else if (kind.equals(XiniKind.TYPE_REFERENCE.kind())) {
                final NamedTypeView type = new NamedTypeView(node);
                final SyntaxNode parent = node.parent();
                if (type.nameToken() != null && (parent == null || !parent.kind().equals(XiniKind.IMPL_DECL.kind()))) {
                    this.path(type.qualifier(), List.of(type.nameToken()));
                }
            } else if (kind.equals(XiniKind.FIELD_INIT.kind())) {
                final FieldInitView field = new FieldInitView(node);
                if (field.isShorthand() && field.nameToken() != null) {
                    this.path(List.of(), List.of(field.nameToken()));
                }
            } else if (kind.equals(XiniKind.ATTRIBUTE.kind()) || kind.equals(XiniKind.MODIFIER_ARGUMENT.kind())) {
                this.words(node.text(), node.span().start());
            }
        }
    }

    /**
     * Reports whether a binding pattern stands where a plain name always declares a local.
     *
     * @param pattern the binding pattern
     * @return whether it is the whole pattern of a {@code let}, a {@code for} or a closure parameter
     */
    private static boolean alwaysBinds(@NotNull final SyntaxNode pattern) {
        final SyntaxNode parent = pattern.parent();
        return parent != null && (parent.kind().equals(XiniKind.LET_STMT.kind())
                || parent.kind().equals(XiniKind.FOR_EXPR.kind())
                || parent.kind().equals(XiniKind.CLOSURE_PARAM.kind()));
    }

    /**
     * Adds the use that a written path makes.
     *
     * @param qualifier the names before the first double colon: a module, or a type before one of its members; empty
     *     without one
     * @param names the names behind it, or the only name
     */
    private void path(@NotNull final List<SyntaxToken> qualifier, @NotNull final List<SyntaxToken> names) {
        if (names.isEmpty()) {
            return;
        }
        final SyntaxToken first = names.getFirst();
        final String name = ScriptIdentifiers.normalize(first.text());
        final int offset = first.span().start();
        if (!qualifier.isEmpty()) {
            if (qualifier.size() == 1) {
                final SyntaxToken type = qualifier.getFirst();
                this.use(this.named.get(ScriptIdentifiers.normalize(type.text())), type.span().start(), true);
            }
            final StringBuilder module = new StringBuilder();
            for (final SyntaxToken part : qualifier) {
                if (part.kind().equals(XiniKind.IDENT.kind())) {
                    module.append(module.isEmpty() ? "" : ".").append(ScriptIdentifiers.normalize(part.text()));
                }
            }
            final ModuleName own = this.moduleName();
            if (own != null && own.toString().contentEquals(module)) {
                this.use(this.named.get(name), offset, false);
            }
            return;
        }
        if (!this.localNames.contains(offset)) {
            this.use(this.named.get(name), offset, true);
            this.unresolved.computeIfAbsent(name, _ -> new TreeSet<>()).add(offset);
        }
    }

    /**
     * Adds the use that a call of a method or associated function makes.
     *
     * @param node the call
     * @param name the called name, or {@code null} when it is missing
     */
    private void call(@NotNull final SyntaxNode node, @Nullable final SyntaxToken name) {
        final BodyUses.Callee callee = this.calls.get(node.span());
        if (callee == null) {
            if (name != null) {
                this.anyMethod(name);
            }
            return;
        }
        final MethodRef method = callee.method();
        if (method == null || !method.owner().file().equals(this.file.resource())) {
            return;
        }
        final String owner = method.owner().name().text();
        for (final Node candidate : this.methods.getOrDefault(method.name(), List.of())) {
            if (owner.equals(candidate.owner)) {
                this.ownerOf(node.span().start()).uses.add(candidate);
            }
        }
    }

    /**
     * Adds a use of every method of one name, where the checker does not tell which one is meant.
     *
     * @param name the written name
     */
    private void anyMethod(@NotNull final SyntaxToken name) {
        this.use(this.methods.get(ScriptIdentifiers.normalize(name.text())), name.span().start(), false);
    }

    /**
     * Adds the uses of the units in a token.
     *
     * @param token the token
     * @param raw whether the file has no script syntax, so that every word of it counts as a name
     */
    private void unitsOf(@NotNull final SyntaxToken token, final boolean raw) {
        if (raw) {
            final Node owner = this.ownerOf(token.span().start());
            if (owner == this.root) {
                this.words(token.text(), token.span().start());
            }
            return;
        }
        if (this.units.isEmpty()) {
            return;
        }
        final SyntaxKind kind = token.kind();
        final boolean literal = kind.equals(XiniKind.UNIT_LITERAL.kind())
                || kind.equals(XiniKind.DURATION_LITERAL.kind())
                || kind.equals(XiniKind.SIZE_LITERAL.kind()) || kind.equals(XiniKind.INT_LITERAL.kind())
                || kind.equals(XiniKind.FLOAT_LITERAL.kind()) || kind.equals(XiniKind.BARE_VALUE.kind());
        if (literal || kind.equals(XiniKind.IDENT.kind()) && followsDot(token)) {
            this.units(token.text(), token.span().start());
        }
    }

    /**
     * Reports whether a name stands behind a dot or a double colon.
     *
     * @param token the name
     * @return whether the token before it is one of the two
     */
    private static boolean followsDot(@NotNull final SyntaxToken token) {
        final SyntaxToken before = token.previousToken();
        return before != null
                && (before.kind().equals(XiniKind.DOT.kind()) || before.kind().equals(XiniKind.COLON_COLON.kind()));
    }

    /**
     * Adds the uses of the units that a piece of text names.
     *
     * @param text the text
     * @param offset where it starts in the file
     */
    private void units(@NotNull final String text, final int offset) {
        final Matcher matcher = UNIT.matcher(text);
        while (matcher.find()) {
            this.poll();
            this.use(this.units.get(matcher.group()), offset, true);
        }
    }

    /**
     * Counts every word of a piece of text as a use of whatever bears that name.
     *
     * @param text the text
     * @param offset where it starts in the file
     */
    private void words(@NotNull final String text, final int offset) {
        final Matcher matcher = WORD.matcher(text);
        while (matcher.find()) {
            this.poll();
            final String name = ScriptIdentifiers.normalize(matcher.group());
            this.use(this.named.get(name), offset, true);
            this.use(this.methods.get(name), offset, false);
            this.unresolved.computeIfAbsent(name, _ -> new TreeSet<>()).add(offset + matcher.start());
        }
        this.units(text, offset);
    }

    /**
     * Counts every word of the branches that are not taken as a use that the application makes.
     */
    private void inactiveText() {
        final String text = this.document.text();
        for (final TextRange range : this.evaluator.get(XiniModelQueries.ACTIVE_ITEMS, this.file).inactiveRanges()) {
            final Matcher matcher = WORD.matcher(text).region(range.start(), Math.min(range.end(), text.length()));
            while (matcher.find()) {
                this.poll();
                final String name = ScriptIdentifiers.normalize(matcher.group());
                this.useOf(this.root, this.named.get(name));
                this.useOf(this.root, this.methods.get(name));
                this.unresolved.computeIfAbsent(name, _ -> new TreeSet<>()).add(matcher.start());
            }
            final Matcher unit = UNIT.matcher(text).region(range.start(), Math.min(range.end(), text.length()));
            while (unit.find()) {
                this.poll();
                this.useOf(this.root, this.units.get(unit.group()));
            }
        }
    }

    /**
     * Adds a use by the declaration around an offset.
     *
     * @param targets what is used, or {@code null} for nothing
     * @param offset the offset
     * @param imports whether imports count, which a qualified name or a method does not use
     */
    private void use(@Nullable final List<Node> targets, final int offset, final boolean imports) {
        if (targets == null) {
            return;
        }
        final Node owner = this.ownerOf(offset);
        for (final Node target : targets) {
            if (target.imported) {
                target.used |= imports;
            } else {
                owner.uses.add(target);
            }
        }
    }

    /**
     * Adds a use by a declaration.
     *
     * @param owner what uses the targets
     * @param targets what is used, or {@code null} for nothing
     */
    private void useOf(@NotNull final Node owner, @Nullable final List<Node> targets) {
        if (targets != null) {
            for (final Node target : targets) {
                target.used |= target.imported;
                owner.uses.add(target);
            }
        }
    }

    /**
     * Finds the declaration whose text holds an offset.
     *
     * @param offset the offset
     * @return the declaration, or the root outside all of them
     */
    @NotNull
    private Node ownerOf(final int offset) {
        final Map.Entry<Integer, Node> entry = this.byStart.floorEntry(offset);
        return entry != null && offset < entry.getValue().end ? entry.getValue() : this.root;
    }

    /**
     * Marks everything that can be reached from the root as used.
     */
    private void reach() {
        final ArrayDeque<Node> open = new ArrayDeque<>();
        open.push(this.root);
        while (!open.isEmpty()) {
            for (final Node target : open.pop().uses) {
                this.poll();
                if (!target.used) {
                    target.used = true;
                    open.push(target);
                }
            }
        }
    }

    /**
     * Adds the hints of the parameters that their body does not read.
     *
     * @param tree the root of the file's syntax
     */
    private void parameters(@NotNull final SyntaxNode tree) {
        for (final SyntaxNode node : tree.descendants()) {
            this.poll();
            final SyntaxKind kind = node.kind();
            if (kind.equals(XiniKind.CLOSURE_EXPR.kind())) {
                final Parameters closure = this.closures.get(node.span());
                final List<ClosureParamView> written = new ClosureExprView(node).parameters();
                if (closure != null && closure.locals.size() == written.size()) {
                    for (int index = 0; index < written.size(); index++) {
                        if (written.get(index).pattern() instanceof final BindingPatternView binding
                                && binding.subPattern() == null) {
                            this.parameter(closure, index, binding.nameToken(), node.span());
                        }
                    }
                }
            } else if (kind.equals(XiniKind.FN_DECL.kind()) || kind.equals(XiniKind.FN_ITEM.kind())) {
                final Parameters function = this.functions.get(node.span().start());
                if (kind.equals(XiniKind.FN_ITEM.kind()) && isPrescribed(node)) {
                    continue;
                }
                final SyntaxNode script = node.child(XiniKind.SCRIPT_BODY.kind());
                final SyntaxNode list = (script == null ? node : script).child(XiniKind.PARAM_LIST.kind());
                if (function == null || list == null) {
                    continue;
                }
                final List<ParamView> written = new ParamListView(list).parameters();
                for (int index = 0; index < written.size() && index < function.locals.size(); index++) {
                    this.parameter(function, index, written.get(index).nameToken(), node.span());
                }
            }
        }
    }

    /**
     * Reports whether the parameters of a function of a section are prescribed by another definition.
     *
     * @param node the function item
     * @return whether the function is {@code open} or {@code override}
     */
    private static boolean isPrescribed(@NotNull final SyntaxNode node) {
        for (final ModifierView modifier : new FunctionItemView(node).modifiers()) {
            final XiniKind keyword = modifier.keyword();
            if (keyword == XiniKind.OPEN || keyword == XiniKind.OVERRIDE) {
                return true;
            }
        }
        return false;
    }

    /**
     * Adds the hint of one parameter when its body does not read it.
     *
     * @param function the function or closure
     * @param index the place of the parameter
     * @param token the written name, or {@code null} when it is missing
     * @param span the text of the function or closure
     */
    private void parameter(@NotNull final Parameters function, final int index, @Nullable final SyntaxToken token,
                           @NotNull final Span span) {
        if (token == null) {
            return;
        }
        final String name = ScriptIdentifiers.normalize(token.text());
        final LocalId local = function.locals.get(index);
        if (name.startsWith("_") || !local.name().equals(name) || function.uses.reads(local)) {
            return;
        }
        final TreeSet<Integer> written = this.unresolved.get(name);
        final Integer next = written == null ? null : written.ceiling(span.start());
        if (next == null || next >= span.end()) {
            this.hint("parameter", name, token.span(), null);
        }
    }

    /**
     * Adds one hint.
     *
     * @param phrase what is unused
     * @param name its name
     * @param span the span of the name
     * @param whole the span of the import that can be deleted, or {@code null} where nothing is offered
     */
    private void hint(@NotNull final String phrase, @NotNull final String name, @NotNull final Span span,
                      @Nullable final Span whole) {
        for (final Span allowed : this.allowed) {
            if (allowed.contains(span)) {
                return;
            }
        }
        final Diagnostic.Builder hint = Diagnostic.builder(XiniLspCodes.UNUSED_NAME,
                        XiniLspCodes.UNUSED_NAME.message(Arg.text("what", phrase + " `" + name + "`")))
                .primary(span, null)
                .tag(DiagnosticTag.UNNECESSARY);
        if (whole != null) {
            final Diagnostic.Builder _ = hint.suggest(TextFixes.certain("Remove the unused import",
                    removal(this.document.unit().text().asString(), whole)));
        }
        this.hints.add(hint.build());
    }

    /**
     * Deletes an import, with its line and the documentation above it if nothing else stands there.
     *
     * @param text the text of the file
     * @param span the span of the import
     * @return the edit
     */
    @NotNull
    private static TextEdit removal(@NotNull final String text, @NotNull final Span span) {
        int start = span.start();
        while (start > 0 && isBlank(text.charAt(start - 1))) {
            start--;
        }
        int end = span.end();
        while (end < text.length() && isBlank(text.charAt(end))) {
            end++;
        }
        final boolean first = start == 0 || isLineEnd(text.charAt(start - 1));
        if (first && end < text.length() && isLineEnd(text.charAt(end))) {
            start = documented(text, start);
            return TextEdit.replace(Span.of(span.unit(), start,
                    end + (text.startsWith("\r\n", end) ? 2 : 1)), "");
        }
        return TextEdit.replace(Span.of(span.unit(), span.start(), end), "");
    }

    /**
     * Finds the documentation lines directly above a line.
     *
     * @param text the text of the file
     * @param line the start of the line
     * @return the start of the first of them, or {@code line} without any
     */
    private static int documented(@NotNull final String text, final int line) {
        int start = line;
        while (start > 0) {
            int above = start - (start > 1 && text.charAt(start - 1) == '\n' && text.charAt(start - 2) == '\r' ? 2 : 1);
            final int end = above;
            while (above > 0 && !isLineEnd(text.charAt(above - 1))) {
                above--;
            }
            final String content = text.substring(above, end).strip();
            if (!content.startsWith("///") || content.startsWith("////")) {
                break;
            }
            start = above;
        }
        return start;
    }

    /**
     * Reports whether a character is a blank within a line.
     *
     * @param character the character
     * @return whether it is a space or a tabulator
     */
    private static boolean isBlank(final char character) {
        return character == ' ' || character == '\t';
    }

    /**
     * Reports whether a character ends a line.
     *
     * @param character the character
     * @return whether it is a line feed or a carriage return
     */
    private static boolean isLineEnd(final char character) {
        return character == '\n' || character == '\r';
    }

    /**
     * Returns the module name of the file.
     *
     * @return the name, or {@code null} without one
     */
    @Nullable
    private ModuleName moduleName() {
        return this.evaluator.get(XiniModelQueries.MODULE_TABLE, this.load.key()).nameOf(this.file.resource());
    }

    /**
     * Finds the path of the section around a function or check.
     *
     * @param node the item node
     * @param headers section paths by the start of their header
     * @return the path, or {@code null} when the item stands in no active section
     */
    @Nullable
    private static XiniPath sectionOf(@NotNull final SyntaxNode node, @NotNull final Map<Integer, XiniPath> headers) {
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
     * Runs a query of a body; a body the checker refuses to give yields nothing.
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
            this.load.cancellation().checkCancelled();
            return null;
        }
    }

    /**
     * Counts one step and observes cancellation once in a while.
     */
    private void poll() {
        if (this.steps++ % POLL_INTERVAL == 0) {
            this.load.cancellation().checkCancelled();
        }
    }

    /**
     * A declaration or import of the file.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Node {

        /**
         * What is declared, in the words of a message.
         */
        @NotNull
        private final String phrase;

        /**
         * The normalized name.
         */
        @NotNull
        private final String name;

        /**
         * The span of the name.
         */
        @NotNull
        private final Span nameSpan;

        /**
         * Where the declaration ends.
         */
        private final int end;

        /**
         * The declarations that the text of this one uses.
         */
        @NotNull
        private final Set<Node> uses = new HashSet<>();

        /**
         * The type that a method belongs to, or {@code null}.
         */
        @Nullable
        private String owner;

        /**
         * Whether this is an import, which any code uses that names it.
         */
        private boolean imported;

        /**
         * The whole import, or {@code null} for a declaration.
         */
        @Nullable
        private Span whole;

        /**
         * Whether the declaration is known to be used.
         */
        private boolean used;

        /**
         * Creates a declaration without uses.
         *
         * @param phrase what is declared
         * @param name its normalized name
         * @param nameSpan the span of the name
         * @param end where the declaration ends
         */
        private Node(@NotNull final String phrase, @NotNull final String name, @NotNull final Span nameSpan,
                     final int end) {
            this.phrase = phrase;
            this.name = name;
            this.nameSpan = nameSpan;
            this.end = end;
        }
    }

    /**
     * The parameters of a function or closure and what its body uses.
     *
     * @param uses what the body uses
     * @param locals locals that begin with the parameters in the order they are written
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Parameters(@NotNull BodyUses uses, @NotNull List<LocalId> locals) {
    }
}
