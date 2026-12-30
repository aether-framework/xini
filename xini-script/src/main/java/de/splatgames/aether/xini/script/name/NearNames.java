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

import de.splatgames.aether.nodes.diagnostic.EditDistance;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Finds the name that an author most likely meant when a name does not exist.
 *
 * <p>The caller decides which names are candidates: only those that would be correct at the place of the mistake. The
 * search looks at a bounded number of them, so its cost never depends on the size of a file.
 *
 * <p>Experimental: the modules of XINI share this type, which is why it is public. It is not meant for applications
 * and may change in a minor release.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public final class NearNames {

    /**
     * Most candidates that one search compares.
     */
    public static final int MAX_CANDIDATES = 256;
    /**
     * Longest name for which one changed letter makes another name; it only matches without regard to case.
     */
    private static final int MAX_SHORT_NAME = 2;
    /**
     * Prevents construction of the static helper.
     */
    private NearNames() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds the candidate that is closest to a wrong name.
     *
     * <p>Among equally close candidates the first one wins. A candidate that equals the name is passed over, because
     * it would not repair anything.
     *
     * @param name the wrong name, normalised
     * @param candidates the names that are correct there, the most likely ones first; at most
     *         {@value #MAX_CANDIDATES} of them are looked at
     * @return the closest candidate, or {@code null} when none is close
     * @throws NullPointerException if an argument or a candidate is {@code null}
     */
    @Nullable
    public static String closest(@NotNull final String name, @NotNull final Iterable<String> candidates) {
        return EditDistance.bestMatch(name, comparable(name, candidates));
    }

    /**
     * Lists the candidates that can be a wrong name with a typing mistake.
     *
     * @param name the wrong name
     * @param candidates the names that are correct there
     * @return those that differ from the name and are not too short for a mistake, from the first
     *         {@value #MAX_CANDIDATES}; empty for an empty name
     * @throws NullPointerException if an argument or a candidate is {@code null}
     */
    @NotNull
    private static List<String> comparable(@NotNull final String name, @NotNull final Iterable<String> candidates) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(candidates, "candidates");
        if (name.isEmpty()) {
            return List.of();
        }
        final List<String> compared = new ArrayList<>();
        int seen = 0;
        for (final String candidate : candidates) {
            if (seen == MAX_CANDIDATES) {
                break;
            }
            seen++;
            final boolean brief = Math.min(name.length(), candidate.length()) <= MAX_SHORT_NAME;
            if (!candidate.equals(name) && (!brief || candidate.equalsIgnoreCase(name))) {
                compared.add(candidate);
            }
        }
        return compared;
    }

    /**
     * Writes the help that offers a name.
     *
     * @param name the name to offer, spelled as the author has to write it
     * @return the question
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    public static String question(@NotNull final String name) {
        return "did you mean `" + Objects.requireNonNull(name, "name") + "`?";
    }

    /**
     * Finds the candidates that are equally close to a wrong name, none of them closer than another.
     *
     * @param name the wrong name, normalised
     * @param candidates the names that are correct there, the most likely ones first; at most
     *         {@value #MAX_CANDIDATES} of them are looked at
     * @return the closest candidates in their order, the one of {@link #closest(String, Iterable)} first; empty when
     *         none is close
     * @throws NullPointerException if an argument or a candidate is {@code null}
     */
    @NotNull
    public static List<String> nearest(@NotNull final String name, @NotNull final Iterable<String> candidates) {
        return TextFixes.nearest(name, comparable(name, candidates));
    }

    /**
     * Offers names in place of a wrong one.
     *
     * @param span the span of the wrong name
     * @param names the names to offer, equally likely and spelled as the author has to write them
     * @return the question and the changes of the name, or {@code null} without a name
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static Repair repair(@NotNull final Span span, @NotNull final List<String> names) {
        return names.isEmpty() ? null : new Repair(question(names.getFirst()), TextFixes.changes(span, names));
    }

    /**
     * Offers the closest candidates in place of a wrong name.
     *
     * @param span the span of the wrong name
     * @param name the wrong name, normalised
     * @param candidates the names that are correct there, the most likely ones first
     * @return the question and the changes of the name, or {@code null} when no candidate is close
     * @throws NullPointerException if an argument or a candidate is {@code null}
     * @see #nearest(String, Iterable)
     */
    @Nullable
    public static Repair closest(@NotNull final Span span, @NotNull final String name,
                                 @NotNull final Iterable<String> candidates) {
        return repair(span, nearest(name, candidates));
    }
}
