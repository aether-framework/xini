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
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.live.XiniReloadResult;
import org.jetbrains.annotations.NotNull;

import java.lang.invoke.MethodHandles;
import java.util.List;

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
     * @param implementation implementation inside the public package
     * @throws IllegalStateException if an implementation is registered already
     */
    public static void register(@NotNull final Calls implementation) {
        if (ReloadResults.calls != null) {
            throw new IllegalStateException("access is registered already");
        }
        ReloadResults.calls = implementation;
    }

    /**
     * Returns the registered implementation, after initializing the public package if necessary.
     *
     * @return registered implementation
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
        return ReloadResults.calls;
    }

    /**
     * Creates a successful result.
     *
     * @param outcome what the reload published and left behind
     * @param diagnostics warning and note diagnostics in report order
     * @param plan safe rendering plan of the new files
     * @return a new successful result
     */
    @NotNull
    public static XiniReloadResult reloaded(@NotNull final XiniReloadResult.Outcome outcome,
            @NotNull final List<Diagnostic> diagnostics,
            @NotNull final RenderPlan plan) {
        return calls().reloaded(outcome, diagnostics, plan);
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
         * @param outcome what the reload published and left behind
         * @param diagnostics warning and note diagnostics in report order
         * @param plan safe rendering plan of the new files
         * @return a new successful result
         */
        @NotNull
        XiniReloadResult reloaded(@NotNull final XiniReloadResult.Outcome outcome,
                @NotNull final List<Diagnostic> diagnostics,
                @NotNull final RenderPlan plan);
    }
}
