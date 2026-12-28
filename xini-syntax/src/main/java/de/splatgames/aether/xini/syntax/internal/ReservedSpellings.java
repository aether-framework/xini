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

package de.splatgames.aether.xini.syntax.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * The words that scripts reserve without giving them a keyword of their own.
 *
 * <p>These two lists are the only place where the words are written. The reports of the parser and the set of
 * reserved words of the kinds both read them, so a word added here is reserved everywhere at once.
 *
 * <p>The type is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class ReservedSpellings {

    /**
     * Words held back for a later language version, in language-reference order.
     */
    @NotNull
    public static final List<String> LATER = List.of(
            "trait", "where", "dyn", "mod", "static", "macro", "hook", "on", "action", "priv", "crate");

    /**
     * Words of other languages that are answered with guidance, in language-reference order.
     */
    @NotNull
    public static final List<String> GUIDING = List.of(
            "null", "nil", "var", "val", "new", "class", "interface", "void", "ref", "move",
            "unsafe", "byte", "short", "async", "await", "yield", "try", "catch", "throw");

    /**
     * Prevents construction of the stateless namespace.
     */
    private ReservedSpellings() {
        throw new AssertionError("no instances");
    }
}
