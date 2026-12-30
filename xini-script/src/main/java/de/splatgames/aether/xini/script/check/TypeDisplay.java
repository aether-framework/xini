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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.nodes.analysis.unify.InferenceVar;
import de.splatgames.aether.nodes.analysis.unify.Unifier;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Renders types for diagnostic messages.
 *
 * <p>A resolved type is shown by its canonical name. A type that is still an unbound literal variable is shown by the
 * name of the type it would default to, because "an integer literal" is how the user sees it; any other unbound
 * variable is shown as {@code _}.
 *
 * <p>The instance is confined to the checker that owns the unifier.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TypeDisplay {

    /**
     * An unknown payload that is made optional.
     */
    @NotNull private static final Pattern UNKNOWN_OPTIONAL = Pattern.compile("(?<![A-Za-z0-9_])_\\?");

    /**
     * Unifier that resolves bound variables.
     */
    @NotNull private final Unifier<CheckType> unifier;
    /**
     * Literal obligations that tell the default of a variable.
     */
    @NotNull private final LiteralVariables literals;
    /**
     * Tells whether the name of a built-in type means another type in the file.
     *
     * @since 0.2.0
     */
    @NotNull private final Predicate<? super String> hidden;

    /**
     * Stores the collaborators.
     *
     * @param unifier unifier that resolves bound variables
     * @param literals literal obligations that tell the default of a variable
     * @param hidden tells whether the name of a built-in type means another type in the file
     * @throws NullPointerException if an argument is {@code null}
     */
    TypeDisplay(@NotNull final Unifier<CheckType> unifier, @NotNull final LiteralVariables literals,
                @NotNull final Predicate<? super String> hidden) {
        this.unifier = Objects.requireNonNull(unifier, "unifier");
        this.literals = Objects.requireNonNull(literals, "literals");
        this.hidden = Objects.requireNonNull(hidden, "hidden");
    }

    /**
     * Renders a type.
     *
     * @param type type that may contain bound or unbound variables
     * @return the bounded display name
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    String of(@NotNull final CheckType type) {
        Objects.requireNonNull(type, "type");
        final CheckType resolved = this.unifier.resolve(type);
        if (resolved.isResolved()) {
            return optionals(this.name(resolved));
        }
        return this.unifier.table().probe(table -> {
            for (final InferenceVar root : this.literals.open(resolved)) {
                final CheckType fallback = this.literals.defaultType(CheckType.variable(root));
                if (fallback != null) {
                    table.bind(root, fallback);
                }
            }
            return optionals(this.name(this.unifier.resolve(resolved)));
        });
    }

    /**
     * Writes a type without unbound literal variables.
     *
     * @param type the type
     * @return its name, with the path of the library where a plain name means another type
     * @since 0.2.0
     */
    @NotNull
    private String name(@NotNull final CheckType type) {
        return type.name(declared -> declared.name(), this.hidden);
    }

    /**
     * Writes an optional of an unknown payload the way a user would, as {@code Option<_>}.
     *
     * @param name the display name
     * @return the name without the suffix form of an unknown optional
     */
    @NotNull
    private static String optionals(@NotNull final String name) {
        String result = name;
        while (true) {
            final String next = UNKNOWN_OPTIONAL.matcher(result).replaceFirst("Option<_>");
            if (next.equals(result)) {
                return result;
            }
            result = next;
        }
    }
}
