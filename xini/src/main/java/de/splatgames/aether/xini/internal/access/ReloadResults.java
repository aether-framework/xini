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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.xini.exception.XiniLoadException;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.live.ReloadOptions;
import de.splatgames.aether.xini.live.XiniReloadResult;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;

import java.lang.invoke.MethodHandles;
import java.util.List;
import java.util.Objects;

/**
 * Gives the implementation access to the results of reloads whose creation the public API does not show.
 *
 * <p>The package {@code live} keeps those members to itself. It registers its own implementation of {@link Calls}
 * when {@link XiniReloadResult} is initialized, which the first call here makes sure of.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ReloadResults {

    /**
     * Implementation registered by the public package, or {@code null} before its first use.
     */
    private static volatile Calls calls;

    /**
     * Prevents construction.
     *
     * @throws AssertionError always
     */
    private ReloadResults() {
        throw new AssertionError("no instances");
    }

    /**
     * Accepts the implementation of the public package.
     *
     * <p>Only an implementation from the package of {@link XiniReloadResult} is accepted, and only once.
     * XiniReloadResult registers it while it is initialized; an implementation from another package is refused and
     * changes nothing, so it can neither replace the implementation nor keep XiniReloadResult from initializing.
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
                .equals(XiniReloadResult.class.getPackageName())) {
            throw new IllegalArgumentException("only XiniReloadResult registers this access");
        }
        if (ReloadResults.calls != null) {
            throw new IllegalStateException("access is registered already");
        }
        ReloadResults.calls = implementation;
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
        final Calls registered = ReloadResults.calls;
        if (registered != null) {
            return registered;
        }
        try {
            MethodHandles.lookup().ensureInitialized(XiniReloadResult.class);
        } catch (final IllegalAccessException exception) {
            throw new AssertionError(exception);
        }
        final Calls initialized = ReloadResults.calls;
        if (initialized == null) {
            throw new IllegalStateException("XiniReloadResult registered no access; it is still initializing");
        }
        return initialized;
    }

    /**
     * Creates a successful result.
     *
     * @param changed whether a new state was published
     * @param changedPaths paths that read differently
     * @param discarded unsaved changes that were not to be kept
     * @param dropped kept changes that no longer apply
     * @param diagnostics warning and note diagnostics in report order
     * @param plan safe rendering plan of the new files
     * @return a new successful result
     */
    @NotNull
    public static XiniReloadResult reloaded(final boolean changed, @NotNull final List<XiniPath> changedPaths,
            @NotNull final List<XiniPath> discarded, @NotNull final List<XiniPath> dropped,
            @NotNull final List<Diagnostic> diagnostics, @NotNull final RenderPlan plan) {
        return calls().reloaded(changed, changedPaths, discarded, dropped, diagnostics, plan);
    }

    /**
     * Creates a failed result that keeps the exception.
     *
     * @param failure captured load exception
     * @return a new failed result
     * @since 0.2.0
     */
    @NotNull
    public static XiniReloadResult failed(@NotNull final XiniLoadException failure) {
        return calls().failed(failure);
    }

    /**
     * Reports whether a reload applies the unsaved changes again.
     *
     * @param options options to ask
     * @return whether unsaved changes are kept
     * @since 0.2.0
     */
    public static boolean keepsPending(@NotNull final ReloadOptions options) {
        return calls().keepsPending(options);
    }

    /**
     * Reports whether a reload applies the volatile changes again.
     *
     * @param options options to ask
     * @return whether volatile changes are kept
     * @since 0.2.0
     */
    public static boolean keepsVolatile(@NotNull final ReloadOptions options) {
        return calls().keepsVolatile(options);
    }

    /**
     * Members that the public package keeps to itself.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Calls {

        /**
         * Creates a successful result.
         *
         * @param changed whether a new state was published
         * @param changedPaths paths that read differently
         * @param discarded unsaved changes that were not to be kept
         * @param dropped kept changes that no longer apply
         * @param diagnostics warning and note diagnostics in report order
         * @param plan safe rendering plan of the new files
         * @return a new successful result
         */
        @NotNull
        XiniReloadResult reloaded(final boolean changed, @NotNull final List<XiniPath> changedPaths,
                @NotNull final List<XiniPath> discarded, @NotNull final List<XiniPath> dropped,
                @NotNull final List<Diagnostic> diagnostics, @NotNull final RenderPlan plan);

        /**
         * Creates a failed result that keeps the exception.
         *
         * @param failure captured load exception
         * @return a new failed result
         * @since 0.2.0
         */
        @NotNull
        XiniReloadResult failed(@NotNull final XiniLoadException failure);

        /**
         * Reports whether a reload applies the unsaved changes again.
         *
         * @param options options to ask
         * @return whether unsaved changes are kept
         * @since 0.2.0
         */
        boolean keepsPending(@NotNull final ReloadOptions options);

        /**
         * Reports whether a reload applies the volatile changes again.
         *
         * @param options options to ask
         * @return whether volatile changes are kept
         * @since 0.2.0
         */
        boolean keepsVolatile(@NotNull final ReloadOptions options);
    }
}
