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
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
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
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.hir.MethodRef;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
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
     * Characters of a wrong place in which words are looked for.
     */
    private static final int MAX_WRONG_TEXT = 200;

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
     * The word that offers a declaration to other files, also where the file is no module yet.
     */
    @NotNull
    private static final Pattern PUBLIC = Pattern.compile("\\bpub\\b");

    /**
     * The errors of the syntax that leave no doubt where an item ends.
     */
    @NotNull
    private static final Set<XiniScriptSyntaxCodes> CLEAR = Set.of(XiniScriptSyntaxCodes.UNIT_DECLARATION_IN_SCRIPT,
            XiniScriptSyntaxCodes.MISSING_TAIL_EXPRESSION, XiniScriptSyntaxCodes.AS_CAST);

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
    private final Node root = new Node("", "", Span.of(0, 0, 0), Span.of(0, 0, 0));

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
     * The words of the file outside of comments, with their places, or {@code null} before the first question.
     */
    @Nullable
    private Map<String, List<Integer>> words;

    /**
     * The words of the values that are plain text, or {@code null} before the first question.
     */
    @Nullable
    private Set<String> plain;

    /**
     * Makes the changes that remove variables, or {@code null} before the first one.
     */
    @Nullable
    private UnusedVariables variables;

    /**
     * The offsets of the words at the places of errors, by word.
     */
    @NotNull
    private final Map<String, List<Integer>> wrong = new HashMap<>();

    /**
     * The checked bodies of the file.
     */
    @NotNull
    private final List<HirExpr> bodies = new ArrayList<>();

    /**
     * The {@code impl} blocks of the file by the name of their type.
     */
    @NotNull
    private final Map<String, List<ScriptItems.ImplBlock>> implsOf = new HashMap<>();

    /**
     * The root of the file's script syntax, or the file's own when it has none.
     */
    @NotNull
    private final SyntaxNode scripts;

    /**
     * The declarations with a {@code let} by the start of the statement.
     */
    @NotNull
    private final Map<Integer, HirStmt.Let> lets = new HashMap<>();

    /**
     * Whether the document has an error, so that not everything it uses is known.
     */
    private final boolean broken;

    /**
     * Whether an error leaves open where an item ends.
     */
    private final boolean unreadable;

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
     * The texts of the other files of the file's module in the load, read on first use.
     */
    @Nullable
    private List<String> siblings;

    /**
     * Steps since the start, for the cancellation polls.
     */
    private int steps;

    /**
     * Creates the analysis of one document.
     *
     * @param load load of the check
     * @param document the root document of the load
     * @param reported the diagnostics of the check that the editor shows
     */
    private UnusedNames(@NotNull final XiniEditorLoad load, @NotNull final XiniDocument document,
                        @NotNull final List<Diagnostic> reported) {
        this.load = load;
        this.evaluator = load.evaluator();
        this.document = document;
        this.file = load.rootFile();
        this.items = this.evaluator.get(XiniScriptQueries.SCRIPT_ITEMS, this.file);
        final SyntaxTree tree = this.evaluator.get(XiniScriptQueries.SCRIPT_SYNTAX, this.file).tree();
        this.scripts = (tree == null ? document.syntax() : tree).root();
        this.broken = hasError(document.unit().id(), reported, false);
        this.unreadable = this.broken && hasError(document.unit().id(), reported, true);
        if (this.broken) {
            this.wrongWords(reported);
        }
    }

    /**
     * Adds one {@code XINI7202} hint for every name of the root document that nothing uses, and to the warnings about
     * unused variables the change that removes the variable.
     *
     * <p>What a document with an error uses is not known before the error is repaired. There, only an item of a
     * {@code script} block whose name stands nowhere else in the file gets a hint.
     *
     * @param load load of the check
     * @param reported the diagnostics of the check that the editor shows
     * @return the diagnostics, then the hints at the names, ascending, in the model's unit of the root document
     * @throws CancelledException if cancellation is observed
     */
    @NotNull
    static List<Diagnostic> complete(@NotNull final XiniEditorLoad load, @NotNull final List<Diagnostic> reported) {
        final XiniDocument document = load.own();
        if (document == null) {
            return reported;
        }
        final UnusedNames names = new UnusedNames(load, document, reported);
        final List<Diagnostic> hints = names.run();
        final List<Diagnostic> complete = new ArrayList<>(reported.size() + hints.size());
        for (final Diagnostic diagnostic : reported) {
            names.poll();
            complete.add(names.removable(diagnostic));
        }
        complete.addAll(hints);
        return complete;
    }

    /**
     * Reports whether an error has one sure repair, as a forgotten semicolon at the end of a line has.
     *
     * <p>Such an error leaves no doubt either where the item ends.
     *
     * @param diagnostic the error
     * @return whether a tool may repair it without a question
     */
    private static boolean isSure(@NotNull final Diagnostic diagnostic) {
        for (final Suggestion suggestion : diagnostic.suggestions()) {
            if (suggestion.applicability() == Applicability.MACHINE_APPLICABLE) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a diagnostic is an error of a document.
     *
     * @param unit the unit of the document
     * @param reported the diagnostics
     * @param syntax whether only an error counts that leaves open where an item ends
     * @return whether one is an error in the document or an error without a place
     */
    static boolean hasError(@NotNull final SourceId unit, @NotNull final List<Diagnostic> reported,
                            final boolean syntax) {
        for (final Diagnostic diagnostic : reported) {
            if (diagnostic.severity().compareTo(Severity.ERROR) < 0
                    || syntax && (!(diagnostic.code() instanceof final XiniScriptSyntaxCodes code)
                    || CLEAR.contains(code) || isSure(diagnostic))) {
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
        final XiniDocument document = load.own();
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
        this.reach();
        if (this.broken) {
            for (final Node node : this.nodes) {
                if (!node.used && node.isItem && !this.isWritten(node.name, List.of(node.span))) {
                    this.hint(node.phrase, node.name, node.nameSpan, this.unreadable ? null : this.removal(node));
                }
            }
        } else {
            this.parameters(tree);
            this.users();
            for (final Node node : this.nodes) {
                if (!node.used) {
                    this.hint(node.phrase, node.name, node.nameSpan, this.removal(node));
                }
            }
            for (final Node node : imports) {
                if (!node.used && !this.isWritten(node.name, List.of(node.span))) {
                    this.hint(node.phrase, node.name, node.nameSpan, TextFixes.certain(
                            "Remove unused import `" + node.name + "`",
                            SourceRemoval.of(this.document.unit().text().asString(), List.of(node.span))
                                    .toArray(TextEdit[]::new)));
                }
            }
        }
        this.hints.sort(Comparator.comparingInt(hint -> hint.labels().getFirst().span().start()));
        return this.hints;
    }

    /**
     * Reports whether a name stands somewhere else in the file, also where it is only plain text: it can be a script
     * that lost its braces.
     *
     * @param name the name
     * @param own the places that do not count
     * @return {@code true} if the name stands outside of comments and of the places
     */
    private boolean isWritten(@NotNull final String name, @NotNull final List<Span> own) {
        if (this.words == null) {
            this.words = new HashMap<>();
            for (final SyntaxToken token : this.document.syntax().root().descendantTokens()) {
                final Matcher matcher = WORD.matcher(token.text());
                while (matcher.find()) {
                    this.poll();
                    this.words.computeIfAbsent(ScriptIdentifiers.normalize(matcher.group()), _ -> new ArrayList<>())
                            .add(token.span().start() + matcher.start());
                }
            }
        }
        for (final int place : this.words.getOrDefault(name, List.of())) {
            this.poll();
            if (own.stream().noneMatch(span -> span.start() <= place && place < span.end())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Remembers for every declaration which others name it, unused ones included.
     */
    private void users() {
        for (final Node node : this.nodes) {
            for (final Node target : node.uses) {
                this.poll();
                if (target != node) {
                    target.users.add(node);
                }
            }
        }
    }

    /**
     * Makes the change that removes an unused declaration.
     *
     * <p>A type goes with its {@code impl} blocks. There is no change when another declaration names the removed one,
     * even if nothing uses that one either, because it would no longer load.
     *
     * @param node the declaration
     * @return the change, or {@code null} when the rest of the file could need the declaration
     */
    @Nullable
    private Suggestion removal(@NotNull final Node node) {
        final String front = this.document.unit().text().asString().substring(node.span.start(), node.nameSpan.start());
        if (PUBLIC.matcher(front).find()) {
            return null;
        }
        final Set<Node> removed = new HashSet<>(Set.of(node));
        final List<Span> spans = new ArrayList<>(List.of(node.span));
        if (node.isItem && (node.phrase.equals(ItemKind.STRUCT.phrase())
                || node.phrase.equals(ItemKind.ENUM.phrase()))) {
            for (final ScriptItems.ImplBlock block : this.implsOf.getOrDefault(node.name, List.of())) {
                spans.add(block.span());
                for (final ScriptItems.Method method : block.methods()) {
                    final Node member = this.byStart.get(method.span().start());
                    if (member != null) {
                        removed.add(member);
                    }
                }
            }
        }
        for (final Node each : removed) {
            this.poll();
            if (each.used || !removed.containsAll(each.users)) {
                return null;
            }
        }
        if (node.owner == null && this.isPlainText(node.name) || this.isMeant(node.name, spans)) {
            return null;
        }
        final List<TextEdit> edits = SourceRemoval.of(this.document.unit().text().asString(), spans);
        return edits.isEmpty() ? null : TextFixes.likely("Remove unused " + node.phrase + " `" + node.name + "`",
                edits.toArray(TextEdit[]::new));
    }

    /**
     * Reports whether a misspelled name in an error can stand for a declaration, which is then only seemingly unused.
     *
     * @param name the name of the declaration
     * @param own the places that go with it
     * @return whether an error elsewhere stands at a word like it
     */
    private boolean isMeant(@NotNull final String name, @NotNull final List<Span> own) {
        for (final Map.Entry<String, List<Integer>> word : this.wrong.entrySet()) {
            this.poll();
            if (!TextFixes.nearest(word.getKey(), List.of(name)).isEmpty() && word.getValue().stream()
                    .anyMatch(place -> own.stream().noneMatch(span -> span.start() <= place && place < span.end()))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Collects the words at the places of the errors in the file.
     *
     * @param reported the diagnostics of the load
     */
    private void wrongWords(@NotNull final List<Diagnostic> reported) {
        final String text = this.document.unit().text().asString();
        for (final Diagnostic diagnostic : reported) {
            this.poll();
            final Span span = diagnostic.anchorSpan();
            if (diagnostic.severity().compareTo(Severity.ERROR) < 0 || span == null
                    || !span.unit().equals(this.document.unit().id())) {
                continue;
            }
            final Matcher matcher = WORD.matcher(text).region(span.start(),
                    Math.min(span.end(), span.start() + MAX_WRONG_TEXT));
            while (matcher.find()) {
                this.wrong.computeIfAbsent(ScriptIdentifiers.normalize(matcher.group()), _ -> new ArrayList<>())
                        .add(matcher.start());
            }
        }
    }

    /**
     * Reports whether a name stands in a value that is plain text, which can be a script that lost its braces.
     *
     * @param name the name
     * @return whether a plain value has the word
     */
    private boolean isPlainText(@NotNull final String name) {
        if (this.plain == null) {
            this.plain = new HashSet<>();
            for (final SyntaxToken token : this.document.syntax().root().descendantTokens()) {
                this.poll();
                if (token.kind().equals(XiniKind.BARE_VALUE.kind())) {
                    final Matcher matcher = WORD.matcher(token.text());
                    while (matcher.find()) {
                        this.poll();
                        this.plain.add(ScriptIdentifiers.normalize(matcher.group()));
                    }
                }
            }
        }
        return this.plain.contains(name);
    }

    /**
     * Adds to a warning about an unused variable the change that removes the variable, as its first one.
     *
     * @param diagnostic a diagnostic of the check
     * @return the diagnostic, with the change when it is such a warning and nothing else needs the variable
     */
    @NotNull
    private Diagnostic removable(@NotNull final Diagnostic diagnostic) {
        final Span span = diagnostic.anchorSpan();
        if (!"XINI2801".equals(String.valueOf(diagnostic.code())) || span == null
                || !diagnostic.tags().contains(DiagnosticTag.UNNECESSARY)
                || !span.unit().equals(this.document.unit().id()) || this.unreadable
                || this.isMeant(ScriptIdentifiers.normalize(this.document.unit().text().asString()
                        .substring(span.start(), span.end())), List.of(span))) {
            return diagnostic;
        }
        if (this.variables == null) {
            this.variables = new UnusedVariables(this.document.unit().text().asString(), this.scripts, this.lets,
                    this::poll);
        }
        final Suggestion removal = this.variables.removal(span);
        if (removal == null) {
            return diagnostic;
        }
        final List<Suggestion> suggestions = new ArrayList<>(List.of(removal));
        suggestions.addAll(diagnostic.suggestions());
        return diagnostic.withSuggestions(suggestions);
    }

    /**
     * Collects the checked bodies of a document.
     *
     * @param load a load with a document
     * @return the bodies of its items, methods, keys and section functions; empty when nothing was read
     */
    @NotNull
    static List<HirExpr> bodies(@NotNull final XiniEditorLoad load) {
        final XiniDocument document = load.own();
        if (document == null) {
            return List.of();
        }
        final UnusedNames names = new UnusedNames(load, document, List.of());
        if (names.evaluator.get(XiniScriptQueries.SCRIPT_SYNTAX, names.file).tree() != null) {
            names.blockBodies();
            names.sectionBodies(names.scripts);
        }
        return names.bodies;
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
            final String name = declaration.symbol().name().text();
            final Node node = this.declare(kind.phrase(), name, declaration.nameSpan(),
                    declaration.span(), declaration.isPublic() || this.isNamedBySibling(name));
            node.isItem = true;
            this.named.computeIfAbsent(node.name, _ -> new ArrayList<>()).add(node);
        }
        for (final ScriptItems.ImplBlock block : this.items.impls()) {
            final String owner = block.typeName().text();
            this.implsOf.computeIfAbsent(owner, _ -> new ArrayList<>()).add(block);
            for (final ScriptItems.Method method : block.methods()) {
                this.poll();
                // another file can get a value of a private type from a public function and call its methods
                final Node node = this.declare(method.hasSelf() ? "method" : "associated function",
                        method.name().text(), method.nameSpan(), method.span(),
                        exports || this.isNamedBySibling(method.name().text()));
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
                    quantity.nameSpan(), quantity.span(),
                    module && (quantity.isPublic() || this.isNamedBySibling(quantity.name())));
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
            final Node node = new Node("import", use.localName().text(), span, use.span());
            node.imported = true;
            node.used = node.name.startsWith("_");
            imports.add(node);
            this.named.computeIfAbsent(node.name, _ -> new ArrayList<>()).add(node);
            for (final ResourceId target : this.evaluator.get(XiniModelQueries.MODULE_TABLE, this.load.key())
                    .filesOf(use.module())) {
                final QuantityDeclaration quantity = this.evaluator.get(
                        XiniModelQueries.QUANTITY_TYPES, new FileKey(this.load.key(), target)).find(name);
                if (quantity != null) {
                    this.unitsOf(quantity, node);
                    break;
                }
            }
        }
        for (final ScriptItems.PreludeUse use : this.items.preludeUses()) {
            this.poll();
            final Span span = use.aliasSpan() == null ? use.nameSpan() : use.aliasSpan();
            final Node node = new Node("import", use.localName().text(), span, use.span());
            node.imported = true;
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
        final Node node = new Node(phrase, name, nameSpan, span);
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
            final ScriptItems.Declaration local = this.items.find(owner, XiniNamespace.TYPE);
            // the type may be declared by another file of the module
            final XiniSymbol.Item type = local != null ? local.symbol() : this.evaluator
                    .get(XiniScriptQueries.SCOPES, this.file.load()).implTarget(this.file.resource(), owner);
            if (type == null || type.kind() != ItemKind.STRUCT && type.kind() != ItemKind.ENUM) {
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
        this.lets.putAll(uses.lets());
        this.bodies.add(body);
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
        return entry != null && offset < entry.getValue().span.end() ? entry.getValue() : this.root;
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
     * @param removal the change that removes it, or {@code null} where nothing is offered
     */
    private void hint(@NotNull final String phrase, @NotNull final String name, @NotNull final Span span,
                      @Nullable final Suggestion removal) {
        for (final Span allowed : this.allowed) {
            if (allowed.contains(span)) {
                return;
            }
        }
        final Diagnostic.Builder hint = Diagnostic.builder(XiniLspCodes.UNUSED_NAME,
                        XiniLspCodes.UNUSED_NAME.message(Arg.text("what", phrase + " `" + name + "`")))
                .primary(span, null)
                .tag(DiagnosticTag.UNNECESSARY);
        if (removal != null) {
            final Diagnostic.Builder _ = hint.suggest(removal);
        }
        this.hints.add(hint.build());
    }

    /**
     * Reports whether another file of the file's module writes a name.
     *
     * <p>The files of one module see each other's items without {@code pub}, so an item that a sibling names may be
     * used there. Only the siblings that the load read count: a part read through the door of its module has them all,
     * a file read alone has none. A word is enough, as a comment or a string that holds it only keeps a hint away.
     *
     * @param name the name of an item
     * @return whether a sibling holds it as a word
     */
    private boolean isNamedBySibling(@NotNull final String name) {
        List<String> texts = this.siblings;
        if (texts == null) {
            texts = new ArrayList<>();
            for (final ResourceId sibling : ModuleDoors.siblings(this.load, this.file.resource())) {
                final XiniDocument other = this.load.graph().find(sibling);
                if (other != null) {
                    texts.add(other.text());
                }
            }
            this.siblings = texts;
        }
        for (final String text : texts) {
            this.poll();
            if (isWord(text, name)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a text holds a name as a whole word of a script.
     *
     * @param text the text
     * @param name the name
     * @return whether an occurrence has no letter, digit or underscore on either side
     */
    private static boolean isWord(@NotNull final String text, @NotNull final String name) {
        if (name.isEmpty()) {
            return false;
        }
        int at = text.indexOf(name);
        while (at >= 0) {
            final int end = at + name.length();
            if ((at == 0 || !isNamePart(text.charAt(at - 1)))
                    && (end == text.length() || !isNamePart(text.charAt(end)))) {
                return true;
            }
            at = text.indexOf(name, at + 1);
        }
        return false;
    }

    /**
     * Reports whether a character may stand inside a name.
     *
     * @param character the character
     * @return whether it is a letter, a digit or an underscore
     */
    private static boolean isNamePart(final char character) {
        return Character.isLetterOrDigit(character) || character == '_';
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
         * The span of the whole declaration.
         */
        @NotNull
        private final Span span;

        /**
         * The declarations that the text of this one uses.
         */
        @NotNull
        private final Set<Node> uses = new HashSet<>();

        /**
         * The declarations whose text uses this one.
         */
        @NotNull
        private final Set<Node> users = new HashSet<>();

        /**
         * Whether this is an item of a {@code script} block and neither a method nor a quantity type.
         */
        private boolean isItem;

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
         * Whether the declaration is known to be used.
         */
        private boolean used;

        /**
         * Creates a declaration without uses.
         *
         * @param phrase what is declared
         * @param name its normalized name
         * @param nameSpan the span of the name
         * @param span the span of the whole declaration
         */
        private Node(@NotNull final String phrase, @NotNull final String name, @NotNull final Span nameSpan,
                     @NotNull final Span span) {
            this.phrase = phrase;
            this.name = name;
            this.nameSpan = nameSpan;
            this.span = span;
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
