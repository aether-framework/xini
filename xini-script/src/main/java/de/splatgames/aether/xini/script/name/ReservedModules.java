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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Classifies module qualifiers that script code must reserve for host authorities.
 *
 * <p>Only exact single-part qualifiers are reserved. A dotted module name containing one of the reserved spellings
 * remains a named XINI module.
 *
 * <p>Experimental: the modules of XINI share this type, which is why it is public. It is not meant for applications
 * and may change in a minor release.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public final class ReservedModules {
    /**
     * Name of the library module that every script sees without an include.
     */
    public static final String PRELUDE = "xini.prelude";

    /**
     * Prevents construction of the static helper.
     */
    private ReservedModules() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports whether a module qualifier cannot address a named XINI file from script code.
     *
     * @param text complete module qualifier text
     * @return whether the qualifier is reserved to the host
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isReserved(@NotNull final CharSequence text) {
        Objects.requireNonNull(text, "text");
        return "host".contentEquals(text) || "clock".contentEquals(text) || "random".contentEquals(text)
                || "env".contentEquals(text);
    }

    /**
     * Reports whether a module qualifier is the path of the library module that every script sees.
     *
     * @param text complete module qualifier text, its parts joined by dots
     * @return whether the text is exactly {@value #PRELUDE}
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isPrelude(@NotNull final CharSequence text) {
        return PRELUDE.contentEquals(Objects.requireNonNull(text, "text"));
    }
}
