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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Carries schema validation through public section interfaces without exposing implementation types.
 *
 * <p>The object-typed boundary keeps the internal package independent of the facade schema package. Only
 * package-private facade implementations implement the carrier.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public interface SchemaTarget {

    /**
     * Validates the represented section with facade-owned schema values.
     *
     * @param schema facade schema object
     * @param handling facade unknown-key policy object
     * @return facade validation result
     * @throws NullPointerException if an argument is {@code null}
     * @throws ClassCastException if a facade implementation violates the carrier contract
     */
    @NotNull
    Object validateSchema(@NotNull final Object schema, @NotNull final Object handling);
}
