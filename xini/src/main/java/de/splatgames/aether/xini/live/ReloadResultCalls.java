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
import de.splatgames.aether.xini.internal.access.ReloadResults;
import de.splatgames.aether.xini.internal.render.RenderPlan;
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
     * @param outcome what the reload published and left behind
     * @param diagnostics warning and note diagnostics in report order
     * @param plan safe rendering plan of the new files
     * @return a new successful result
     */
    @NotNull
    @Override
    public XiniReloadResult reloaded(@NotNull final XiniReloadResult.Outcome outcome,
            @NotNull final List<Diagnostic> diagnostics,
            @NotNull final RenderPlan plan) {
        return XiniReloadResult.success(outcome, diagnostics, plan);
    }
}
