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

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.internal.modifier.ModifierReader;
import de.splatgames.aether.xini.model.modifier.OpenTarget;
import de.splatgames.aether.xini.syntax.view.entry.ModifierView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Asks whether the targets of an {@code open} modifier permit one file to override.
 *
 * <p>Layers that the declaration chain does not hold, such as functions, ask {@link XiniModelQueries#OPEN_PERMITS}
 * with the targets they wrote, so that a targeted {@code open} is resolved by the same rule for every definition.
 *
 * @param lower the file that writes the {@code open} modifier
 * @param upper the file that overrides
 * @param targets the written targets, empty for plain {@code open}
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public record OpenPermit(@NotNull FileKey lower, @NotNull ResourceId upper,
                         @NotNull @Unmodifiable List<OpenTarget> targets) {

    /**
     * Copies the targets and rejects null components.
     *
     * @throws NullPointerException if a component or a target is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public OpenPermit {
        Objects.requireNonNull(lower, "lower");
        Objects.requireNonNull(upper, "upper");
        targets = List.copyOf(targets);
    }

    /**
     * Reads the targets that an {@code open} modifier names.
     *
     * @param modifier the modifier, which must be an {@code open} modifier
     * @return the readable targets; empty for plain {@code open} and for arguments that cannot be read
     * @throws NullPointerException if {@code modifier} is {@code null}
     */
    @NotNull
    public static List<OpenTarget> targetsOf(@NotNull final ModifierView modifier) {
        Objects.requireNonNull(modifier, "modifier");
        return ModifierReader.open(modifier, modifier.syntax().span()).set().openTargets();
    }
}
