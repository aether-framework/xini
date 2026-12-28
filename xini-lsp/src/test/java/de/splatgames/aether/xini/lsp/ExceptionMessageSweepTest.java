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
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that no exception of the server is built from the text of a document, which can hold a secret and which the
 * log or the client would then show.
 *
 * <p>The check reads the sources and looks at the arguments of every exception that they construct, string literals
 * left out.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class ExceptionMessageSweepTest {

    /**
     * The construction of an exception or error, up to its arguments.
     */
    @NotNull
    private static final Pattern THROWN = Pattern.compile("\\bnew\\s+[\\w.]*(?:Exception|Error)\\s*\\(");

    /**
     * A string or character literal.
     */
    @NotNull
    private static final Pattern LITERAL = Pattern.compile("\"(?:\\\\.|[^\"\\\\\n])*+\"|'(?:\\\\.|[^'\\\\\n])++'");

    /**
     * What gives the text of a document: the usual names of a variable and the methods that return text.
     */
    @NotNull
    private static final Pattern DOCUMENT_TEXT = Pattern.compile(
            "(?<![\\w.])(?:text|content|line|lexeme|source)\\b(?!\\s*\\()"
                    + "|\\.(?:asString|substring|subSequence|getText|lexeme|text)\\s*\\(");

    @Test
    @DisplayName("no exception of the server is given text of a document")
    void noExceptionCarriesDocumentText() throws IOException {
        final List<String> found = new ArrayList<>();
        final List<Path> sources;
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            sources = files.filter(file -> file.toString().endsWith(".java")).sorted().toList();
        }
        assertThat(sources).hasSizeGreaterThan(50);
        for (final Path file : sources) {
            final String code = LITERAL.matcher(Files.readString(file, StandardCharsets.UTF_8)).replaceAll("\"\"");
            final Matcher thrown = THROWN.matcher(code);
            while (thrown.find()) {
                final String arguments = arguments(code, thrown.end());
                if (DOCUMENT_TEXT.matcher(arguments).find()) {
                    found.add(file.getFileName() + ": " + arguments);
                }
            }
        }
        assertThat(found).isEmpty();
    }

    /**
     * Cuts out the arguments of a call.
     *
     * @param code the source without literals
     * @param start the character behind the opening parenthesis
     * @return the text up to the closing parenthesis
     */
    @NotNull
    private static String arguments(@NotNull final String code, final int start) {
        int open = 1;
        int at = start;
        while (at < code.length() && open > 0) {
            open += code.charAt(at) == '(' ? 1 : code.charAt(at) == ')' ? -1 : 0;
            at++;
        }
        return code.substring(start, Math.max(start, at - 1));
    }
}
