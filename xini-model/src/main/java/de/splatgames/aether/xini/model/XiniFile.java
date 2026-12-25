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

package de.splatgames.aether.xini.model;

import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.util.List;

/**
 * Describes one loaded file without exposing its syntax tree, text or framework identity.
 *
 * <p>The display name is the source name used by diagnostics. A native path exists only for a file-system image whose
 * identity the running JVM can represent. Included-from files are nearest first and the root has none. Implementations
 * are immutable and thread-safe; callers must not implement the interface.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface XiniFile {

    /**
     * Returns the diagnostic display name.
     *
     * @return the non-null display name
     */
    @NotNull
    @Contract(pure = true)
    String name();

    /**
     * Returns a native file-system path when representable.
     *
     * @return the path, or {@code null} for non-file origins
     */
    @Nullable
    @Contract(pure = true)
    Path path();

    /**
     * Reports whether the file is the root of its load.
     *
     * @return whether this is the root
     */
    @Contract(pure = true)
    boolean isRoot();

    /**
     * Returns the detected language level.
     *
     * @return the INI or XINI level
     */
    @NotNull
    @Contract(pure = true)
    XiniLevel level();

    /**
     * Returns the minor version of the XINI language that this file is written in.
     *
     * <p>{@code #xini 1} and {@code #xini 1.0} give zero, {@code #xini 1.1} gives one. An INI-level file has no
     * language version and gives zero.
     *
     * @return the minor version, never negative
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    @Contract(pure = true)
    int versionMinor();

    /**
     * Returns the valid {@code #module} name declared by this file exactly as written.
     *
     * <p>An INI-level file, a XINI-level file without a valid naming line, and a file with an unsupported version
     * return {@code null}. Within a successful load only the files of one module share a name. A failed load
     * remains inspectable and may expose the same name on other files too; callers must not use this accessor alone as
     * proof that a file belongs to a module.
     *
     * @return the exact module name, or {@code null} when the file is unnamed
     */
    @Nullable
    @Contract(pure = true)
    String module();

    /**
     * Returns the mode requested by the file's first {@code #scripts} header directive.
     *
     * <p>A malformed first directive leaves the request at {@link ScriptMode#DENY}; a later directive cannot replace
     * it. The result is also {@link ScriptMode#DENY} for an INI-level file, a silent header, a conditional directive,
     * and an unsupported XINI version. This fact does not include the host's grant.
     *
     * @return the explicit request, or {@code deny} when no request contributes
     */
    @NotNull
    @Contract(pure = true)
    ScriptMode requestedScriptMode();

    /**
     * Returns the script mode in effect for forms defined by this file.
     *
     * <p>The result is the stricter of {@link #requestedScriptMode()} and the host grant and is never more permissive
     * than either. Included files have their own effective modes; an include path never raises this value.
     *
     * @return the effective mode for this file
     */
    @NotNull
    @Contract(pure = true)
    ScriptMode scriptMode();

    /**
     * Returns the SHA-256 content digest in 64 lower-case hexadecimal characters.
     *
     * @return the content digest
     */
    @NotNull
    @Contract(pure = true)
    String contentHash();

    /**
     * Returns files whose directives reach this file, nearest first.
     *
     * @return the immutable includer list
     */
    @NotNull
    @Contract(pure = true)
    @Unmodifiable
    List<XiniFile> includedFrom();
}
