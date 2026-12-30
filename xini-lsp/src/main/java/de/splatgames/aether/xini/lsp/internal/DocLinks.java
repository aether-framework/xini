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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Finds the addresses of the declarations that a documentation comment names, such as {@code [List::push]}.
 *
 * <p>The text of a comment gives only the name. The address comes from the server, which knows the place of the
 * declaration, so no text can make a link to a place of its own choice.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see LibraryMarkdown
 * @see StrangerMarkdown
 */
@ApiStatus.Internal
@FunctionalInterface
public interface DocLinks {

    /**
     * Finds no address, so that every name is shown as code.
     */
    @NotNull
    DocLinks NONE = _ -> null;

    /**
     * An address that Markdown can hold between angle brackets, also inside a table.
     */
    @NotNull
    Pattern SAFE = Pattern.compile("[^\\s<>\\\\`|\\p{Cntrl}]++");

    /**
     * Finds the address of a declaration.
     *
     * @param name the name as the comment writes it, without its brackets
     * @return the address, or {@code null} when the name means no declaration
     */
    @Nullable
    String address(@NotNull final String name);

    /**
     * Writes the address of a place in a file, in the form that editors read: the line and the column behind a
     * {@code #L}, both counted from one.
     *
     * @param uri address of the file
     * @param line the line, counted from zero
     * @param column the UTF-16 column, counted from zero
     * @return the address
     * @throws NullPointerException if {@code uri} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    static String place(@NotNull final String uri, final int line, final int column) {
        return Objects.requireNonNull(uri, "uri") + "#L" + (line + 1) + ',' + (column + 1);
    }

    /**
     * Writes a name as code, and as a link when it means a declaration.
     *
     * @param name the name
     * @return Markdown
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    default String markdown(@NotNull final String name) {
        final String code = LibraryMarkdown.span(Objects.requireNonNull(name, "name"));
        final String address = this.address(name);
        return address == null || !SAFE.matcher(address).matches() ? code : "[" + code + "](<" + address + ">)";
    }
}
