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

package de.splatgames.aether.xini.internal.access;

import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.read.XiniResult;
import org.jetbrains.annotations.NotNull;

import java.lang.invoke.MethodHandles;
import java.util.List;
import java.util.Objects;

/**
 * Gives the implementation access to the results of reads whose creation the public API does not show.
 *
 * <p>The package {@code read} keeps those members to itself. It registers its own implementation of {@link Calls}
 * when {@link XiniResult} is initialized, which the first call here makes sure of.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ReadResults {

    /**
     * Implementation registered by the public package, or {@code null} before its first use.
     */
    private static volatile Calls calls;

    /**
     * Prevents construction.
     *
     * @throws AssertionError always
     */
    private ReadResults() {
        throw new AssertionError("no instances");
    }

    /**
     * Accepts the implementation of the public package.
     *
     * <p>Only an implementation from the package of {@link XiniResult} is accepted, and only once. XiniResult registers
     * it while it is initialized; an implementation from another package is refused and changes nothing, so it can
     * neither replace the implementation nor keep XiniResult from initializing.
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
                .equals(XiniResult.class.getPackageName())) {
            throw new IllegalArgumentException("only XiniResult registers this access");
        }
        if (ReadResults.calls != null) {
            throw new IllegalStateException("access is registered already");
        }
        ReadResults.calls = implementation;
    }

    /**
     * Returns the registered implementation, after initializing the public package if necessary.
     *
     * @return registered implementation
     * @throws IllegalStateException if the public type has registered no implementation, which happens only while
     *         its own initialization is still running on this thread
     */
    @NotNull
    private static Calls calls() {
        final Calls registered = ReadResults.calls;
        if (registered != null) {
            return registered;
        }
        try {
            MethodHandles.lookup().ensureInitialized(XiniResult.class);
        } catch (final IllegalAccessException exception) {
            throw new AssertionError(exception);
        }
        final Calls initialized = ReadResults.calls;
        if (initialized == null) {
            throw new IllegalStateException("XiniResult registered no access; it is still initializing");
        }
        return initialized;
    }

    /**
     * Creates a successful result with warning and note diagnostics.
     *
     * @param <T> value type
     * @param value non-null value
     * @param warnings safe warning and note diagnostics
     * @param plan live rendering plan
     * @return a new successful result
     */
    @NotNull
    public static <T> XiniResult<T> success(@NotNull final T value,
            @NotNull final List<XiniDiagnostic> warnings,
            @NotNull final RenderPlan plan) {
        return calls().success(value, warnings, plan);
    }

    /**
     * Creates a successful result without diagnostics.
     *
     * @param <T> value type
     * @param value non-null value
     * @return a new successful result
     * @since 0.2.0
     */
    @NotNull
    public static <T> XiniResult<T> succeeded(@NotNull final T value) {
        return calls().succeeded(value);
    }

    /**
     * Creates a failed result that keeps the exception.
     *
     * @param <T> value type
     * @param failure captured exception
     * @return a new failed result
     * @since 0.2.0
     */
    @NotNull
    public static <T> XiniResult<T> failed(@NotNull final XiniException failure) {
        return calls().failed(failure);
    }

    /**
     * Members that the public package keeps to itself.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Calls {

        /**
         * Creates a successful result with warning and note diagnostics.
         *
         * @param <T> value type
         * @param value non-null value
         * @param warnings safe warning and note diagnostics
         * @param plan live rendering plan
         * @return a new successful result
         */
        @NotNull
        <T> XiniResult<T> success(@NotNull final T value,
                @NotNull final List<XiniDiagnostic> warnings,
                @NotNull final RenderPlan plan);

        /**
         * Creates a successful result without diagnostics.
         *
         * @param <T> value type
         * @param value non-null value
         * @return a new successful result
         * @since 0.2.0
         */
        @NotNull
        <T> XiniResult<T> succeeded(@NotNull final T value);

        /**
         * Creates a failed result that keeps the exception.
         *
         * @param <T> value type
         * @param failure captured exception
         * @return a new failed result
         * @since 0.2.0
         */
        @NotNull
        <T> XiniResult<T> failed(@NotNull final XiniException failure);
    }
}
