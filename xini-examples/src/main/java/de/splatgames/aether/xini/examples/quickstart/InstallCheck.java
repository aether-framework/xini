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

// @formatter:off
// @start region="installProgram"
package de.splatgames.aether.xini.examples.quickstart;

import de.splatgames.aether.xini.Xini;
import org.jetbrains.annotations.NotNull;

/**
 * Prints the version of the XINI library on the class path.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class InstallCheck {

    /**
     * Not instantiated: the program runs from {@link #main}.
     */
    private InstallCheck() {
    }

    /**
     * Prints {@code XINI} and the version.
     *
     * @param args unused
     */
    public static void main(@NotNull final String[] args) {
        System.out.println("XINI " + Xini.version());
    }
}
// @end
// @formatter:on
