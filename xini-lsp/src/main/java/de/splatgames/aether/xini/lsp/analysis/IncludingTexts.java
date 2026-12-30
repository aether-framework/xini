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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.ide.FeatureContext;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/**
 * Looks into the closed files of the workspace that can include the document of a request.
 *
 * <h2>Thread safety</h2>
 * Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
@FunctionalInterface
public interface IncludingTexts {

    /**
     * Reports whether a closed file that can include the document has a word in it.
     *
     * @param context the context of the request
     * @param word the word
     * @param spent tells whether the time for the search is over
     * @return whether one has it, or whether that is unknown because the search did not end or a file cannot be read
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    boolean mention(@NotNull final FeatureContext context, @NotNull final Pattern word,
                    @NotNull final BooleanSupplier spent);
}
