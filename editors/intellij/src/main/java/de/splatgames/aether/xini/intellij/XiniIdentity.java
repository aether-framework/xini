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

/**
 * Collects the identity values of the XINI plugin in one place.
 *
 * <p>The corresponding literals in {@code plugin.xml} and {@code build.gradle.kts} name the same values; a test reads
 * {@code plugin.xml} and compares them with these constants. The constants are immutable and safe to read from any
 * thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniClientDescriptor
 */
final class XiniIdentity {

    /**
     * Plugin identifier, equal to the {@code <id>} of {@code plugin.xml}.
     */
    @NotNull
    static final String PLUGIN_ID = "de.splatgames.aether.xini.intellij";

    /**
     * Name shown for the file type and in the Language Services widget.
     */
    @NotNull
    static final String DISPLAY_NAME = "XINI";

    /**
     * File extension claimed by default.
     */
    @NotNull
    static final String FILE_EXTENSION = "xini";

    /**
     * Language Server Protocol language identifier sent for every served file, including associated {@code .ini}
     * files.
     */
    @NotNull
    static final String LANGUAGE_ID = "xini";

    /**
     * File name of the bundled executable language-server jar; the build renames the copy to this name.
     */
    @NotNull
    static final String SERVER_JAR_NAME = "xini-lsp-all.jar";

    /**
     * Directory containing the server below the plugin installation directory, outside the plugin class path.
     */
    @NotNull
    static final String SERVER_DIRECTORY = "server";

    /**
     * Environment variable that overrides the bundled language-server jar.
     */
    @NotNull
    static final String SERVER_JAR_VARIABLE = "XINI_SERVER_JAR";

    /**
     * Environment variable that overrides the IDE runtime used to launch the server.
     */
    @NotNull
    static final String JAVA_HOME_VARIABLE = "XINI_JAVA_HOME";

    /**
     * Prevents construction of the constants holder.
     */
    private XiniIdentity() {
    }
}
