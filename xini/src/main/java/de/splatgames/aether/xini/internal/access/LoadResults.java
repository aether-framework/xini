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

import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.exception.XiniLoadException;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.internal.state.SaveFiles;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import org.jetbrains.annotations.NotNull;

import org.jetbrains.annotations.Nullable;
import java.lang.invoke.MethodHandles;
import java.util.Objects;

/**
 * Gives the implementation access to the results of loads and the files in memory where the public API shows none.
 *
 * <p>The package {@code load} keeps those members to itself. It registers its own implementation of {@link Calls}
 * when {@link XiniLoadResult} is initialized, which the first call here makes sure of.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LoadResults {

    /**
     * Implementation registered by the public package, or {@code null} before its first use.
     */
    private static volatile Calls calls;

    /**
     * Prevents construction.
     *
     * @throws AssertionError always
     */
    private LoadResults() {
        throw new AssertionError("no instances");
    }

    /**
     * Accepts the implementation of the public package.
     *
     * <p>Only an implementation from the package of {@link XiniLoadResult} is accepted, and only once. XiniLoadResult
     * registers it while it is initialized; an implementation from another package is refused and changes nothing, so
     * it can neither replace the implementation nor keep XiniLoadResult from initializing.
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
                .equals(XiniLoadResult.class.getPackageName())) {
            throw new IllegalArgumentException("only XiniLoadResult registers this access");
        }
        if (LoadResults.calls != null) {
            throw new IllegalStateException("access is registered already");
        }
        LoadResults.calls = implementation;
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
        final Calls registered = LoadResults.calls;
        if (registered != null) {
            return registered;
        }
        try {
            MethodHandles.lookup().ensureInitialized(XiniLoadResult.class);
        } catch (final IllegalAccessException exception) {
            throw new AssertionError(exception);
        }
        final Calls initialized = LoadResults.calls;
        if (initialized == null) {
            throw new IllegalStateException("XiniLoadResult registered no access; it is still initializing");
        }
        return initialized;
    }

    /**
     * Creates one successful result from a published state.
     *
     * @param config loaded facade configuration
     * @param state published state behind the configuration
     * @return a new successful result
     */
    @NotNull
    public static XiniLoadResult loaded(@NotNull final XiniConfig config, @NotNull final PublishedState state) {
        return calls().loaded(config, state);
    }

    /**
     * Creates one failed result from an internal failure.
     *
     * @param failure complete safe failure
     * @return a new failed result
     */
    @NotNull
    public static XiniLoadResult failed(@NotNull final Failure failure) {
        return calls().failed(failure);
    }

    /**
     * Returns the place to which configurations save one file.
     *
     * @param source result, exception or files to ask
     * @param name already normalized name
     * @return live view of the named file
     */
    @NotNull
    public static SaveFiles.Slot slot(@NotNull final XiniMemoryFiles source, @NotNull final String name) {
        return calls().slot(source, name);
    }

    /**
     * Reports whether a load may follow symbolic links.
     *
     * @param source limits of the load
     * @return {@code true} if links are followed
     */
    public static boolean followsSymbolicLinks(@NotNull final XiniLimits source) {
        return calls().followsSymbolicLinks(source);
    }

    /**
     * Creates a failed result from an existing load exception.
     *
     * @param failure immutable exception state
     * @return a new failed result
     * @since 0.2.0
     */
    @NotNull
    public static XiniLoadResult failed(@NotNull final XiniLoadException failure) {
        return calls().failed(failure);
    }

    /**
     * Returns the bytes a set of memory files holds under a name.
     *
     * @param source memory files to ask
     * @param name already normalized name
     * @return the stored array itself, or {@code null}
     * @since 0.2.0
     */
    @NotNull
    public static byte @Nullable [] stored(@NotNull final XiniMemoryFiles source, @NotNull final String name) {
        return calls().stored(source, name);
    }

    /**
     * Members that the public package keeps to itself.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Calls {

        /**
         * Creates one successful result from a published state.
         *
         * @param config loaded facade configuration
         * @param state published state behind the configuration
         * @return a new successful result
         */
        @NotNull
        XiniLoadResult loaded(@NotNull final XiniConfig config, @NotNull final PublishedState state);

        /**
         * Creates one failed result from an internal failure.
         *
         * @param failure complete safe failure
         * @return a new failed result
         */
        @NotNull
        XiniLoadResult failed(@NotNull final Failure failure);

        /**
         * Returns the place to which configurations save one file.
         *
         * @param source result, exception or files to ask
         * @param name already normalized name
         * @return live view of the named file
         */
        @NotNull
        SaveFiles.Slot slot(@NotNull final XiniMemoryFiles source, @NotNull final String name);

        /**
         * Reports whether a load may follow symbolic links.
         *
         * @param source limits of the load
         * @return {@code true} if links are followed
         */
        boolean followsSymbolicLinks(@NotNull final XiniLimits source);

        /**
         * Creates a failed result from an existing load exception.
         *
         * @param failure immutable exception state
         * @return a new failed result
         * @since 0.2.0
         */
        @NotNull
        XiniLoadResult failed(@NotNull final XiniLoadException failure);

        /**
         * Returns the bytes a set of memory files holds under a name.
         *
         * @param source memory files to ask
         * @param name already normalized name
         * @return the stored array itself, or {@code null}
         * @since 0.2.0
         */
        @NotNull
        byte @Nullable [] stored(@NotNull final XiniMemoryFiles source, @NotNull final String name);
    }
}
