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

package de.splatgames.aether.xini.script.name;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * What to write instead of something that was rejected: the help for the reader and the changes that do it, for a
 * tool.
 *
 * @param help the help
 * @param fixes the changes of which each does it; empty if a person has to decide or no change of this file helps
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public record Repair(@NotNull String help, @NotNull List<Suggestion> fixes) {

    /**
     * Rejects missing parts and keeps its own copy of the changes.
     *
     * @throws NullPointerException if {@code help}, {@code fixes} or a change is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Repair {
        Objects.requireNonNull(help, "help");
        fixes = List.copyOf(fixes);
    }

    /**
     * Offers one change.
     *
     * @param help the help
     * @param fix the change that does what the help says
     * @throws NullPointerException if an argument is {@code null}
     */
    public Repair(@NotNull final String help, @NotNull final Suggestion fix) {
        this(help, List.of(fix));
    }

    /**
     * Offers only words.
     *
     * @param help the help
     * @throws NullPointerException if {@code help} is {@code null}
     */
    public Repair(@NotNull final String help) {
        this(help, List.of());
    }

    /**
     * Adds the help and the changes to a diagnostic.
     *
     * @param builder the diagnostic
     * @throws NullPointerException if {@code builder} is {@code null}
     */
    @SuppressWarnings("CheckReturnValue")
    public void addTo(@NotNull final Diagnostic.Builder builder) {
        Objects.requireNonNull(builder, "builder").help(this.help);
        this.fixes.forEach(builder::suggest);
    }
}
