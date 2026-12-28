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

package de.splatgames.aether.xini.lsp.internal;

import de.splatgames.aether.xini.model.library.LibraryTexts;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads and writes the language version that {@code #[stable]} states, {@code major.minor}.
 *
 * <p>A version is kept as one number, its rank, which orders all versions. The rank of a version of XINI 1 is its minor
 * number, and every version of a later major ranks above all of them.
 *
 * <p>{@code de.splatgames.aether.xini.model.library.LibraryTexts} reads the stage mark of a module by the same rule.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class LibraryVersion {

    /**
     * Room for the minor numbers of one major.
     */
    private static final int MINORS = LibraryTexts.MINORS_PER_MAJOR;

    /**
     * A major number from 1 and a minor number, each of at most four digits.
     */
    @NotNull
    private static final Pattern FORM = Pattern.compile("([1-9][0-9]{0,3})\\.(0|[1-9][0-9]{0,3})");

    /**
     * Rejects instantiation.
     *
     * @throws AssertionError always
     */
    private LibraryVersion() {
        throw new AssertionError("no instances");
    }

    /**
     * Reads a version.
     *
     * @param version the text, or {@code null}
     * @return the rank, or {@code -1} when the text is no version
     */
    @Contract(pure = true)
    public static int rank(@Nullable final String version) {
        final Matcher matcher = FORM.matcher(Objects.requireNonNullElse(version, ""));
        return matcher.matches()
                ? (Integer.parseInt(matcher.group(1)) - 1) * MINORS + Integer.parseInt(matcher.group(2)) : -1;
    }

    /**
     * Writes the version of a rank.
     *
     * @param rank the rank
     * @return {@code major.minor}
     */
    @NotNull
    @Contract(pure = true)
    public static String text(@Range(from = 0, to = Integer.MAX_VALUE) final int rank) {
        return (rank / MINORS + 1) + "." + rank % MINORS;
    }
}
