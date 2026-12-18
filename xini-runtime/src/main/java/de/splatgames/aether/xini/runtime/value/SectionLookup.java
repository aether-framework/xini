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

package de.splatgames.aether.xini.runtime.value;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Looks up the members of a section by name while a script runs.
 *
 * <p>The four methods back the built-in methods {@code keys}, {@code sections}, {@code has} and {@code get} of a
 * {@link SectionRef}. Paths are absolute; the built-in resolves the relative text of the script against the section
 * before it asks. Every call records what it read, so a kept value depends on it: a path that names a key is recorded
 * as that path, a path that names nothing as the nearest section above it that exists, and a listing as the path of
 * the listed section.
 *
 * <p>Names are not secret. {@link #has} and the two listings answer for a {@code secret} key like for any other and
 * charge nothing; the built-in charges for them. Only {@link #get} reads a value, with every rule of a read: its
 * charge, the trap of a cycle, of a file whose scripts do not run and of a secret read by a body that is not secret.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SectionRef
 */
@ApiStatus.Experimental
public interface SectionLookup {

    /**
     * Returns the names of the keys directly in a section, and records the section.
     *
     * @param context active evaluation context
     * @param section absolute path of the section
     * @return names in the file order of the effective configuration, without functions and checks; empty for a path
     *         that names no section
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    List<String> keys(@NotNull final ExecutionContext context, @NotNull final XiniPath section);

    /**
     * Returns the names of the sections directly below a section, and records the section.
     *
     * @param context active evaluation context
     * @param section absolute path of the section
     * @return names of the direct sub-sections; empty for a path that names no section
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    List<String> sections(@NotNull final ExecutionContext context, @NotNull final XiniPath section);

    /**
     * Reports whether a path names a key with a value that can be read, and records the path.
     *
     * <p>A data or computed key counts, whether it is secret or not, and nothing is evaluated. A function, a section
     * and a path that names nothing do not count.
     *
     * @param context active evaluation context
     * @param path absolute path
     * @return {@code true} if the path names a readable key
     * @throws NullPointerException if an argument is {@code null}
     */
    boolean has(@NotNull final ExecutionContext context, @NotNull final XiniPath path);

    /**
     * Reads the value of the key a path names, and records the path.
     *
     * <p>A computed key is evaluated as for a static read, with the same charge and traps.
     *
     * @param context active evaluation context
     * @param path absolute path
     * @return the real value, or {@code null} when the path names no readable key or the key has no value
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.xini.runtime.diagnostic.XiniTrap if the read cycles, the key's file does not run
     *         scripts or a body that is not secret reads a secret key
     */
    @Nullable
    XiniValue get(@NotNull final ExecutionContext context, @NotNull final XiniPath path);
}
