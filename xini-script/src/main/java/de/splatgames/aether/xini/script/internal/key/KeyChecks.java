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

package de.splatgames.aether.xini.script.internal.key;

import de.splatgames.aether.nodes.analysis.unify.Expectation;
import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.header.EffectiveScriptMode;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.secret.MessageMasking;
import de.splatgames.aether.xini.script.CheckedScript;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.check.BodyKind;
import de.splatgames.aether.xini.script.check.CaretRecorder;
import de.splatgames.aether.xini.script.check.CheckEnvironment;
import de.splatgames.aether.xini.script.check.CheckedBody;
import de.splatgames.aether.xini.script.check.ConfigurationFacts;
import de.splatgames.aether.xini.script.check.TypeChecker;
import de.splatgames.aether.xini.script.check.internal.CheckAccess;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.internal.item.CheckEnvironments;
import de.splatgames.aether.xini.script.internal.item.SectionItems;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.name.ReadSet;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.KeyFacts;
import de.splatgames.aether.xini.script.type.TypeRules;
import de.splatgames.aether.xini.script.type.TypeVerdict;
import de.splatgames.aether.xini.script.type.WriteFacts;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.entry.ModifierView;
import de.splatgames.aether.xini.syntax.view.item.CheckItemView;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import de.splatgames.aether.xini.syntax.view.item.ScriptBodyView;
import de.splatgames.aether.xini.syntax.view.script.body.FunctionBodyView;
import de.splatgames.aether.xini.syntax.view.script.body.StructuredBodyView;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import de.splatgames.aether.xini.syntax.view.value.ComputedValueView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Resolves the paths of the scripts in sections and checks their types.
 *
 * <p>The facts of every key that a body reads are demanded before the type checker starts, so the checker itself asks
 * no query.
 *
 * <h2>Thread safety</h2>
 * The class has no state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class KeyChecks {

    /**
     * Prevents construction of the static provider container.
     */
    private KeyChecks() {
        throw new AssertionError("no instances");
    }

    /**
     * Resolves the paths of one script and reports the bad ones.
     *
     * @param context active query context
     * @param definition the key that holds the script
     * @return the paths; empty for plain data and for a script that does not run
     */
    @NotNull
    public static ReadSet reads(@NotNull final QueryContext context, @NotNull final KeyDefinition definition) {
        final KeyScript script = context.get(KeyQueries.KEY_SCRIPT, definition);
        final LoadKey load = definition.file().load();
        if (script.node() == null) {
            return ReadSet.of(List.of(), List.of(), List.of());
        }
        final ScriptScopes scopes = context.get(XiniScriptQueries.SCOPES, load);
        if (scopes.fileScope(definition.file().resource()) == null) {
            return ReadSet.of(List.of(), List.of(), List.of());
        }
        return collect(context, definition, script, script.node(), context.diagnostics(), budget(context));
    }

    /**
     * Resolves the paths in the syntax of a script.
     *
     * @param context active query context
     * @param definition the key that holds the script
     * @param script the script
     * @param syntax its syntax, or that of an edited copy
     * @param diagnostics sink for the reports
     * @param budget limit of the walk
     * @return the paths
     * @since 0.2.0
     */
    @NotNull
    private static ReadSet collect(@NotNull final QueryContext context, @NotNull final KeyDefinition definition,
                                   @NotNull final KeyScript script, @NotNull final SyntaxNode syntax,
                                   @NotNull final Diagnostics diagnostics, @NotNull final Budget budget) {
        final LoadKey load = definition.file().load();
        return new ReadCollector(definition.file().resource(), script.section(), false, false,
                context.get(KeyQueries.KEY_TABLE, load), context.get(XiniScriptQueries.SCOPES, load), diagnostics,
                budget, CheckEnvironments.minor(context, definition.file()),
                MessageMasking.masks(context, load))
                .collect(syntax, script.kind() == KeyTable.Kind.MUT_FUNCTION, definition.path());
    }

    /**
     * Checks an edited copy of one script for what is known at a caret.
     *
     * @param context active query context
     * @param file the file
     * @param start offset at which the script starts in the file
     * @param copy the script in the edited copy
     * @param before the expression before the dot at the caret, or {@code null}
     * @param recorder collector of the answer
     * @param diagnostics sink for the reports of the copy
     * @param budget limit of the check
     * @return whether the copy was checked; not if no script that runs starts there
     * @throws de.splatgames.aether.nodes.control.BudgetExceededException if the budget is exhausted
     * @since 0.2.0
     */
    public static boolean caret(@NotNull final QueryContext context, @NotNull final FileKey file, final int start,
                                @NotNull final SyntaxNode copy, @Nullable final SyntaxNode before,
                                @NotNull final CaretRecorder recorder,
                                @NotNull final Diagnostics diagnostics, @NotNull final Budget budget) {
        final KeyDefinition definition = definitionAt(context, file, start);
        final KeyScript script = definition == null ? null : context.get(KeyQueries.KEY_SCRIPT, definition);
        if (script == null || script.node() == null || script.node().range().start() != start
                || context.get(XiniScriptQueries.SCOPES, file.load()).fileScope(file.resource()) == null) {
            return false;
        }
        if (before != null) {
            recorder.before(collect(context, definition, script, before, diagnostics, budget).at(before.span()));
        }
        final ReadSet reads = collect(context, definition, script, copy, diagnostics, budget);
        final Facts facts = facts(context, file.load(), reads);
        return script(definition, script.kind(), copy, context.get(KeyQueries.KEY_OUTLINE, definition),
                CheckAccess.withCaret(CheckEnvironments.forFile(context, file.load(), file.resource(), diagnostics,
                        budget).withConfiguration(facts), recorder), facts, diagnostics) != null;
    }

    /**
     * Finds the key whose script starts at an offset.
     *
     * @param context active query context
     * @param file the file
     * @param start start of the script
     * @return the key, or {@code null}
     * @since 0.2.0
     */
    @Nullable
    private static KeyDefinition definitionAt(@NotNull final QueryContext context, @NotNull final FileKey file,
                                              final int start) {
        for (final SectionItems.Item item : context.get(KeyQueries.SECTION_ITEMS, file).items()) {
            if (item.start() == start) {
                return new KeyDefinition(file, item.path());
            }
        }
        for (final Declaration declaration : context.get(XiniModelQueries.FILE_ENTRIES, file).declarations()) {
            if (declaration.valueSpan() != null && declaration.valueSpan().start() == start) {
                return new KeyDefinition(file, declaration.path());
            }
        }
        return null;
    }

    /**
     * Checks the computed value, the function or the check of one key.
     *
     * @param context active query context
     * @param definition the key
     * @return the typed script; a body that is an error node if the definition has no script that runs
     */
    @NotNull
    public static CheckedScript check(@NotNull final QueryContext context, @NotNull final KeyDefinition definition) {
        final LoadKey load = definition.file().load();
        final ResourceId file = definition.file().resource();
        final KeyScript script = context.get(KeyQueries.KEY_SCRIPT, definition);
        final ReadSet reads = context.get(XiniScriptQueries.KEY_READS, definition);
        final Facts facts = facts(context, load, reads);
        final KeyFacts own = context.get(KeyQueries.KEY_OUTLINE, definition);
        if (script.node() != null && context.get(XiniScriptQueries.SCOPES, load).fileScope(file) != null) {
            final CheckEnvironment open = CheckEnvironments.forFile(context, load, file, context.diagnostics(),
                    budget(context)).withConfiguration(facts);
            final CheckEnvironment environment = own.secret() && MessageMasking.masks(context, load)
                    ? open.masked() : open;
            redundantFinal(context, definition, script);
            final CheckedScript checked = script(definition, script.kind(), script.node(), own, environment, facts,
                    context.diagnostics());
            if (checked != null) {
                return checked;
            }
        }
        final Span span = script.node() == null ? start(context, definition) : script.node().span();
        return new CheckedScript(definition, own.type(), new CheckedBody(new HirExpr.Block(List.of(),
                new HirExpr.Error(span), CheckType.ERROR, span), List.of()), reads, facts.known());
    }

    /**
     * Checks a script by its kind.
     *
     * @param definition the key
     * @param kind kind of the script
     * @param node its syntax
     * @param own facts of the key
     * @param environment surroundings of the body
     * @param facts facts of the keys that the body reads
     * @param diagnostics sink for a type that no key can hold
     * @return the typed script, or {@code null} without a body or for plain data
     * @since 0.2.0
     */
    @Nullable
    private static CheckedScript script(@NotNull final KeyDefinition definition, @NotNull final KeyTable.Kind kind,
                                        @NotNull final SyntaxNode node, @NotNull final KeyFacts own,
                                        @NotNull final CheckEnvironment environment, @NotNull final Facts facts,
                                        @NotNull final Diagnostics diagnostics) {
        return switch (kind) {
            case COMPUTED -> computed(definition, new ComputedValueView(node).body(), own, environment, facts,
                    diagnostics);
            case FUNCTION, MUT_FUNCTION -> function(definition, node, own, environment, facts);
            case CHECK -> condition(definition, new CheckItemView(node).body(), environment, facts);
            case DATA -> null;
        };
    }

    /**
     * Returns what a report about the result of a computed value marks: the last expression, or the whole body
     * without one. Of what goes over several lines, only the first token is marked, which opens the computed value
     * without a last expression.
     *
     * @param source the syntax between the braces
     * @param body the structure of it
     * @return the span to mark
     * @since 0.2.0
     */
    @NotNull
    private static Span resultMark(@NotNull final ScriptBodyView source, @NotNull final StructuredBodyView body) {
        final ExprView tail = body.tail();
        final SyntaxNode marked = tail == null ? source.syntax() : tail.syntax();
        if (!TypeChecker.spansLines(marked)) {
            return marked.span();
        }
        final SyntaxNode start = tail == null ? Objects.requireNonNull(marked.parent(), "parent") : marked;
        return CheckAccess.firstLine(Objects.requireNonNull(start.firstToken(), "firstToken"));
    }

    /**
     * Checks the body of a computed value and decides its type.
     *
     * <p>The value has to fit into a key, whether its type is written or found.
     *
     * @param definition the key
     * @param source the syntax between the braces, or {@code null}
     * @param own facts of the key; the error type if none is declared
     * @param environment surroundings of the body
     * @param facts facts of the keys that the body reads
     * @param diagnostics sink for a type that no key can hold
     * @return the typed script, or {@code null} without a body
     */
    @Nullable
    private static CheckedScript computed(@NotNull final KeyDefinition definition,
                                          @Nullable final ScriptBodyView source, @NotNull final KeyFacts own,
                                          @NotNull final CheckEnvironment environment, @NotNull final Facts facts,
                                          @NotNull final Diagnostics diagnostics) {
        final StructuredBodyView body = source == null ? null : StructuredBodyView.find(source);
        if (body == null) {
            return null;
        }
        final CheckType declared = own.type();
        final CheckedBody checked = TypeChecker.create(environment).checkBody(BodyKind.VALUE, body.statements(),
                body.tail(), source.syntax().span(),
                declared.hasError() ? Expectation.infer() : Expectation.check(declared));
        if (own.declared() && declared.hasError()) {
            // the model reported an annotation that is not a type, so the result is not compared with anything
            return new CheckedScript(definition, declared, checked, facts.reads(), facts.known());
        }
        final CheckType type = own.declared() ? declared : checked.type();
        final TypeVerdict verdict = TypeRules.keyStorable(type, environment.types());
        if (verdict.isReportable()) {
            diagnostics.emit(Diagnostic.builder(XiniScriptCodes.TYPE_NOT_KEY_STORABLE,
                            XiniScriptCodes.TYPE_NOT_KEY_STORABLE.message(Arg.type("type", type.toString()),
                                    Arg.text("position", "a key")))
                    .primary(resultMark(source, body), null)
                    .build());
        }
        return new CheckedScript(definition, own.declared() || verdict.isAccepted() ? type : CheckType.ERROR, checked,
                facts.reads(), facts.known());
    }

    /**
     * Checks the body of a function in a section.
     *
     * @param definition the function
     * @param node its syntax
     * @param own facts of the function, whose type is its signature
     * @param environment surroundings of the body
     * @param facts facts of the keys that the body reads
     * @return the typed script, or {@code null} without a body or a signature
     */
    @Nullable
    private static CheckedScript function(@NotNull final KeyDefinition definition, @NotNull final SyntaxNode node,
                                          @NotNull final KeyFacts own, @NotNull final CheckEnvironment environment,
                                          @NotNull final Facts facts) {
        final FunctionBodyView body = FunctionBodyView.find(new FunctionItemView(node));
        // only a copy with a caret in its parameter list can have another number of parameters than its type
        if (body == null || own.type().form() != CheckType.Form.FUNCTION || own.type().arguments().size()
                != (body.parameters() == null ? 0 : body.parameters().parameters().size()) + 1) {
            return null;
        }
        return new CheckedScript(definition, own.type(),
                TypeChecker.create(environment).checkKeyFunction(body, own.type(),
                        own.form() == KeyFacts.Form.MUT_FUNCTION), facts.reads(), facts.known());
    }

    /**
     * Checks the body of a check, whose type is the kind of verdict that it gives.
     *
     * @param definition the check
     * @param source the syntax between the braces, or {@code null}
     * @param environment surroundings of the body
     * @param facts facts of the keys that the body reads
     * @return the typed script, or {@code null} without a body
     */
    @Nullable
    private static CheckedScript condition(@NotNull final KeyDefinition definition,
                                           @Nullable final ScriptBodyView source,
                                           @NotNull final CheckEnvironment environment, @NotNull final Facts facts) {
        final StructuredBodyView body = source == null ? null : StructuredBodyView.find(source);
        if (body == null) {
            return null;
        }
        final CheckedBody checked = TypeChecker.create(environment).checkBody(BodyKind.CHECK, body.statements(),
                body.tail(), source.syntax().span(), Expectation.infer());
        return new CheckedScript(definition, checked.type(), checked, facts.reads(), facts.known());
    }

    /**
     * Warns about {@code final} written on a computed value or a section function, which cannot be replaced anyway.
     *
     * <p>Only the word on the definition itself counts; one that a section header passes on is not reported here. The
     * word is offered for removal only where the definition is not {@code open} without it, because a file that
     * includes this one could replace it then.
     *
     * @param context active query context
     * @param definition the definition
     * @param script the script of the definition
     */
    private static void redundantFinal(@NotNull final QueryContext context, @NotNull final KeyDefinition definition,
                                       @NotNull final KeyScript script) {
        final SyntaxNode node = Objects.requireNonNull(script.node(), "node");
        final List<ModifierView> modifiers = switch (script.kind()) {
            case FUNCTION, MUT_FUNCTION -> new FunctionItemView(node).modifiers();
            case COMPUTED -> entryModifiers(node);
            case CHECK, DATA -> List.of();
        };
        for (final ModifierView modifier : modifiers) {
            if (modifier.keyword() == XiniKind.FINAL) {
                final SyntaxToken word = modifier.nameToken();
                final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.REDUNDANT_FINAL,
                                XiniScriptCodes.REDUNDANT_FINAL.message())
                        .primary(word == null ? modifier.syntax().span() : word.span(), null)
                        .help("remove `final`")
                        .tag(DiagnosticTag.UNNECESSARY);
                final TextEdit edit = word == null || opens(context, definition, script.kind(), modifiers) ? null
                        : TextFixes.without(word);
                if (edit != null) {
                    final Diagnostic.Builder _ = builder.suggest(TextFixes.likely("Remove `final`", edit));
                }
                context.diagnostics().emit(builder.build());
                return;
            }
        }
    }

    /**
     * Reports whether a definition is {@code open} as soon as the word {@code final} is gone.
     *
     * @param context active query context
     * @param definition the definition
     * @param kind its kind; a function takes no word from its section
     * @param modifiers the modifiers written on it
     * @return {@code true} if it or a section around it is {@code open}
     * @since 0.2.0
     */
    private static boolean opens(@NotNull final QueryContext context, @NotNull final KeyDefinition definition,
                                 @NotNull final KeyTable.Kind kind, @NotNull final List<ModifierView> modifiers) {
        if (modifiers.stream().anyMatch(modifier -> modifier.keyword() == XiniKind.OPEN)) {
            return true;
        }
        if (kind != KeyTable.Kind.COMPUTED) {
            return false;
        }
        final List<String> path = definition.path().segments();
        for (final SectionDeclaration section : context.get(XiniModelQueries.FILE_ENTRIES, definition.file())
                .sections()) {
            context.checkCancelled();
            final List<String> around = section.path().segments();
            if (section.modifiers().contains(XiniModifier.OPEN) && around.size() < path.size()
                    && path.subList(0, around.size()).equals(around)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Finds the modifiers written on the entry that holds a computed value.
     *
     * @param value the computed value
     * @return the modifiers; none when the value stands in no entry
     */
    @NotNull
    private static List<ModifierView> entryModifiers(@NotNull final SyntaxNode value) {
        for (final SyntaxNode outer : value.ancestors()) {
            final XiniKind kind = XiniKind.of(outer.kind());
            if (kind == XiniKind.ENTRY) {
                return new EntryView(outer).modifiers();
            }
            if (kind == XiniKind.SECTION) {
                break;
            }
        }
        return List.of();
    }

    /**
     * Demands the facts of every key that a body reads or assigns.
     *
     * @param context active query context
     * @param load the load
     * @param reads the paths of the body
     * @return the facts, complete for {@code reads}
     */
    @NotNull
    public static Facts facts(@NotNull final QueryContext context, @NotNull final LoadKey load,
                       @NotNull final ReadSet reads) {
        final Map<ConfigurationTarget.Key, KeyFacts> facts = new HashMap<>();
        final Map<ConfigurationTarget.Key, EffectiveScriptMode.Reason> refusals = new HashMap<>();
        final Map<ConfigurationTarget.Key, WriteFacts> writable = new HashMap<>();
        final Map<ResourceId, String> modules = new HashMap<>();
        final List<ConfigurationTarget> targets = new ArrayList<>(reads.sites().size() + reads.writes().size());
        reads.sites().forEach(site -> targets.add(site.target()));
        reads.writes().forEach(site -> targets.add(site.target()));
        for (int index = 0; index < targets.size(); index++) {
            if (!(targets.get(index) instanceof final ConfigurationTarget.Key key)) {
                continue;
            }
            context.checkCancelled();
            KeyFacts known = facts.get(key);
            if (known == null) {
                known = key.definingFile() == null
                        ? context.get(XiniScriptQueries.KEY_TYPE, new KeyRef(load, key.path()))
                        : context.get(XiniScriptQueries.KEY_FACTS,
                                new KeyDefinition(new FileKey(load, key.definingFile()), key.path()));
                facts.put(key, known);
                if (!known.runs()) {
                    refusals.put(key, context.get(XiniModelQueries.SCRIPT_MODE, new FileKey(load, known.file()))
                            .reason());
                }
            }
            if (index >= reads.sites().size() && !writable.containsKey(key)) {
                final WriteFacts marks = writeFacts(context, load, key, known);
                writable.put(key, marks);
                if (marks.finalIn() != null && !modules.containsKey(marks.finalIn())) {
                    final ModuleName named = context.get(XiniModelQueries.HEADER,
                            new FileKey(load, marks.finalIn())).moduleName();
                    modules.put(marks.finalIn(), named == null ? "" : named.text());
                }
            }
        }
        return new Facts(reads, facts, refusals, writable, modules);
    }

    /**
     * Demands the marks that restrict the writers of a key.
     *
     * <p>They are a question of their own, so a changed value that keeps its type checks no writer again.
     *
     * @param context active query context
     * @param load the load
     * @param key the assigned key
     * @param known facts of the definition that the key selects
     * @return the marks
     */
    @NotNull
    private static WriteFacts writeFacts(@NotNull final QueryContext context, @NotNull final LoadKey load,
                                         @NotNull final ConfigurationTarget.Key key, @NotNull final KeyFacts known) {
        return context.get(KeyQueries.WRITE_FACTS, new KeyDefinition(new FileKey(load, known.file()), key.path()));
    }

    /**
     * Returns a span in the file of a definition without a script.
     *
     * @param context active query context
     * @param definition the definition
     * @return an empty span at the start of the file
     */
    @NotNull
    private static Span start(@NotNull final QueryContext context, @NotNull final KeyDefinition definition) {
        return Span.empty(context.get(XiniScriptQueries.SCRIPT_SYNTAX, definition.file()).document().unit().id(), 0);
    }

    /**
     * Creates the budget of one walk or check.
     *
     * @param context active query context
     * @return a budget that only polls cancellation
     */
    @NotNull
    public static Budget budget(@NotNull final QueryContext context) {
        return Budget.builder().cancellation(context.cancellation()).build();
    }

    /**
     * Answers the type checker from facts that were demanded before.
     *
     * @param reads resolved paths
     * @param known facts by key
     * @param refusals reasons of the keys whose scripts do not run
     * @param writable marks of the assigned keys
     * @param modules the {@code #module} name of each file that makes an assigned key {@code final}, empty for none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Facts(@NotNull ReadSet reads, @NotNull Map<ConfigurationTarget.Key, KeyFacts> known,
                 @NotNull Map<ConfigurationTarget.Key, EffectiveScriptMode.Reason> refusals,
                 @NotNull Map<ConfigurationTarget.Key, WriteFacts> writable,
                 @NotNull Map<ResourceId, String> modules)
            implements ConfigurationFacts {

        /**
         * Looks up the name of a file.
         *
         * @param file the file
         * @return its {@code #module} name, or {@code null}
         * @throws NullPointerException if {@code file} is {@code null}
         */
        @Nullable
        @Override
        public String moduleOf(@NotNull final ResourceId file) {
            final String named = this.modules.get(Objects.requireNonNull(file, "file"));
            return named == null || named.isEmpty() ? null : named;
        }

        /**
         * Looks up a key.
         *
         * @param target the key
         * @return its facts, or {@code null}
         * @throws NullPointerException if {@code target} is {@code null}
         */
        @Nullable
        @Override
        public KeyFacts facts(@NotNull final ConfigurationTarget.Key target) {
            return this.known.get(Objects.requireNonNull(target, "target"));
        }

        /**
         * Looks up why a script does not run.
         *
         * @param target the key
         * @return the reason, or {@code null}
         * @throws NullPointerException if {@code target} is {@code null}
         */
        @Nullable
        @Override
        public EffectiveScriptMode.Reason refusal(@NotNull final ConfigurationTarget.Key target) {
            return this.refusals.get(Objects.requireNonNull(target, "target"));
        }

        /**
         * Looks up who may write a key.
         *
         * @param target the key
         * @return the marks, or {@code null}
         * @throws NullPointerException if {@code target} is {@code null}
         */
        @Nullable
        @Override
        public WriteFacts writeFacts(@NotNull final ConfigurationTarget.Key target) {
            return this.writable.get(Objects.requireNonNull(target, "target"));
        }
    }
}
