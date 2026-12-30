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

/**
 * Classifies module qualifiers that script code must reserve for host authorities.
 *
 * <p>Only exact single-part qualifiers are reserved. A dotted module name containing one of the reserved spellings
 * remains a named XINI module. Answers as {@link ReservedModules}, which has taken the place of this type.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
 */
@ApiStatus.Internal
@Deprecated(since = "0.2.0", forRemoval = true)
public final class ScriptModuleNames {
    /**
     * Prevents construction of the static helper.
     */
    private ScriptModuleNames() {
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
        return ReservedModules.isReserved(text);
    }
}
