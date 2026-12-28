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
import de.splatgames.aether.xini.model.library.LibraryModules;
import de.splatgames.aether.xini.model.library.LibraryTexts;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.Set;

/**
 * The meaning of an include request that starts with a prefix, as a file at language version 1.1 reads it.
 *
 * <p>A prefix is an ASCII letter followed by at least one letter or digit and a colon. A request with one letter before
 * the colon is a drive and one that starts with a digit is a path; neither is a prefixed request. Prefixed requests are
 * classified before path validation, and their rest is never read as a file-system path.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public sealed interface PrefixedRequest {

    /**
     * Classifies one decoded include request.
     *
     * @param written the request as written, after escapes are decoded
     * @param prefixes the prefixes the host registered
     * @return the classification, or {@code null} when the request has no prefix
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    static PrefixedRequest classify(@NotNull final String written, @NotNull final Set<String> prefixes) {
        Objects.requireNonNull(written, "written");
        Objects.requireNonNull(prefixes, "prefixes");
        final int colon = prefixEnd(written);
        if (colon < 0) {
            return null;
        }
        final String prefix = written.substring(0, colon);
        final String rest = written.substring(colon + 1);
        if (prefix.equalsIgnoreCase(LibraryModules.SCHEME)) {
            return library(prefix, rest, written);
        }
        if (prefixes.contains(prefix)) {
            return new Host(prefix, rest);
        }
        final String help;
        if (!prefix.equals(lower(prefix))) {
            help = "include prefixes are lower case";
        } else if (rest.startsWith("//")) {
            help = "include requests are not URLs";
        } else {
            help = "an include names a relative path, or `xini:` and a module of the standard library";
        }
        return new UnknownPrefix(prefix, help);
    }

    /**
     * Returns the position of the colon that ends a prefix.
     *
     * @param written the request
     * @return the index of the colon, or {@code -1} when the request has no prefix
     */
    private static int prefixEnd(@NotNull final String written) {
        if (written.isEmpty() || !isLetter(written.charAt(0))) {
            return -1;
        }
        int index = 1;
        while (index < written.length() && (isLetter(written.charAt(index)) || isDigit(written.charAt(index)))) {
            index++;
        }
        return index >= 2 && index < written.length() && written.charAt(index) == ':' ? index : -1;
    }

    /**
     * Classifies a request whose prefix is {@code xini} in some case.
     *
     * @param prefix the prefix as written
     * @param rest the text after the colon
     * @param written the whole request
     * @return the classification
     */
    @NotNull
    private static PrefixedRequest library(@NotNull final String prefix, @NotNull final String rest,
                                           @NotNull final String written) {
        if (!prefix.equals(LibraryModules.SCHEME)) {
            return new Malformed(written, null);
        }
        if (isModuleId(rest)) {
            if (LibraryModules.isIncludable(rest)) {
                return new Module(rest);
            }
            if (LibraryModules.isAlwaysLoaded(rest)) {
                return new AlwaysLoaded(rest);
            }
            return new UnknownModule(rest);
        }
        final int slash = rest.indexOf('/');
        if (slash > 0) {
            final String module = rest.substring(0, slash);
            if (isModuleId(module) && isModuleId(rest.replace('/', '_'))
                    && (LibraryModules.isIncludable(module) || LibraryModules.isAlwaysLoaded(module))
                    && LibraryTexts.find(ResourceId.parse(written)) != null) {
                return new Malformed(written, module);
            }
        }
        return new Malformed(written, null);
    }

    /**
     * Reports whether a text is a module id: a lower-case letter, then lower-case letters, digits and underscores.
     *
     * @param text candidate
     * @return {@code true} for a module id
     */
    private static boolean isModuleId(@NotNull final String text) {
        if (text.isEmpty() || text.charAt(0) < 'a' || text.charAt(0) > 'z') {
            return false;
        }
        for (int index = 1; index < text.length(); index++) {
            final char c = text.charAt(index);
            if (!(c >= 'a' && c <= 'z' || isDigit(c) || c == '_')) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether a character is an ASCII letter.
     *
     * @param c character
     * @return {@code true} for {@code A}-{@code Z} and {@code a}-{@code z}
     */
    private static boolean isLetter(final char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
    }

    /**
     * Reports whether a character is an ASCII digit.
     *
     * @param c character
     * @return {@code true} for {@code 0}-{@code 9}
     */
    private static boolean isDigit(final char c) {
        return c >= '0' && c <= '9';
    }

    /**
     * Writes ASCII letters in lower case.
     *
     * @param text text to convert
     * @return the text with ASCII upper-case letters replaced
     */
    @NotNull
    private static String lower(@NotNull final String text) {
        final StringBuilder result = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            final char c = text.charAt(index);
            result.append(c >= 'A' && c <= 'Z' ? (char) (c + ('a' - 'A')) : c);
        }
        return result.toString();
    }

    /**
     * A module of the standard library that a file includes.
     *
     * @param id the module id
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Internal
    record Module(@NotNull String id) implements PrefixedRequest {
    }

    /**
     * A module of the standard library that every file sees already, so the include does nothing.
     *
     * @param id the module id
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Internal
    record AlwaysLoaded(@NotNull String id) implements PrefixedRequest {
    }

    /**
     * A well-formed module id that names no module of the standard library.
     *
     * @param id the module id
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Internal
    record UnknownModule(@NotNull String id) implements PrefixedRequest {
    }

    /**
     * A request with the prefix {@code xini} in some case that is not a module id in lower case.
     *
     * @param request the whole request
     * @param module the module whose part the request names, or {@code null}
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Internal
    record Malformed(@NotNull String request, @Nullable String module) implements PrefixedRequest {
    }

    /**
     * A request below a prefix the host registered.
     *
     * @param prefix the prefix
     * @param rest the text after the colon
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Internal
    record Host(@NotNull String prefix, @NotNull String rest) implements PrefixedRequest {
    }

    /**
     * A prefix the host has not registered.
     *
     * @param prefix the prefix as written
     * @param help the help line that fits the prefix
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Internal
    record UnknownPrefix(@NotNull String prefix, @NotNull String help) implements PrefixedRequest {
    }
}
