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

package de.splatgames.aether.xini.script.internal.item;

import de.splatgames.aether.nodes.analysis.unify.Expectation;
import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.secret.MessageMasking;
import de.splatgames.aether.xini.script.ItemRef;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.check.BodyKind;
import de.splatgames.aether.xini.script.check.CaretRecorder;
import de.splatgames.aether.xini.script.check.CheckEnvironment;
import de.splatgames.aether.xini.script.check.CheckedBody;
import de.splatgames.aether.xini.script.check.TypeChecker;
import de.splatgames.aether.xini.script.hir.HirFunction;
import de.splatgames.aether.xini.script.hir.HirMethod;
import de.splatgames.aether.xini.script.internal.key.KeyChecks;
import de.splatgames.aether.xini.script.internal.key.KeyQueries;
import de.splatgames.aether.xini.script.internal.key.ReadCollector;
import de.splatgames.aether.xini.script.internal.syntax.ScriptNodes;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ReadSet;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.syntax.view.script.declaration.ConstDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.FnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ScriptItemView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Checks the bodies of functions, methods and constants in {@code script} blocks.
 *
 * <p>Such a body belongs to no section. It reads keys by {@code root} and by the name of a module; a constant reads
 * none.
 *
 * <h2>Thread safety</h2>
 * The class has no state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ItemChecks {

    /**
     * Prevents construction of the static provider container.
     */
    private ItemChecks() {
        throw new AssertionError("no instances");
    }

    /**
     * Resolves the paths of one item and reports the bad ones.
     *
     * @param context active query context
     * @param key the item
     * @return the paths; empty for a constant
     * @throws IllegalArgumentException if the file declares no accepted function, method or constant of that name
     */
    @NotNull
    public static ReadSet reads(@NotNull final QueryContext context, @NotNull final ItemRef key) {
        final Found found = find(context, key, "item");
        return collect(context, key.file(), found, found.view().syntax(), context.diagnostics(),
                KeyChecks.budget(context));
    }

    /**
     * Checks an edited copy of one item for what is known at a caret.
     *
     * @param context active query context
     * @param key the item
     * @param start offset at which the item starts in the file
     * @param copy the item in the edited copy
     * @param before the expression before the dot at the caret, or {@code null}
     * @param recorder collector of the answer
     * @param diagnostics sink for the reports of the copy
     * @param budget limit of the check
     * @return whether the copy was checked; not if another declaration is the accepted one of that name
     * @throws de.splatgames.aether.nodes.control.BudgetExceededException if the budget is exhausted
     * @since 0.2.0
     */
    static boolean caret(@NotNull final QueryContext context, @NotNull final ItemRef key, final int start,
                         @NotNull final SyntaxNode copy, @Nullable final SyntaxNode before,
                         @NotNull final CaretRecorder recorder,
                         @NotNull final Diagnostics diagnostics, @NotNull final Budget budget) {
        final Found found = accepted(context, key);
        if (found == null || found.view().syntax().range().start() != start) {
            return false;
        }
        if (before != null) {
            recorder.before(collect(context, key.file(), found, before, diagnostics, budget).at(before.span()));
        }
        final ReadSet reads = collect(context, key.file(), found, copy, diagnostics, budget);
        final CheckEnvironment environment = environment(context, key.file(), reads, diagnostics, budget)
                .withCaret(recorder);
        if (found.symbol().kind() == ItemKind.CONST) {
            constant(environment, found.symbol(), new ConstDeclView(copy));
        } else if (key.owner() == null) {
            TypeChecker.create(environment).checkFirstFunction(found.symbol(), new FnDeclView(copy));
        } else {
            TypeChecker.create(environment).checkFirstMethod(found.symbol(), new FnDeclView(copy));
        }
        return true;
    }

    /**
     * Resolves the paths in the syntax of an item.
     *
     * @param context active query context
     * @param file file of the item
     * @param found the item
     * @param syntax its syntax, or that of an edited copy
     * @param diagnostics sink for the reports
     * @param budget limit of the walk
     * @return the paths; empty for a constant
     */
    @NotNull
    private static ReadSet collect(@NotNull final QueryContext context, @NotNull final FileKey file,
                                   @NotNull final Found found, @NotNull final SyntaxNode syntax,
                                   @NotNull final Diagnostics diagnostics, @NotNull final Budget budget) {
        return new ReadCollector(file.resource(), null, found.receiver(), found.symbol().kind() == ItemKind.CONST,
                context.get(KeyQueries.KEY_TABLE, file.load()), context.get(XiniScriptQueries.SCOPES, file.load()),
                diagnostics, budget, CheckEnvironments.minor(context, file),
                MessageMasking.masks(context, file.load())).collect(syntax);
    }

    /**
     * Checks one function.
     *
     * @param context active query context
     * @param key function key
     * @return the checked function, with error nodes where the body is ill-typed
     * @throws IllegalArgumentException if the file declares no accepted function of that name
     */
    @NotNull
    public static HirFunction function(@NotNull final QueryContext context, @NotNull final ItemRef key) {
        final Found found = find(context, key, "function");
        if (key.owner() != null || !(found.view() instanceof final FnDeclView view)) {
            throw missing(key, "function");
        }
        return TypeChecker.create(environment(context, key)).checkFunction(found.symbol(), view);
    }

    /**
     * Checks one method or associated function.
     *
     * @param context active query context
     * @param key method key
     * @return the checked method, whose first parameter is the receiver if it has one
     * @throws IllegalArgumentException if the file declares no accepted method of that name
     */
    @NotNull
    public static HirMethod method(@NotNull final QueryContext context, @NotNull final ItemRef key) {
        final Found found = find(context, key, "method");
        if (key.owner() == null || !(found.view() instanceof final FnDeclView view)) {
            throw missing(key, "method");
        }
        return TypeChecker.create(environment(context, key)).checkFirstMethod(found.symbol(), view);
    }

    /**
     * Checks the value of one constant against its type.
     *
     * @param context active query context
     * @param key constant key
     * @return the checked value
     * @throws IllegalArgumentException if the file declares no accepted constant of that name
     */
    @NotNull
    public static CheckedBody constant(@NotNull final QueryContext context, @NotNull final ItemRef key) {
        final Found found = find(context, key, "constant");
        if (!(found.view() instanceof final ConstDeclView view)) {
            throw missing(key, "constant");
        }
        return constant(environment(context, key), found.symbol(), view);
    }

    /**
     * Checks the value of a constant against its type.
     *
     * @param environment surroundings of the value
     * @param symbol the constant
     * @param view its syntax
     * @return the checked value
     */
    @NotNull
    private static CheckedBody constant(@NotNull final CheckEnvironment environment,
                                        @NotNull final XiniSymbol.Item symbol, @NotNull final ConstDeclView view) {
        final CheckType declared = environment.types().constantType(symbol);
        final Span span = view.value() == null ? view.syntax().span() : view.value().syntax().span();
        return TypeChecker.create(environment).checkBody(BodyKind.CONSTANT, List.of(), view.value(), span,
                declared == null || declared.hasError() ? Expectation.infer() : Expectation.check(declared));
    }

    /**
     * Builds the surroundings of a body with the facts of the keys it reads.
     *
     * @param context active query context
     * @param key the item
     * @return the environment
     */
    @NotNull
    private static CheckEnvironment environment(@NotNull final QueryContext context, @NotNull final ItemRef key) {
        return environment(context, key.file(), context.get(XiniScriptQueries.ITEM_READS, key),
                context.diagnostics(), KeyChecks.budget(context));
    }

    /**
     * Builds the surroundings of a body with the facts of given paths.
     *
     * @param context active query context
     * @param file file of the body
     * @param reads paths of the body
     * @param diagnostics sink of the checker
     * @param budget limit of the check
     * @return the environment
     */
    @NotNull
    private static CheckEnvironment environment(@NotNull final QueryContext context, @NotNull final FileKey file,
                                                @NotNull final ReadSet reads, @NotNull final Diagnostics diagnostics,
                                                @NotNull final Budget budget) {
        return CheckEnvironments.forFile(context, file.load(), file.resource(), diagnostics, budget)
                .withConfiguration(KeyChecks.facts(context, file.load(), reads));
    }

    /**
     * Finds the accepted declaration of an item that the caller knows to exist.
     *
     * @param context active query context
     * @param key the item
     * @param expected what the caller asks for, for the message
     * @return the declaration
     * @throws IllegalArgumentException if there is none
     */
    @NotNull
    private static Found find(@NotNull final QueryContext context, @NotNull final ItemRef key,
                              @NotNull final String expected) {
        final Found found = accepted(context, key);
        if (found == null) {
            throw missing(key, expected);
        }
        return found;
    }

    /**
     * Finds the accepted declaration of an item and its syntax.
     *
     * <p>The declaration is found again in the structured tree by its span. No other item can have the same
     * extent.
     *
     * @param context active query context
     * @param key the item
     * @return the declaration, or {@code null} if there is none
     * @throws IllegalStateException if the span of the declaration does not cover an item
     */
    @Nullable
    private static Found accepted(@NotNull final QueryContext context, @NotNull final ItemRef key) {
        final ScriptItems items = context.get(XiniScriptQueries.SCRIPT_ITEMS, key.file());
        final ScriptItems.Declaration declaration = key.owner() == null ? items.find(key.name(), XiniNamespace.VALUE)
                : items.find(key.owner(), XiniNamespace.TYPE);
        if (declaration == null) {
            return null;
        }
        final ScriptItems.Method method = key.owner() == null ? null
                : items.findMethod(key.owner(), key.name());
        final ItemKind kind = declaration.symbol().kind();
        if (key.owner() == null ? kind != ItemKind.FN && kind != ItemKind.CONST
                : method == null || (kind != ItemKind.STRUCT && kind != ItemKind.ENUM)) {
            return null;
        }
        final Span span = method == null ? declaration.span() : method.span();
        final ScriptItemView view = ScriptNodes.itemAt(Objects.requireNonNull(
                context.get(XiniScriptQueries.SCRIPT_SYNTAX, key.file()).tree(), "tree").root(), span.range());
        if (view == null) {
            throw new IllegalStateException("the declaration span does not cover an item: " + key.name());
        }
        return new Found(declaration.symbol(), view, method != null && method.hasSelf());
    }

    /**
     * Describes a key without an item, which is a defect of the caller.
     *
     * @param key the key
     * @param expected what the caller asked for
     * @return the exception to throw
     */
    @NotNull
    private static IllegalArgumentException missing(@NotNull final ItemRef key,
                                                    @NotNull final String expected) {
        return new IllegalArgumentException("the file declares no accepted " + expected + " of that name: "
                + key.name());
    }

    /**
     * Couples an accepted item with its syntax.
     *
     * @param symbol the function or constant, or the type that a method belongs to
     * @param view the declaration
     * @param receiver whether the item is a method with {@code self}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Found(@NotNull XiniSymbol.Item symbol, @NotNull ScriptItemView view, boolean receiver) {
    }
}
