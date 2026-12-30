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

package de.splatgames.aether.xini.live;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.xini.exception.XiniLoadException;
import de.splatgames.aether.xini.internal.access.ReloadResults;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Answers the calls of {@link ReloadResults} with the members its package keeps to itself.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReloadResultCalls implements ReloadResults.Calls {

    /**
     * Creates the stateless implementation.
     */
    ReloadResultCalls() {
        // Nothing to prepare.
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
    @Override
    public XiniReloadResult reloaded(final boolean changed, @NotNull final List<XiniPath> changedPaths,
            @NotNull final List<XiniPath> discarded, @NotNull final List<XiniPath> dropped,
            @NotNull final List<Diagnostic> diagnostics, @NotNull final RenderPlan plan) {
        return XiniReloadResult.success(changed, changedPaths, discarded, dropped, diagnostics, plan);
    }

    /**
     * Creates a failed result that keeps the exception.
     *
     * @param failure captured load exception
     * @return a new failed result
     * @since 0.2.0
     */
    @NotNull
    @Override
    public XiniReloadResult failed(@NotNull final XiniLoadException failure) {
        return XiniReloadResult.failed(failure);
    }

    /**
     * Reports whether a reload applies the unsaved changes again.
     *
     * @param options options to ask
     * @return whether unsaved changes are kept
     * @since 0.2.0
     */
    @Override
    public boolean keepsPending(@NotNull final ReloadOptions options) {
        return options.retainsPending();
    }

    /**
     * Reports whether a reload applies the volatile changes again.
     *
     * @param options options to ask
     * @return whether volatile changes are kept
     * @since 0.2.0
     */
    @Override
    public boolean keepsVolatile(@NotNull final ReloadOptions options) {
        return options.retainsVolatile();
    }
}
