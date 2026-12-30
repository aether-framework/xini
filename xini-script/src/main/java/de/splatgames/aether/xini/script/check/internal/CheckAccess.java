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

import java.util.Objects;

/**
 * Gives the script implementation the members of the checker, which the public API does not show.
 *
 * <p>The package {@code check} keeps those members to itself. It registers its own implementation of {@link Calls}
 * when {@link CheckEnvironment} is initialized. Every call here takes an environment or a checker, which cannot exist
 * before that, so no call has to initialize the package; the module reaches no reflection API that could.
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
     * <p>Only an implementation from the package of {@link CheckEnvironment} is accepted, and only once.
     * CheckEnvironment registers it while it is initialized; an implementation from another package is refused and
     * changes nothing, so it can neither replace the implementation nor keep CheckEnvironment from initializing.
     *
     * <p>The check tells packages apart by name, which is all the class path offers: a class that another jar declares
     * in the same package passes it. It keeps a mistaken caller out and is no defence against code that shares the
     * class path.
     *
     * @param implementation implementation inside the public package
     * @throws NullPointerException if {@code implementation} is {@code null}
     * @throws IllegalArgumentException if {@code implementation} lies in another package
     * @throws IllegalStateException if an implementation is registered already
     */
    public static synchronized void register(@NotNull final Calls implementation) {
        if (!Objects.requireNonNull(implementation, "implementation").getClass().getPackageName()
                .equals(CheckEnvironment.class.getPackageName())) {
            throw new IllegalArgumentException("only CheckEnvironment registers this access");
        }
        if (CheckAccess.calls != null) {
            throw new IllegalStateException("access is registered already");
        }
        CheckAccess.calls = implementation;
    }

    /**
     * Returns the registered implementation.
     *
     * <p>The argument is an environment or a checker; that it exists proves that {@link CheckEnvironment} has been
     * initialized and has registered its implementation.
     *
     * @param initialized environment or checker of the call
     * @return registered implementation
     * @throws NullPointerException if {@code initialized} is {@code null}
     */
    @NotNull
    private static Calls calls(@NotNull final Object initialized) {
        Objects.requireNonNull(initialized, "initialized");
        return Objects.requireNonNull(CheckAccess.calls, "CheckEnvironment registers no implementation");
    }

    /**
     * Returns a copy of an environment that reports the whole start of a construct.
     *
     * @param environment environment to copy
     * @return a copy that reports whole start positions
     */
    @NotNull
    public static CheckEnvironment withWholeStarts(@NotNull final CheckEnvironment environment) {
        return calls(environment).withWholeStarts(environment);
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
        return calls(environment).withCaret(environment, recorder);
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
        return calls(checker).checkFirstFunction(checker, function, declaration);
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
        return calls(checker).checkFirstMethod(checker, owner, declaration);
    }

    /**
     * Returns the span of a token up to its first line break, which a text in triple quotes has inside it.
     *
     * <p>The checker marks a construct this way, and so do the item and key checks.
     *
     * @param token the token
     * @return its span, or the part of it that lies on its first line
     * @throws NullPointerException if {@code token} is {@code null}
     */
    @NotNull
    public static Span firstLine(@NotNull final SyntaxToken token) {
        final String text = token.text();
        int length = 0;
        while (length < text.length() && text.charAt(length) != '\n' && text.charAt(length) != '\r') {
            length++;
        }
        final Span span = token.span();
        return length == text.length() ? span : new Span(span.unit(), span.start(), span.start() + length);
    }

    /**
     * Members of the public package that the bridge reaches.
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
    }
}
