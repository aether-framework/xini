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
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Views the non-local environment of a project, such as a dev container, WSL distribution or SSH host, in which the
 * IDE starts the language server.
 *
 * <p>Every path a method accepts or returns is spelled as the target environment spells it, for example
 * {@code /usr/bin/java} inside a Linux container, and never as a path of the machine that runs the IDE. The view
 * exists so that {@code XiniServerLocation} can decide the server command without the IntelliJ Platform; the
 * production implementation is {@code XiniEelEnvironment}. An implementation is used by one thread at a time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniServerLocation#remoteCommand(XiniTargetEnvironment, Path)
 */
interface XiniTargetEnvironment {

    /**
     * Returns the name of the environment used in messages.
     *
     * @return a human-readable environment name, such as the container or distribution name
     */
    @NotNull
    String name();

    /**
     * Tells whether the environment runs Windows, which decides the executable suffix and path syntax.
     *
     * @return {@code true} for a Windows environment, {@code false} for a POSIX environment
     */
    boolean windows();

    /**
     * Reads an environment variable of the target environment.
     *
     * @param name variable name
     * @return the value, or {@code null} when the variable is not set
     * @throws IOException if the environment cannot be queried
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    String variable(@NotNull String name) throws IOException;

    /**
     * Tests whether a path of the target environment names a regular file there.
     *
     * @param path absolute path in the target environment's syntax
     * @return {@code true} when the path names a regular file, {@code false} when it names nothing, a directory or a
     *         path the environment cannot parse
     * @throws IOException if the environment cannot be queried
     * @throws NullPointerException if {@code path} is {@code null}
     */
    boolean isRegularFile(@NotNull String path) throws IOException;

    /**
     * Looks an executable up on the {@code PATH} of the target environment.
     *
     * @param executable executable file name, such as {@code java} or {@code java.exe}
     * @return the absolute path of the first match in the target environment's syntax, or {@code null} when there is
     *         none
     * @throws IOException if the environment cannot be queried
     * @throws NullPointerException if {@code executable} is {@code null}
     */
    @Nullable
    String findExecutable(@NotNull String executable) throws IOException;

    /**
     * Makes a jar of the machine that runs the IDE available inside the target environment.
     *
     * @param localJar existing regular file on the machine that runs the IDE
     * @return the absolute path of the copy in the target environment's syntax
     * @throws IOException if the copy cannot be created
     * @throws NullPointerException if {@code localJar} is {@code null}
     */
    @NotNull
    String installServerJar(@NotNull Path localJar) throws IOException;

    /**
     * Reads the {@code release} file of the Java home that holds an executable of the environment.
     *
     * @param java absolute path of the executable in the target environment's syntax; links are followed
     * @return the text, or {@code null} when there is no such file that can be read
     * @throws IOException if the environment cannot be queried
     * @throws NullPointerException if {@code java} is {@code null}
     * @since 0.2.0
     */
    @Nullable
    String javaRelease(@NotNull String java) throws IOException;
}
