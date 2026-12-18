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


package de.splatgames.aether.xini.cli.internal;

import de.splatgames.aether.xini.XiniDiagnostic;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.StringJoiner;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Names the files of one load as the user knows them.
 *
 * <p>The name of a diagnostic's file is taken from the full {@link XiniDiagnostic#resource() resource} the facade
 * loaded, never from the bounded presented name, which can be cut and shared by two files. The path is shown relative
 * to the working directory, with {@code /} on every platform, when it lies inside it and absolute otherwise; the
 * mapping is injective, so two files never get one name. The facade names a file by its real path, so a working
 * directory that is spelled through a symbolic link, or through a short name on Windows, is recognized by its real
 * path too.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FileNames {

    /**
     * Absolute working directory.
     */
    @NotNull
    private final Path working;

    /**
     * Real path of the working directory, or the directory itself when it cannot be read.
     */
    @NotNull
    private final Path realWorking;

    /**
     * Creates the namer of one load.
     *
     * @param working absolute working directory
     * @throws NullPointerException if {@code working} is {@code null}
     */
    FileNames(@NotNull final Path working) {
        this.working = Objects.requireNonNull(working, "working").toAbsolutePath().normalize();
        Path real;
        try {
            real = this.working.toRealPath();
        } catch (final IOException _) {
            real = this.working;
        }
        this.realWorking = real;
    }

    /**
     * Returns the name a diagnostic's file is shown and keyed by.
     *
     * @param diagnostic facade diagnostic
     * @return the shown path, or {@code null} for a diagnostic without a file
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     */
    @Nullable
    String name(@NotNull final XiniDiagnostic diagnostic) {
        final String resource = Objects.requireNonNull(diagnostic, "diagnostic").resource();
        if (resource == null) {
            return null;
        }
        final Path path;
        try {
            path = Path.of(resource).toAbsolutePath().normalize();
        } catch (final InvalidPathException _) {
            return resource;
        }
        if (path.startsWith(this.working) && !path.equals(this.working)) {
            return slashed(this.working.relativize(path));
        }
        if (path.startsWith(this.realWorking) && !path.equals(this.realWorking)) {
            return slashed(this.realWorking.relativize(path));
        }
        return path.toString();
    }

    /**
     * Writes a relative path with {@code /} between its segments, as every message and include does.
     *
     * @param relative relative path
     * @return the text of the path, the same on every platform
     */
    @NotNull
    static String slashed(@NotNull final Path relative) {
        final StringJoiner text = new StringJoiner("/");
        for (final Path segment : relative) {
            text.add(segment.toString());
        }
        return text.toString();
    }
}
