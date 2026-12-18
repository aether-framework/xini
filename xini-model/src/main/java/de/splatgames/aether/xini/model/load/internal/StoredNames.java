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

package de.splatgames.aether.xini.model.load.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Reads the names under which the parts of a path are stored, without following a link.
 *
 * <p>The identity of a file behind a link carries the names of the link target. It can differ from a correct request
 * by case alone, as with a link {@code config} to {@code releases/Config}. Only the directory entries the request
 * itself passes through tell whether the request is misspelt, so they decide. Whatever cannot be read proves nothing.
 *
 * <p>The methods access the file system. They are called after the texts alone have shown a difference in case, or
 * once for a class-path location, and never for an include whose spelling agrees.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SpellingVerdict
 */
@ApiStatus.Internal
public final class StoredNames {

    /**
     * Number of directory entries between two cancellation checks.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Prevents construction of the static helper.
     *
     * @throws AssertionError always
     */
    private StoredNames() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the correct spelling of an include request that is proven to differ from the stored names by case.
     *
     * <p>A target outside the file system has no links, and its identity is the stored name. For a file the directory
     * entries named by the request are compared, and they must lead to the target. The file system is asked only when
     * request and identity differ by case.
     *
     * @param request the request of the include
     * @param includer the identity of the file that holds the include
     * @param target the identity found for the request
     * @param cancellation the cooperative cancellation
     * @return the request as the stored names spell it, or {@code null} when no difference in case is proven
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    public static String correction(@NotNull final String request, @NotNull final ResourceId includer,
                                    @NotNull final ResourceId target, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(includer, "includer");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(cancellation, "cancellation");
        if (SpellingVerdict.of(request, target) != SpellingVerdict.CASE) {
            return null;
        }
        if (!"file".equals(target.scheme())) {
            return SpellingVerdict.actualSpelling(request, target);
        }
        final Path file = target.toPath();
        final Path requested = requestedPath(request, includer);
        if (file == null || requested == null) {
            return null;
        }
        final int count = SpellingVerdict.nameCount(request);
        final List<String> names = tail(requested, count, cancellation);
        if (names == null) {
            return null;
        }
        final String stored = String.join("/", names);
        if (SpellingVerdict.ofPath(request, stored) != SpellingVerdict.CASE) {
            return null;
        }
        try {
            final Path entry = above(requested, count).resolve(stored);
            return Files.isSameFile(entry, file) ? SpellingVerdict.withNames(request, names) : null;
        } catch (final IOException ignored) {
            // Entries that cannot be tied to the loaded file say nothing about the request.
            return null;
        }
    }

    /**
     * Returns the stored spelling of the last names of a path.
     *
     * <p>The real path answers for an existing file. Where it fails, the directories are listed: a resolver or a class
     * loader that ignores case by itself may accept a name the file system does not know.
     *
     * @param path the absolute path without {@code .} and {@code ..} segments
     * @param count the positive number of trailing names
     * @param cancellation the cooperative cancellation
     * @return the stored names in path order, or {@code null} when they cannot be determined
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    static @Unmodifiable List<String> tail(@NotNull final Path path, final int count,
                                           @NotNull final Cancellation cancellation) {
        final int total = path.getNameCount();
        if (path.getRoot() == null || count < 1 || total < count) {
            return null;
        }
        final List<String> names = new ArrayList<>(count);
        try {
            final Path real = path.toRealPath(LinkOption.NOFOLLOW_LINKS);
            if (real.getNameCount() != total) {
                return null;
            }
            for (int index = total - count; index < total; index++) {
                names.add(real.getName(index).toString());
            }
            return List.copyOf(names);
        } catch (final IOException ignored) {
            // The path does not exist in this spelling; the directory entries may know another one.
        }
        Path directory = above(path, count);
        for (int index = total - count; index < total; index++) {
            final String name = entry(directory, path.getName(index).toString(), cancellation);
            if (name == null) {
                return null;
            }
            names.add(name);
            directory = directory.resolve(name);
        }
        return List.copyOf(names);
    }

    /**
     * Finds the directory entry a name stands for.
     *
     * <p>An entry that is equal up to the Unicode normal form wins. Otherwise exactly one entry must be equal when
     * case is ignored, because two of them leave open which one is meant.
     *
     * @param directory the directory to list
     * @param name the requested name
     * @param cancellation the cooperative cancellation
     * @return the stored name, or {@code null} when none or several fit or the directory cannot be listed
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    private static String entry(@NotNull final Path directory, @NotNull final String name,
                                @NotNull final Cancellation cancellation) {
        final String wanted = Normalizer.normalize(name, Normalizer.Form.NFC);
        String candidate = null;
        boolean ambiguous = false;
        int inspected = 0;
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
            for (final Path path : entries) {
                if ((inspected & (CANCELLATION_INTERVAL - 1)) == 0) {
                    cancellation.checkCancelled();
                }
                inspected++;
                final String stored = path.getFileName().toString();
                final String composed = Normalizer.normalize(stored, Normalizer.Form.NFC);
                if (composed.equals(wanted)) {
                    return stored;
                }
                if (composed.equalsIgnoreCase(wanted)) {
                    ambiguous = candidate != null;
                    candidate = stored;
                }
            }
        } catch (final IOException | DirectoryIteratorException ignored) {
            return null;
        }
        return ambiguous ? null : candidate;
    }

    /**
     * Returns the directory above the last names of a path.
     *
     * @param path the absolute path
     * @param count the number of trailing names, at most the number of names of the path
     * @return the directory, the root when no name is left
     */
    @NotNull
    private static Path above(@NotNull final Path path, final int count) {
        Path directory = path;
        for (int index = 0; index < count; index++) {
            directory = Objects.requireNonNull(directory.getParent(), "directory above the names");
        }
        return directory;
    }

    /**
     * Returns the path a request names before any link is followed.
     *
     * @param request the request of the include
     * @param includer the identity of the file that holds the include
     * @return the absolute normalized path, or {@code null} when the request names none
     */
    @Nullable
    private static Path requestedPath(@NotNull final String request, @NotNull final ResourceId includer) {
        try {
            final Path file = includer.toPath();
            final Path directory = file == null ? null : file.getParent();
            final Path requested = directory == null ? Path.of(request) : directory.resolve(request);
            return requested.isAbsolute() ? requested.normalize() : null;
        } catch (final InvalidPathException ignored) {
            return null;
        }
    }
}
