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

import de.splatgames.aether.nodes.source.ResourceId;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Classifies how the spelling of a request relates to the spelling under which the resource was found.
 *
 * <p>A file system that ignores case accepts a request that another one refuses. The verdict makes that difference
 * visible without asking for the platform or the file system: it compares only the text of the request with the text of
 * the identity the resolver returned. Both sides are normalized lexically first. A backslash is a separator, empty and
 * {@code .} segments disappear, {@code ..} removes the segment before it, and a leading drive segment is left out
 * because its case never matters.
 *
 * <p>A relative request says nothing about the directories above it, so its names are compared with the same number of
 * trailing names of the identity. An absolute request names the whole path and needs the same number of names; another
 * number means that the resolver maps the path to a place of its own.
 *
 * <p>The identity of a file behind a link carries the names of the link target. {@link #CASE} therefore does not prove
 * for a file that the request is misspelt; {@link StoredNames} looks at the names the request passes through.
 *
 * <p>The work is linear in the two texts. Unicode normalization runs only for a name that differs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResourceId
 */
@ApiStatus.Internal
public enum SpellingVerdict {

    /**
     * Every compared name is identical.
     */
    EXACT,

    /**
     * The names differ only in their Unicode normal form.
     */
    NORM,

    /**
     * The names differ in case, and possibly in their Unicode normal form too.
     */
    CASE,

    /**
     * The names are not comparable or differ otherwise, for example because a link was followed.
     */
    OTHER;

    /**
     * Compares a request with the identity found for it.
     *
     * @param request the request in any accepted spelling
     * @param identity the identity returned by the resolver
     * @return the verdict; {@link #OTHER} for an identity that is not hierarchical and for a request without a name
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static SpellingVerdict of(@NotNull final String request, @NotNull final ResourceId identity) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(identity, "identity");
        return identity.isHierarchical() ? ofPath(request, path(identity)) : OTHER;
    }

    /**
     * Compares a request with a found path that uses either separator.
     *
     * @param request the request in any accepted spelling
     * @param foundPath the path under which the resource is stored
     * @return the verdict
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    static SpellingVerdict ofPath(@NotNull final String request, @NotNull final String foundPath) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(foundPath, "foundPath");
        final Spelling asked = Spelling.of(request);
        final List<String> names = asked.names();
        final List<String> found = Spelling.of(foundPath).names();
        final int above = found.size() - names.size();
        if (names.isEmpty() || above < 0 || (asked.absolute() && above != 0)) {
            return OTHER;
        }
        SpellingVerdict verdict = EXACT;
        for (int index = 0; index < names.size(); index++) {
            final String name = names.get(index);
            final String stored = found.get(above + index);
            if (name.equals(stored)) {
                continue;
            }
            final String composedName = Normalizer.normalize(name, Normalizer.Form.NFC);
            final String composedStored = Normalizer.normalize(stored, Normalizer.Form.NFC);
            if (!composedName.equalsIgnoreCase(composedStored)) {
                return OTHER;
            }
            if (!composedName.equals(composedStored)) {
                verdict = CASE;
            } else if (verdict == EXACT) {
                verdict = NORM;
            }
        }
        return verdict;
    }

    /**
     * Returns the request with its names replaced by the ones of the identity.
     *
     * <p>The part that carries no stored name keeps its meaning: a leading slash, a drive and leading {@code ..}
     * segments stay. Separators become {@code /}.
     *
     * @param request the request whose verdict is {@link #CASE}
     * @param identity the identity returned by the resolver
     * @return the request as the stored names spell it
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the verdict of the two arguments is not {@link #CASE}
     */
    @NotNull
    @Contract(pure = true)
    public static String actualSpelling(@NotNull final String request, @NotNull final ResourceId identity) {
        if (of(request, identity) != CASE) {
            throw new IllegalArgumentException("the request does not differ from the identity only by case");
        }
        final List<String> found = Spelling.of(path(identity)).names();
        return withNames(request, found.subList(found.size() - nameCount(request), found.size()));
    }

    /**
     * Counts the names of a request that take part in a comparison.
     *
     * @param request the request in any accepted spelling
     * @return the number of names after normalization, without a drive and leading {@code ..} segments
     */
    @Contract(pure = true)
    static int nameCount(@NotNull final String request) {
        return Spelling.of(request).names().size();
    }

    /**
     * Returns the request with other names behind its leading slash, drive or {@code ..} segments.
     *
     * @param request the request in any accepted spelling
     * @param names the names in path order
     * @return the request with the given names
     */
    @NotNull
    @Contract(pure = true)
    static String withNames(@NotNull final String request, @NotNull final List<String> names) {
        return Spelling.of(request).prefix() + String.join("/", names);
    }

    /**
     * Returns the path of a hierarchical identity without its scheme and authority.
     *
     * <p>An authority names a host, not a directory, and takes no part in the comparison.
     *
     * @param identity the hierarchical identity
     * @return the path, empty when the identity consists of an authority only
     */
    @NotNull
    private static String path(@NotNull final ResourceId identity) {
        final String rest = identity.canonical().substring(identity.scheme().length() + 1);
        if (!rest.startsWith("//")) {
            return rest;
        }
        final int slash = rest.indexOf('/', 2);
        return slash < 0 ? "" : rest.substring(slash);
    }

    /**
     * Holds the lexically normalized form of one path.
     *
     * @param prefix the text before the first name: a slash, a drive or leading {@code ..} segments, possibly empty
     * @param absolute whether the path starts at a root
     * @param names the remaining names in path order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Spelling(@NotNull String prefix, boolean absolute, @NotNull @Unmodifiable List<String> names) {

        /**
         * Normalizes one path.
         *
         * @param path the path with either separator
         * @return the normalized form
         */
        @NotNull
        private static Spelling of(@NotNull final String path) {
            final String slashed = path.replace('\\', '/');
            final boolean rooted = slashed.startsWith("/");
            final List<String> names = new ArrayList<>();
            String drive = "";
            int above = 0;
            boolean first = true;
            for (final String segment : slashed.split("/", -1)) {
                if (segment.isEmpty()) {
                    continue;
                }
                if (first && isDrive(segment)) {
                    drive = segment;
                } else if ("..".equals(segment)) {
                    if (names.isEmpty()) {
                        above++;
                    } else {
                        names.removeLast();
                    }
                } else if (!".".equals(segment)) {
                    names.add(segment);
                }
                first = false;
            }
            final boolean absolute = rooted || !drive.isEmpty();
            final String prefix = absolute
                    ? (rooted ? "/" : "") + (drive.isEmpty() ? "" : drive + "/")
                    : "../".repeat(above);
            return new Spelling(prefix, absolute, List.copyOf(names));
        }

        /**
         * Reports whether a segment is an ASCII letter followed by a colon.
         *
         * @param segment the non-empty segment
         * @return {@code true} for a drive
         */
        private static boolean isDrive(@NotNull final String segment) {
            if (segment.length() != 2 || segment.charAt(1) != ':') {
                return false;
            }
            final char letter = segment.charAt(0);
            return (letter >= 'a' && letter <= 'z') || (letter >= 'A' && letter <= 'Z');
        }
    }
}
