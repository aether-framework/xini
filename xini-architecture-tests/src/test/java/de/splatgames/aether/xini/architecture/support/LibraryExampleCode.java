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
package de.splatgames.aether.xini.architecture.support;

import de.splatgames.aether.xini.architecture.support.LibraryDeclarations.Kind;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Tells what the code of an example calls, so that a key, a comment or a call of another type of the same name does
 * not count as a use.
 *
 * <p>Only functions, methods and constants are decided here. A type or an enum is named in a type position, a pattern
 * or a literal, which a search of the text cannot tell from a word in a comment, so those are left out.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class LibraryExampleCode {

    /**
     * Key line: modifiers, the name, an optional type and the equals sign. What follows is code.
     */
    private static final Pattern KEY = Pattern.compile(
            "\\s*(?:[a-z]+\\s+)*[A-Za-z_][A-Za-z0-9_.]*(?:\\s*:\\s*[^=(]+?)?\\s*=(?!=)\\s*(.*)");

    /**
     * Keeps the class from being instantiated.
     */
    private LibraryExampleCode() {
    }

    /**
     * Cuts the code out of an example: no comments, no directives, no section headers and no key names.
     *
     * @param text the example as a file
     * @return the code, one line per line of the file
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    public static String of(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final StringBuilder code = new StringBuilder();
        for (final String written : text.split("\n")) {
            final String line = withoutComment(written).strip();
            if (!line.isEmpty() && !line.startsWith("[")) {
                final var key = KEY.matcher(line);
                code.append(key.matches() ? key.group(1) : line).append('\n');
            }
        }
        return code.toString();
    }

    /**
     * Tells whether code calls a declaration.
     *
     * @param kind kind of the declaration
     * @param id id of the declaration, as {@code prelude.min}, {@code List.push}, {@code clock::now}; a function of a
     *        module that is written in XINI may be called with the path {@code xini.checks::ordered}
     * @param code the code of an example, as {@link #of(String)} returns it
     * @return whether it holds a call of a function or a method of that name, or the constant behind {@code ::}
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean uses(@NotNull final Kind kind, @NotNull final String id, @NotNull final String code) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(code, "code");
        final String name = id.substring(Math.max(id.lastIndexOf('.'), id.lastIndexOf(':')) + 1);
        final String call = Pattern.quote(name) + "\\s*(?:<[^()]*>)?\\s*\\(";
        final String pattern = switch (kind) {
            case FUNCTION -> id.contains("::")
                    ? "(?<![\\w.:])(?:xini\\.)?" + Pattern.quote(id.substring(0, id.indexOf("::"))) + "::" + call
                    : "(?<![\\w.:])" + call;
            case METHOD -> "\\.\\s*" + call;
            case CONSTANT -> "::" + Pattern.quote(name) + "(?!\\w)";
            default -> null;
        };
        return pattern == null || Pattern.compile(pattern).matcher(code).find();
    }

    /**
     * Cuts a comment off a line, unless its mark is inside a text.
     *
     * @param line the line
     * @return the line before its comment
     */
    @NotNull
    private static String withoutComment(@NotNull final String line) {
        boolean text = false;
        for (int index = 0; index < line.length(); index++) {
            final char unit = line.charAt(index);
            if (unit == '\\' && text) {
                index++;
            } else if (unit == '"') {
                text = !text;
            } else if (unit == '#' && !text) {
                return line.substring(0, index);
            }
        }
        return line;
    }
}
