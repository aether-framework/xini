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
package de.splatgames.aether.xini.script.check.internal;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.script.check.CaretRecorder;
import de.splatgames.aether.xini.script.check.CheckEnvironment;
import de.splatgames.aether.xini.script.check.TypeChecker;
import de.splatgames.aether.xini.script.hir.HirFunction;
import de.splatgames.aether.xini.script.hir.HirMethod;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.syntax.view.script.declaration.FnDeclView;
import org.jetbrains.annotations.NotNull;

import java.lang.invoke.MethodHandles;
import java.util.Objects;

/**
 * Gives the script implementation the members of the checker, which the public API does not show.
 *
 * <p>The package {@code check} keeps those members to itself. It registers its own implementation of {@link Calls}
 * when {@link TypeChecker} is initialized, which the first call here makes sure of.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class CheckAccess {

    /**
     * Implementation registered by the public package, or {@code null} before its first use.
     */
    private static volatile Calls calls;

    /**
     * Prevents construction.
     *
     * @throws AssertionError always
     */
    private CheckAccess() {
        throw new AssertionError("no instances");
    }

    /**
     * Accepts the implementation of the public package.
     *
     * <p>Only an implementation from the package of {@link TypeChecker} is accepted, and only once. TypeChecker
     * registers it while it is initialized; an implementation from another package is refused and changes nothing, so
     * it can neither replace the implementation nor keep TypeChecker from initializing.
     *
     * @param implementation implementation inside the public package
     * @throws NullPointerException if {@code implementation} is {@code null}
     * @throws IllegalArgumentException if {@code implementation} lies in another package
     * @throws IllegalStateException if an implementation is registered already
     */
    public static synchronized void register(@NotNull final Calls implementation) {
        if (!Objects.requireNonNull(implementation, "implementation").getClass().getPackageName()
                .equals(TypeChecker.class.getPackageName())) {
            throw new IllegalArgumentException("only TypeChecker registers this access");
        }
        if (CheckAccess.calls != null) {
            throw new IllegalStateException("access is registered already");
        }
        CheckAccess.calls = implementation;
    }

    /**
     * Returns the registered implementation, after initializing the public package if necessary.
     *
     * @return registered implementation
     */
    @NotNull
    private static Calls calls() {
        final Calls registered = CheckAccess.calls;
        if (registered != null) {
            return registered;
        }
        try {
            MethodHandles.lookup().ensureInitialized(TypeChecker.class);
        } catch (final IllegalAccessException exception) {
            throw new AssertionError(exception);
        }
        return CheckAccess.calls;
    }

    /**
     * Returns a copy of an environment that reports the whole start of a construct.
     *
     * @param environment environment to copy
     * @return a copy that reports whole start positions
     */
    @NotNull
    public static CheckEnvironment withWholeStarts(@NotNull final CheckEnvironment environment) {
        return calls().withWholeStarts(environment);
    }

    /**
     * Returns a copy of an environment that records the facts at a caret.
     *
     * @param environment environment to copy
     * @param recorder recorder of the caret facts
     * @return a copy that records the caret facts
     * @throws NullPointerException if {@code recorder} is {@code null}
     */
    @NotNull
    public static CheckEnvironment withCaret(@NotNull final CheckEnvironment environment,
            @NotNull final CaretRecorder recorder) {
        return calls().withCaret(environment, recorder);
    }

    /**
     * Checks the first body of a function, reporting its findings.
     *
     * @param checker checker of the file
     * @param function the function item
     * @param declaration its declaration
     * @return the checked function
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws de.splatgames.aether.nodes.control.BudgetExceededException if the budget is exhausted
     * @throws IllegalStateException if this checker has checked a body already
     * @throws IllegalArgumentException if {@code function} is not an {@code fn} item or belongs to another file
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static HirFunction checkFirstFunction(@NotNull final TypeChecker checker,
            @NotNull final XiniSymbol.Item function, @NotNull final FnDeclView declaration) {
        return calls().checkFirstFunction(checker, function, declaration);
    }

    /**
     * Checks the first body of a method, reporting its findings.
     *
     * @param checker checker of the file
     * @param owner the owning struct or enum
     * @param declaration its declaration
     * @return the checked method
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws de.splatgames.aether.nodes.control.BudgetExceededException if the budget is exhausted
     * @throws IllegalStateException if this checker has checked a body already
     * @throws IllegalArgumentException if {@code owner} is neither a struct nor an enum, or belongs to another
     *         module
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static HirMethod checkFirstMethod(@NotNull final TypeChecker checker, @NotNull final XiniSymbol.Item owner,
            @NotNull final FnDeclView declaration) {
        return calls().checkFirstMethod(checker, owner, declaration);
    }

    /**
     * Returns the span of the first line of a token.
     *
     * @param token the token
     * @return the span of the first line of the token
     * @throws NullPointerException if {@code token} is {@code null}
     */
    @NotNull
    public static Span firstLine(@NotNull final SyntaxToken token) {
        return calls().firstLine(token);
    }

    /**
     * Members of the public package that this class reaches.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public interface Calls {
        /**
         * Returns a copy of an environment that reports the whole start of a construct.
         *
         * @param environment environment to copy
         * @return a copy that reports whole start positions
         */
        @NotNull
        CheckEnvironment withWholeStarts(@NotNull final CheckEnvironment environment);

        /**
         * Returns a copy of an environment that records the facts at a caret.
         *
         * @param environment environment to copy
         * @param recorder recorder of the caret facts
         * @return a copy that records the caret facts
         * @throws NullPointerException if {@code recorder} is {@code null}
         */
        @NotNull
        CheckEnvironment withCaret(@NotNull final CheckEnvironment environment, @NotNull final CaretRecorder recorder);

        /**
         * Checks the first body of a function, reporting its findings.
         *
         * @param checker checker of the file
         * @param function the function item
         * @param declaration its declaration
         * @return the checked function
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         * @throws de.splatgames.aether.nodes.control.BudgetExceededException if the budget is exhausted
         * @throws IllegalStateException if this checker has checked a body already
         * @throws IllegalArgumentException if {@code function} is not an {@code fn} item or belongs to another file
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        HirFunction checkFirstFunction(@NotNull final TypeChecker checker, @NotNull final XiniSymbol.Item function,
                @NotNull final FnDeclView declaration);

        /**
         * Checks the first body of a method, reporting its findings.
         *
         * @param checker checker of the file
         * @param owner the owning struct or enum
         * @param declaration its declaration
         * @return the checked method
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         * @throws de.splatgames.aether.nodes.control.BudgetExceededException if the budget is exhausted
         * @throws IllegalStateException if this checker has checked a body already
         * @throws IllegalArgumentException if {@code owner} is neither a struct nor an enum, or belongs to another
         *         module
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        HirMethod checkFirstMethod(@NotNull final TypeChecker checker, @NotNull final XiniSymbol.Item owner,
                @NotNull final FnDeclView declaration);

        /**
         * Returns the span of the first line of a token.
         *
         * @param token the token
         * @return the span of the first line of the token
         * @throws NullPointerException if {@code token} is {@code null}
         */
        @NotNull
        Span firstLine(@NotNull final SyntaxToken token);
    }
}
