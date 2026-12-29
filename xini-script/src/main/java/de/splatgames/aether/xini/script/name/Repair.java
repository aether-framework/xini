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
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * What to write instead of something that was rejected: the help for the reader and the changes that do it, for a
 * tool.
 *
 * <p>Experimental: the modules of XINI share this type, which is why it is public. It is not meant for applications
 * and may change in a minor release.
 *
 * @param help the help, or {@code null} if the message says enough and only a tool gets something
 * @param fixes the changes of which each does it; empty if a person has to decide or no change of this file helps
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public record Repair(@Nullable String help, @NotNull List<Suggestion> fixes) {

    /**
     * Rejects missing parts and keeps its own copy of the changes.
     *
     * @throws NullPointerException if {@code fixes} or a change is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Repair {
        fixes = List.copyOf(fixes);
    }

    /**
     * Offers one change.
     *
     * @param help the help, or {@code null}
     * @param fix the change that does what the help says
     * @throws NullPointerException if {@code fix} is {@code null}
     */
    public Repair(@Nullable final String help, @NotNull final Suggestion fix) {
        this(help, List.of(fix));
    }

    /**
     * Offers only words.
     *
     * @param help the help
     * @throws NullPointerException if {@code help} is {@code null}
     */
    public Repair(@NotNull final String help) {
        this(Objects.requireNonNull(help, "help"), List.of());
    }

    /**
     * Joins a help and a change of which either may be missing.
     *
     * @param help the help, or {@code null}
     * @param fix the change that does what the help says, or {@code null}
     * @return the repair, or {@code null} without both
     */
    @Nullable
    public static Repair of(@Nullable final String help, @Nullable final Suggestion fix) {
        return help == null && fix == null ? null : new Repair(help, fix == null ? List.of() : List.of(fix));
    }

    /**
     * Adds the help and the changes to a diagnostic.
     *
     * @param builder the diagnostic
     * @throws NullPointerException if {@code builder} is {@code null}
     */
    @SuppressWarnings("CheckReturnValue")
    public void addTo(@NotNull final Diagnostic.Builder builder) {
        Objects.requireNonNull(builder, "builder");
        if (this.help != null) {
            builder.help(this.help);
        }
        this.fixes.forEach(builder::suggest);
    }
}
