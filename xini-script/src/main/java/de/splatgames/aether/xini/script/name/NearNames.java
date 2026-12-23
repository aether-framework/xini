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
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Finds the name that an author most likely meant when a name does not exist.
 *
 * <p>The caller decides which names are candidates: only those that would be correct at the place of the mistake. The
 * search looks at a bounded number of them, so its cost never depends on the size of a file.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class NearNames {

    /**
     * Most candidates that one search compares.
     */
    public static final int MAX_CANDIDATES = 256;
    /**
     * Most changes that one report offers for a wrong name.
     */
    public static final int MAX_FIXES = 2;
    /**
     * Longest name for which one changed letter makes another name; it only matches without regard to case.
     */
    private static final int MAX_SHORT_NAME = 2;
    /**
     * Largest limit that {@link EditDistance#distance} takes.
     */
    private static final int MAX_DISTANCE = 256;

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
        final List<String> compared = comparable(name, candidates);
        final String best = EditDistance.bestMatch(name, compared);
        if (best == null) {
            return List.of();
        }
        final int limit = Math.min(Math.max(name.length(), 3) / 3, MAX_DISTANCE);
        final int distance = distance(name, best, limit);
        final Set<String> nearest = new LinkedHashSet<>();
        nearest.add(best);
        for (final String candidate : compared) {
            // beyond the limit only the same words in another order are close
            if (distance(name, candidate, limit) == distance
                    && (distance <= limit || EditDistance.bestMatch(name, List.of(candidate)) != null)) {
                nearest.add(candidate);
            }
        }
        return List.copyOf(nearest);
    }

    /**
     * Measures how far a candidate is from a name.
     *
     * @param name the wrong name
     * @param candidate the candidate
     * @param limit the largest distance of a typing mistake
     * @return zero for a name that differs in its case only, otherwise the distance, at most one more than the limit
     */
    private static int distance(@NotNull final String name, @NotNull final String candidate, final int limit) {
        return candidate.equalsIgnoreCase(name) ? 0 : EditDistance.distance(name, candidate, limit);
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
        return names.isEmpty() ? null : new Repair(question(names.getFirst()), changes(span, names));
    }

    /**
     * Builds a change for each text that can stand in place of a wrong name. Each is a guess, so a person has to
     * choose.
     *
     * @param span the span of the wrong name
     * @param texts the texts, equally likely
     * @return the changes; none for more than {@value #MAX_FIXES} texts, because each would most likely be wrong
     * @throws NullPointerException if an argument or a text is {@code null}
     */
    @NotNull
    public static List<Suggestion> changes(@NotNull final Span span, @NotNull final List<String> texts) {
        Objects.requireNonNull(span, "span");
        return texts.size() > MAX_FIXES ? List.of() : texts.stream().map(text ->
                TextFixes.likely("Change to `" + text + "`", TextEdit.replace(span, text))).toList();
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
