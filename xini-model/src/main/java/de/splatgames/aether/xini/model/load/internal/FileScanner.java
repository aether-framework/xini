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

package de.splatgames.aether.xini.model.load.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.model.load.XiniDocument;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Scans one parsed file for include lines accepted by XINI directive rules.
 *
 * <p>The graph calls a scanner once per parsed file, in load order and on the resolving thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@FunctionalInterface
@ApiStatus.Internal
public interface FileScanner {

    /**
     * Returns accepted include lines in source order.
     *
     * @param document parsed file to scan
     * @param cancellation cooperative cancellation token
     * @return immutable accepted lines in source order
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    List<IncludeLine> scan(@NotNull final XiniDocument document, @NotNull final Cancellation cancellation);
}
