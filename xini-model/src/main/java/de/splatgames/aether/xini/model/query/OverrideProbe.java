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


package de.splatgames.aether.xini.model.query;

import de.splatgames.aether.xini.model.modifier.XiniModifier;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Objects;
import java.util.Set;

/**
 * Asks what the language would say about a definition with a value that the root file of a load does not have yet.
 *
 * <p>The definitions of the root file itself are left out of the answer: it is about overriding the included files.
 *
 * @param key the key that would be defined
 * @param written the modifiers that the definition would have, those of its section headers included
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public record OverrideProbe(@NotNull KeyRef key, @NotNull @Unmodifiable Set<XiniModifier> written) {

    /**
     * Copies the modifiers and rejects null components.
     *
     * @throws NullPointerException if a component or a modifier is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public OverrideProbe {
        Objects.requireNonNull(key, "key");
        written = Set.copyOf(written);
    }
}
