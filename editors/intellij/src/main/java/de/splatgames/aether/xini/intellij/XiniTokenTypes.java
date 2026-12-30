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

package de.splatgames.aether.xini.intellij;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Names the custom semantic token types of the XINI language server and decides how the IDE colours them.
 *
 * <p>The server's legend lists the standard token types followed by {@code unit}, the type of unit names such as
 * {@code sec} in {@code 2sec}. The IntelliJ LSP client decodes tokens by that legend, but colours only the token types
 * it knows and leaves any other type uncoloured. Units therefore take the colour of a static {@code enumMember}, the type the
 * server names as their fallback, with the modifier {@code static}: the colour of an enum constant, distinct from
 * the colour of key reads. The server's other custom types are {@code module}, a name of the module path in front
 * of {@code ::}, which falls back to {@code namespace}, {@code wildcard}, a {@code _} in a script, and {@code field},
 * a field of a struct or enum variant, which both fall back to {@code variable}; {@link XiniColors} gives each its own
 * key. The client's own token-type list only
 * advertises the types in the client capabilities, so the custom types are appended there and their positions do not
 * matter.
 *
 * <p>All functions are pure and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniSemanticTokensSupport
 */
final class XiniTokenTypes {

    /**
     * Semantic token type the server assigns to unit names.
     */
    @NotNull
    static final String UNIT = "unit";

    /**
     * Standard token type whose colour units take.
     */
    @NotNull
    static final String UNIT_FALLBACK = "enumMember";

    /**
     * Token modifier that makes the platform colour {@code enumMember} like an enum constant, which is a static
     * field and so distinct from the instance fields that key reads use.
     */
    @NotNull
    static final String UNIT_MODIFIER = "static";

    /**
     * Semantic token type the server assigns to the names of a module path in front of {@code ::}.
     */
    @NotNull
    static final String MODULE = "module";

    /**
     * Standard token type whose colour module names take where no XINI key applies.
     */
    @NotNull
    static final String MODULE_FALLBACK = "namespace";

    /**
     * Semantic token type the server assigns to a {@code _} in a script.
     */
    @NotNull
    static final String WILDCARD = "wildcard";

    /**
     * Standard token type whose colour wildcards take where no XINI key applies.
     */
    @NotNull
    static final String WILDCARD_FALLBACK = "variable";

    /**
     * Semantic token type the server assigns to a field of a struct or enum variant.
     *
     * @since 0.2.0
     */
    @NotNull
    static final String FIELD = "field";

    /**
     * Standard token type whose colour fields take where no XINI key applies; {@code property} is the colour of keys.
     *
     * @since 0.2.0
     */
    @NotNull
    static final String FIELD_FALLBACK = "variable";

    /**
     * The custom token types in the order they are appended.
     */
    @NotNull
    private static final @Unmodifiable List<String> CUSTOM = List.of(UNIT, MODULE, WILDCARD, FIELD);

    /**
     * Prevents construction of the stateless token-type functions.
     */
    private XiniTokenTypes() {
    }

    /**
     * Returns the standard token types followed by the custom XINI types that are not already among them.
     *
     * @param standard token types the platform client advertises, in its order
     * @return an unmodifiable copy of {@code standard} with {@code unit}, {@code module}, {@code wildcard} and
     *         {@code field} appended where not already present
     * @throws NullPointerException if {@code standard} or one of its elements is {@code null}
     */
    @NotNull
    static @Unmodifiable List<String> withCustomTypes(@NotNull final List<String> standard) {
        Objects.requireNonNull(standard, "standard");
        final List<String> types = new ArrayList<>(standard.size() + CUSTOM.size());
        types.addAll(standard);
        for (final String custom : CUSTOM) {
            if (!standard.contains(custom)) {
                types.add(custom);
            }
        }
        return List.copyOf(types);
    }

    /**
     * Returns the token type whose colour a token of a type takes, together with {@link #colourModifiers}.
     *
     * @param tokenType token type from the server's legend
     * @return {@code enumMember} for {@code unit}, {@code namespace} for {@code module}, {@code variable} for
     *         {@code wildcard} and {@code field}, otherwise {@code tokenType} itself
     * @throws NullPointerException if {@code tokenType} is {@code null}
     */
    @NotNull
    static String colourType(@NotNull final String tokenType) {
        Objects.requireNonNull(tokenType, "tokenType");
        return switch (tokenType) {
            case UNIT -> UNIT_FALLBACK;
            case MODULE -> MODULE_FALLBACK;
            case WILDCARD -> WILDCARD_FALLBACK;
            case FIELD -> FIELD_FALLBACK;
            default -> tokenType;
        };
    }

    /**
     * Returns the token modifiers whose colour a token of a type takes.
     *
     * @param tokenType token type from the server's legend
     * @param modifiers token modifiers from the server's legend
     * @return the modifiers with {@code static} added for {@code unit}, otherwise a copy of the modifiers
     * @throws NullPointerException if an argument or an element is {@code null}
     */
    @NotNull
    static @Unmodifiable List<String> colourModifiers(@NotNull final String tokenType,
                                                      @NotNull final List<String> modifiers) {
        Objects.requireNonNull(tokenType, "tokenType");
        Objects.requireNonNull(modifiers, "modifiers");
        if (!UNIT.equals(tokenType) || modifiers.contains(UNIT_MODIFIER)) {
            return List.copyOf(modifiers);
        }
        final List<String> result = new ArrayList<>(modifiers.size() + 1);
        result.addAll(modifiers);
        result.add(UNIT_MODIFIER);
        return List.copyOf(result);
    }
}
