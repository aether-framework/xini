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

package de.splatgames.aether.xini.syntax.diagnostic;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Holds the help for a word before a key or section that is no modifier.
 *
 * <p>The parser puts the help on the diagnostic, and the summary of a shortened report repeats it. The text is fixed,
 * so it says nothing about the file it is shown for.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class ModifierHelp {

    /**
     * Shape of a line, for a word that stands for no particular modifier.
     */
    @NotNull
    public static final String LINE_SHAPE = "a line is `key = value`; only modifiers such as `read-only`, "
            + "`override` or `secret` stand before a key or section";

    /**
     * Prevents construction of the utility class.
     */
    private ModifierHelp() {
        throw new AssertionError("no instances");
    }
}
