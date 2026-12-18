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

package de.splatgames.aether.xini.internal.bridge;

import de.splatgames.aether.xini.internal.render.ShownDiagnostic;
import org.jetbrains.annotations.Nullable;

/**
 * Carries the internal projection behind a facade diagnostic.
 *
 * <p>The facade's diagnostic implementation is package-private in the root package, so the host package cannot name
 * it. It implements {@code ShownCarrier} instead, and the host package reaches the projection through it. A facade
 * diagnostic that was deserialised has lost its projection and answers {@code null}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface ShownCarrier {

    /**
     * Returns the live internal projection.
     *
     * @return the projection, or {@code null} after deserialisation
     */
    @Nullable
    ShownDiagnostic shown();
}
