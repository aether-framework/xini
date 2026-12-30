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
package de.splatgames.aether.xini.lsp;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that no message of the server is put together from parts unless somebody has read what the parts are: a
 * part that holds text of a document can hold a secret, which the log or the client would then show.
 *
 * <p>The check reads the sources. It looks at the arguments of every exception that they construct and at the value of
 * every variable that is named as a message is, with comments and the content of literals left out. It refuses any
 * argument that reads the text of a document, and any string that is put together, by {@code +}, {@code formatted},
 * {@code format}, {@code concat} or {@code join}, unless the expression is listed in {@link #REVIEWED}. A message
 * that names a code, a number, a name of the language or an address is listed; a message with text of a document is
 * repaired instead.
 *
 * <p>Methods that return an exception or a message without being a constructor or a named variable are not seen.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class ExceptionMessageSweepTest {

    /**
     * The expressions that put a message together and have been read, with blanks and line ends as single blanks.
     */
    @NotNull
    private static final Set<String> REVIEWED = Set.of(
            // the address of a library file of this product
            "\"carriage return in \" + part.resource().canonical()",
            // two offsets
            "\"no part of a text: \" + start + \", \" + length",
            // the refusal of a rename, shown to the person who typed the new name: that name and the first line of a
            // diagnostic, which never shows a secret
            "\"With `\" + newName + \"` there would be an error here: \" "
                    + "+ diagnostic.message().toPlainString().lines().findFirst().orElse(\"\")");

    /**
     * The construction of an exception or error, up to its arguments.
     */
    @NotNull
    private static final Pattern THROWN = Pattern.compile("\\bnew\\s+[\\w.]*(?:Exception|Error)\\s*\\(");

    /**
     * The declaration of a variable that is named as a message is, up to its value.
     */
    @NotNull
    private static final Pattern MESSAGE = Pattern.compile(
            "\\bString\\s+\\w*(?i:message|reason|detail|problem|refusal|failure)\\w*\\s*=(?!=)");

    /**
     * A comment, a text block or a string or character literal.
     */
    @NotNull
    private static final Pattern NOT_CODE = Pattern.compile("//[^\n]*+|/\\*(?s:.*?)\\*/"
            + "|\"\"\"(?s:(?:\\\\.|[^\\\\])*?)\"\"\"|\"(?:\\\\.|[^\"\\\\\n])*+\"|'(?:\\\\.|[^'\\\\\n])++'");

    /**
     * What gives the text of a document: the usual names of a variable and the methods that return text.
     */
    @NotNull
    private static final Pattern DOCUMENT_TEXT = Pattern.compile(
            "(?<![\\w.])(?:text|content|line|lexeme|source)\\b(?!\\s*\\()"
                    + "|\\.(?:asString|substring|subSequence|getText|lexeme|text)\\s*\\(");

    /**
     * What puts a string together, in code whose literals are blanked.
     */
    @NotNull
    private static final Pattern PUT_TOGETHER = Pattern.compile(
            "\"_*\"\\s*\\+|\\+\\s*\"_*\"|\\.(?:formatted|concat)\\s*\\(|\\bString\\.(?:format|join)\\s*\\(");

    @Test
    @DisplayName("no message of the server is put together without having been read, and none reads a document")
    void noExceptionCarriesDocumentText() throws IOException {
        final List<String> found = new ArrayList<>();
        final Set<String> unused = new LinkedHashSet<>(REVIEWED);
        final List<Path> sources;
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            sources = files.filter(file -> file.toString().endsWith(".java")).sorted().toList();
        }
        assertThat(sources).hasSizeGreaterThan(50);
        for (final Path file : sources) {
            for (final String expression : suspects(Files.readString(file, StandardCharsets.UTF_8))) {
                if (!unused.remove(expression) && !REVIEWED.contains(expression)) {
                    found.add(file.getFileName() + ": " + expression);
                }
            }
        }
        assertThat(found).isEmpty();
        assertThat(unused).as("reviewed messages that are gone").isEmpty();
    }

    @Test
    @DisplayName("the check sees every way of putting a message together, and nothing in comments and literals")
    void seesEveryWay() {
        final String source = """
                class Canary {
                    // new IllegalStateException("in a comment " + value)
                    String quoted = \"""
                            new IllegalStateException("in a text block " + value)
                            \""";
                    void throwing(String value, Key key) {
                        throw new IllegalArgumentException("bad value " + value);
                        throw new RpcException(INVALID_PARAMS, "unknown key " + key.name());
                        throw new IllegalStateException("bad %s".formatted(value));
                        throw new IllegalStateException(String.format("bad %s", value));
                        final String message = "bad " + value;
                        throw new IllegalStateException(text);
                        throw new IllegalStateException("fixed");
                        throw new IllegalStateException(value);
                    }
                }
                """;

        assertThat(suspects(source)).containsExactly(
                "\"bad value \" + value",
                "INVALID_PARAMS, \"unknown key \" + key.name()",
                "\"bad %s\".formatted(value)",
                "String.format(\"bad %s\", value)",
                "text",
                "\"bad \" + value");
    }

    /**
     * Finds the expressions of a source that the check refuses unless they are listed.
     *
     * @param source the source
     * @return the arguments of the exceptions and then the values of the message variables, as written, with blanks and
     *         line ends as single blanks
     */
    @NotNull
    private static List<String> suspects(@NotNull final String source) {
        final String code = blanked(source);
        final List<String> found = new ArrayList<>();
        final Matcher thrown = THROWN.matcher(code);
        while (thrown.find()) {
            final int end = end(code, thrown.end(), ')');
            final String arguments = code.substring(thrown.end(), end);
            if (DOCUMENT_TEXT.matcher(arguments).find() || PUT_TOGETHER.matcher(arguments).find()) {
                found.add(written(source, thrown.end(), end));
            }
        }
        final Matcher message = MESSAGE.matcher(code);
        while (message.find()) {
            final int end = end(code, message.end(), ';');
            if (PUT_TOGETHER.matcher(code.substring(message.end(), end)).find()) {
                found.add(written(source, message.end(), end));
            }
        }
        return found;
    }

    /**
     * Blanks the comments and the content of the literals of a source, so that offsets stay as they are.
     *
     * @param source the source
     * @return the code, in which a literal keeps its quotes and holds underscores
     */
    @NotNull
    private static String blanked(@NotNull final String source) {
        return NOT_CODE.matcher(source).replaceAll(found -> {
            final String part = found.group();
            if (part.startsWith("/")) {
                return " ".repeat(part.length());
            }
            return part.charAt(0) + "_".repeat(part.length() - 2) + part.charAt(0);
        });
    }

    /**
     * Returns a part of a source as one line.
     *
     * @param source the source
     * @param start the start of the part
     * @param end the end of the part
     * @return the part with each run of blanks and line ends as one blank
     */
    @NotNull
    private static String written(@NotNull final String source, final int start, final int end) {
        return source.substring(start, end).strip().replaceAll("\\s+", " ");
    }

    /**
     * Finds where an expression ends.
     *
     * @param code the source without literals
     * @param start the start of the expression
     * @param close the character that ends it: the closing parenthesis of a call or the semicolon of a statement
     * @return the offset of that character outside every bracket that the expression opens
     */
    private static int end(@NotNull final String code, final int start, final char close) {
        int open = 0;
        int at = start;
        while (at < code.length()) {
            final char next = code.charAt(at);
            if (next == close && open == 0) {
                break;
            }
            open += "([{".indexOf(next) >= 0 ? 1 : ")]}".indexOf(next) >= 0 ? -1 : 0;
            at++;
        }
        return at;
    }
}
