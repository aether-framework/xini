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

package de.splatgames.aether.xini.internal.session;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.xini.internal.state.PublishedState;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Validates one complete provisional load state before publication.
 *
 * <p>Implementations return diagnostics as data and cooperate with the supplied cancellation token.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
@FunctionalInterface
public interface LoadValidator {

    /**
     * Validates a complete state whose language checks have no errors.
     *
     * @param state provisional immutable state
     * @param cancellation cooperative cancellation token
     * @return diagnostics to merge into the load report
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    List<Diagnostic> validate(@NotNull final PublishedState state, @NotNull final Cancellation cancellation);
}
