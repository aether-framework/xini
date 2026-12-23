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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.hints.InlayHint;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ParamView;
import de.splatgames.aether.xini.syntax.view.script.expression.CallExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.FieldExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.LiteralExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.MethodCallExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.NameExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ParenExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.PrefixExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.TemplateExprView;
import de.splatgames.aether.xini.syntax.view.script.pattern.BindingPatternView;
import de.splatgames.aether.xini.syntax.view.script.statement.LetStmtView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Finds what an editor shows between the characters of a file: the names of parameters in front of arguments, the types
 * of {@code let} variables and the base units of literals.
 *
 * <p>A hint stands only where it tells something new. An argument that carries the name of its parameter has none, and
 * neither has a variable whose type is written or can be seen in its value. Only functions of the user show names, and
 * only those with two or more parameters beside {@code self}. A call or a {@code let} with a syntax error in it shows
 * nothing, because the arguments of a call that is not closed can belong to something else. A call shows no names
 * either when it has too few or too many arguments, or when its function is declared more than once: it is an error
 * already, and the names could be the wrong ones.
 *
 * <p>Whether a file asks to run its scripts makes no difference, because the editor never runs any.
 *
 * <h2>Cost</h2>
 * Only the scripts and values that touch the asked part are checked. Whether a place has a hint never depends on the
 * part, because each of them is read as a whole. A file that does not ask to run its scripts needs a load of its own
 * for them, which is opened only when the file has a script.
 *
 * <h2>Thread safety</h2>
 * One instance serves one request.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class InlayHints {

    /**
     * Steps between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Separates the words of a name: every character but letters and digits, and the start of a capital letter behind
     * a small one.
     */
    @NotNull
    private static final Pattern WORDS = Pattern.compile("[^\\p{L}\\p{N}]+|(?<=[\\p{Ll}\\p{N}])(?=\\p{Lu})");

    /**
     * Matches in every file with a script, and in some without: each script starts with one of these.
     */
    @NotNull
    private static final Pattern SCRIPT = Pattern.compile("\\$\\{|\\b(?:script|fn|check)\\b");

    /**
     * The load of the request.
     */
    @NotNull
    private final NavigationLoad load;

    /**
     * What the client wants to see.
     */
    @NotNull
    private final HintSettings settings;

    /**
     * The asked part of the file.
     */
    @NotNull
    private final SitePlace place;

    /**
     * What the names in the scripts mean, by the start of the name.
     */
    @NotNull
    private final Map<Integer, Site> names = new HashMap<>();

    /**
     * The parameters of the functions in sections that were looked up.
     */
    @NotNull
    private final Map<ConfigurationTarget.Key, List<String>> sectionFunctions = new HashMap<>();

    /**
     * The hints found so far.
     */
    @NotNull
    private final List<InlayHint> found = new ArrayList<>();

    /**
     * Steps since the start of the request.
     */
    private int steps;

    /**
     * Creates the search for one request.
     *
     * @param load the load of the request
     * @param settings what the client wants to see
     * @param range the asked part
     */
    private InlayHints(@NotNull final NavigationLoad load, @NotNull final HintSettings settings,
                       @NotNull final TextRange range) {
        this.load = load;
        this.settings = settings;
        this.place = new SitePlace(range.start(), range.end());
    }

    /**
     * Finds the hints of a part of a file.
     *
     * @param context the context of the request
     * @param range the asked part
     * @return the hints that touch the part, and possibly some around it, in no particular order
     * @throws NullPointerException if an argument is {@code null}
     * @throws CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    public static List<InlayHint> of(@NotNull final FeatureContext context, @NotNull final TextRange range) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(range, "range");
        final HintSettings settings = HintSettings.from(context.settings());
        if (settings.isOff() || LibraryDocuments.isLibraryDocument(context)) {
            return List.of();
        }
        final boolean hasScripts = SCRIPT.matcher(context.text().asString()).find();
        if (!hasScripts && !settings.units()) {
            return List.of();
        }
        try (NavigationLoad load = hasScripts ? NavigationLoad.openForHelp(context) : NavigationLoad.open(context)) {
            return load == null ? List.of() : new InlayHints(load, settings, range).find();
        } catch (final QueryFailedException failed) {
            if (failed.getCause() instanceof final CancelledException cancelled) {
                throw cancelled;
            }
            context.cancellation().checkCancelled();
            return List.of();
        }
    }

    /**
     * Finds the hints.
     *
     * @return the hints
     */
    @NotNull
    @Unmodifiable
    private List<InlayHint> find() {
        final XiniDocument document = this.load.load().graph().find(this.load.document());
        if (document == null) {
            return List.of();
        }
        final FileKey file = new FileKey(this.load.load().key(), this.load.document());
        final List<Site.UnitName> units = new ArrayList<>();
        for (final Site site : ScriptSites.of(this.load.load(), this.load.document(), document,
                this.load.load().evaluator().get(XiniModelQueries.FILE_ENTRIES, file), new ArrayList<>(),
                this.place)) {
            this.poll();
            if (site instanceof final Site.UnitName unit) {
                units.add(unit);
            } else if (!(site instanceof Site.CallName)) {
                // a call name says only that something is called, and stands where the site of the callee stands
                this.names.put(site.nameSpan().start(), site);
            }
        }
        if (this.settings.units()) {
            for (final Site site : QuantitySites.of(this.load.load(), this.load.document(), document,
                    this.load.load().evaluator().get(XiniModelQueries.FILE_ENTRIES, file), this.place)) {
                this.poll();
                if (site instanceof final Site.UnitName unit) {
                    units.add(unit);
                }
            }
            this.units(units);
        }
        final SyntaxTree tree = this.names.isEmpty() ? null
                : this.load.load().evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, file).tree();
        if (tree != null) {
            for (final SyntaxNode node : this.place.nodes(tree.root())) {
                this.poll();
                if (node.kind().equals(XiniKind.LET_STMT.kind())) {
                    this.type(new LetStmtView(node));
                } else if (node.kind().equals(XiniKind.CALL_EXPR.kind())) {
                    final CallExprView call = new CallExprView(node);
                    this.arguments(call, call.arguments());
                } else if (node.kind().equals(XiniKind.METHOD_CALL_EXPR.kind())) {
                    final MethodCallExprView call = new MethodCallExprView(node);
                    this.arguments(call, call.arguments());
                }
            }
        }
        return List.copyOf(this.found);
    }

    /**
     * Adds the type of a variable that a {@code let} declares.
     *
     * @param let the statement
     */
    private void type(@NotNull final LetStmtView let) {
        final ExprView value = let.value();
        if (!this.settings.types() || let.type() != null || value == null
                || !(let.pattern() instanceof final BindingPatternView binding) || let.syntax().containsError()) {
            return;
        }
        final SyntaxToken name = binding.syntax().firstToken();
        if (name != null && this.names.get(name.range().start()) instanceof final Site.LocalName local
                && local.type() != null && !PlainValues.show(value, local.type(), this.load.cancellation())) {
            this.add(name.span(), false, InlayHint.type(0, ": " + local.type()));
        }
    }

    /**
     * Adds the names of the parameters in front of the arguments of a call.
     *
     * @param call the call
     * @param arguments its arguments
     */
    private void arguments(@NotNull final ExprView call, @NotNull final List<ExprView> arguments) {
        if (this.settings.parameters() == HintSettings.Parameters.OFF || arguments.isEmpty()
                || !call.isWellFormed()) {
            return;
        }
        final SyntaxToken callee = lastName(call);
        final List<String> parameters = callee == null ? List.of() : this.parameters(callee,
                call instanceof MethodCallExprView);
        if (parameters.size() < 2 || arguments.size() != parameters.size()) {
            return;
        }
        for (int index = 0; index < arguments.size(); index++) {
            final ExprView argument = arguments.get(index);
            final String name = parameters.get(index);
            if (this.settings.parameters() == HintSettings.Parameters.ALL ? !carries(argument, name)
                    : isLiteral(argument)) {
                this.add(argument.syntax().span(), true, InlayHint.parameter(0, name + ":"));
            }
        }
    }

    /**
     * Returns the names of the parameters that the arguments of a call fill.
     *
     * @param callee the name of the called function
     * @param method whether the call is written behind a dot
     * @return the names, empty when the callee is no function of the user or its declaration is not known
     */
    @NotNull
    private List<String> parameters(@NotNull final SyntaxToken callee, final boolean method) {
        final TypeTable types = this.load.load().evaluator().get(XiniScriptQueries.TYPE_TABLE,
                this.load.load().key());
        return switch (this.names.get(callee.range().start())) {
            case final Site.ItemUse use -> this.isDeclaredTwice(use.item()) ? List.of()
                    : names(types.signature(use.item()), false);
            case final Site.MethodName use -> {
                final TypeTable.MethodType type = types.method(use.owner(), use.name());
                yield type == null || this.isDeclaredTwice(use.owner(), type.name()) ? List.of()
                        : names(type.signature(), type.hasSelf() && method);
            }
            case final Site.KeyRead read -> this.sectionFunctions.computeIfAbsent(read.target(), this::sectionFunction);
            case null, default -> List.of();
        };
    }

    /**
     * Reports whether the file of an item declares its name more than once.
     *
     * @param item the item
     * @return whether another value of the file has the name
     */
    private boolean isDeclaredTwice(@NotNull final XiniSymbol.Item item) {
        return this.items(item).declarations().stream().map(ScriptItems.Declaration::symbol)
                .filter(other -> other.name().equals(item.name())
                        && other.kind().namespace() == item.kind().namespace()).limit(2).count() > 1;
    }

    /**
     * Reports whether a type has more than one method of a name.
     *
     * @param owner the type
     * @param method the normalized name of the method
     * @return whether the implementation blocks of the type declare the name more than once
     */
    private boolean isDeclaredTwice(@NotNull final XiniSymbol.Item owner, @NotNull final String method) {
        return this.items(owner).impls().stream().filter(block -> block.typeName().equals(owner.name()))
                .flatMap(block -> block.methods().stream())
                .filter(other -> other.name().text().equals(method)).limit(2).count() > 1;
    }

    /**
     * Returns the declarations of the file that declares an item.
     *
     * @param item the item
     * @return what the scripts of the file declare
     */
    @NotNull
    private ScriptItems items(@NotNull final XiniSymbol.Item item) {
        return this.load.load().evaluator().get(XiniScriptQueries.SCRIPT_ITEMS,
                new FileKey(this.load.load().key(), item.file()));
    }

    /**
     * Returns the names of the parameters of a declared function.
     *
     * @param signature the function, or {@code null}
     * @param receiver whether the first parameter stands in front of the dot
     * @return the names, empty without a function
     */
    @NotNull
    private static List<String> names(@Nullable final FunctionSignature signature, final boolean receiver) {
        return signature == null ? List.of() : signature.parameters().stream().skip(receiver ? 1 : 0)
                .map(FunctionSignature.Parameter::name).toList();
    }

    /**
     * Returns the names of the parameters of a function in a section.
     *
     * @param target the path of the function
     * @return the names, empty when not exactly one function is declared there or a parameter has no name
     */
    @NotNull
    private List<String> sectionFunction(@NotNull final ConfigurationTarget.Key target) {
        final FunctionItemView item = ItemTexts.onlySectionFunction(this.load.load(), target);
        final List<String> result = new ArrayList<>();
        for (final ParamView parameter : item == null ? List.<ParamView>of() : ItemTexts.parameters(item)) {
            final SyntaxToken name = parameter.nameToken();
            if (name == null) {
                return List.of();
            }
            result.add(name.text());
        }
        return result;
    }

    /**
     * Adds the amounts of literals in base units, each behind the last unit of its literal.
     *
     * @param units the unit names of the scripts and values that touch the asked part
     */
    private void units(@NotNull final List<Site.UnitName> units) {
        final Map<Integer, Site.UnitName> byAmount = new HashMap<>();
        for (final Site.UnitName unit : units) {
            if (unit.count() != null && unit.amount() != null) {
                byAmount.put(unit.amount().start(), unit);
            }
        }
        for (final Site.UnitName unit : byAmount.values()) {
            this.poll();
            final String base = HoverText.baseUnit(unit.declaration());
            // the amount of the next unit of the same literal starts right behind this unit
            if (base == null || byAmount.containsKey(unit.span().end())
                    || unit.unit().name().equals(base) && String.valueOf(unit.count()).equals(
                            this.load.text(unit.file(), unit.amount()))) {
                continue;
            }
            this.add(unit.span(), false, InlayHint.of(0, "= " + unit.count() + " " + base).withPaddingBefore());
        }
    }

    /**
     * Adds a hint at an end of a place.
     *
     * @param span the place in the file as the load read it
     * @param front whether the hint stands in front of the place
     * @param hint the hint, at any offset
     */
    private void add(@NotNull final Span span, final boolean front, @NotNull final InlayHint hint) {
        final TextRange range = this.load.ownRange(span);
        if (range != null) {
            this.found.add(hint.withOffset(front ? range.start() : range.end()));
        }
    }

    /**
     * Counts a step and polls the cancellation from time to time.
     *
     * @throws CancelledException if cancellation is observed
     */
    private void poll() {
        if (++this.steps % POLL_INTERVAL == 0) {
            this.load.cancellation().checkCancelled();
        }
    }

    /**
     * Reports whether an argument is a literal, also with a sign or in parentheses.
     *
     * @param argument the argument
     * @return whether it is a number, a text, a truth value or an amount with a unit
     */
    private static boolean isLiteral(@NotNull final ExprView argument) {
        final ExprView inner = unwrapped(argument);
        return inner instanceof LiteralExprView || inner instanceof TemplateExprView;
    }

    /**
     * Takes signs and parentheses off an expression.
     *
     * @param expression the expression
     * @return the first expression inside that is neither, or {@code null} when it is missing
     */
    @Nullable
    private static ExprView unwrapped(@NotNull final ExprView expression) {
        ExprView inner = expression;
        while (true) {
            if (inner instanceof final ParenExprView paren) {
                inner = paren.inner();
            } else if (inner instanceof final PrefixExprView prefix) {
                inner = prefix.operand();
            } else {
                return inner;
            }
        }
    }

    /**
     * Reports whether an argument says the name of its parameter, alone or as a part of its own name.
     *
     * @param argument the argument
     * @param parameter the name of the parameter
     * @return whether the words of the parameter stand in the name that the argument ends with
     */
    private static boolean carries(@NotNull final ExprView argument, @NotNull final String parameter) {
        final ExprView inner = unwrapped(argument);
        final SyntaxToken name = inner == null ? null : lastName(inner);
        return name != null && Collections.indexOfSubList(words(name.text()), words(parameter)) >= 0;
    }

    /**
     * Splits a name into its words.
     *
     * @param name the name, such as {@code max_count}, {@code max-count} or {@code maxCount}
     * @return the words in small letters
     */
    @NotNull
    private static List<String> words(@NotNull final String name) {
        return Arrays.stream(WORDS.split(name)).filter(word -> !word.isEmpty())
                .map(word -> word.toLowerCase(Locale.ROOT)).toList();
    }

    /**
     * Returns the name that a read or a call ends with.
     *
     * @param expression the expression
     * @return the name, or {@code null} for every other expression
     */
    @Nullable
    private static SyntaxToken lastName(@NotNull final ExprView expression) {
        return switch (expression) {
            case final NameExprView name -> name.names().isEmpty() ? null : name.names().getLast();
            case final FieldExprView field -> field.nameToken();
            case final MethodCallExprView call -> call.nameToken();
            case final CallExprView call -> call.callee() instanceof final NameExprView name
                    && !name.names().isEmpty() ? name.names().getLast() : null;
            default -> null;
        };
    }
}
