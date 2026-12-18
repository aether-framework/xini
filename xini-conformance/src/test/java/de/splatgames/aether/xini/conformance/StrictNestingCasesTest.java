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


package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.xini.syntax.SyntaxLimits;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Ties the cases that are named after the strict limits to the number of the strict limit set, so that a change of
 * that number shows here and not as a case that quietly tests another depth.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StrictNestingCasesTest {

    /**
     * The nesting limit that a case sets for the host.
     */
    @NotNull
    private static final Pattern NESTING = Pattern.compile("\"nesting\"\\s*:\\s*(\\d+)");

    @Test
    @DisplayName("the strict nesting cases set the limit of the strict preset and nest to it and one beyond")
    void strictCasesFollowTheStrictPreset() throws IOException {
        final int strict = SyntaxLimits.strict().maxNesting();
        final Path root = ConformanceLayout.resolved().resolve("limits/max-nesting");
        final Path at = root.resolve("script-expression-strict-at-limit");
        final Path over = root.resolve("script-expression-strict-over");

        assertAll(
                () -> assertThat(limit(at)).as("limit of the at-limit case").isEqualTo(strict),
                () -> assertThat(limit(over)).as("limit of the over case").isEqualTo(strict),
                () -> assertThat(parentheses(at)).as("parentheses at the limit").isEqualTo(strict - 1),
                () -> assertThat(parentheses(over)).as("parentheses over the limit").isEqualTo(strict));
    }

    /**
     * Reads the nesting limit of a case.
     *
     * @param directory the case directory
     * @return the limit
     * @throws IOException if the manifest cannot be read
     */
    private static int limit(@NotNull final Path directory) throws IOException {
        final Matcher matcher = NESTING.matcher(Files.readString(directory.resolve(ConformanceLayout.MANIFEST),
                StandardCharsets.UTF_8));
        assertThat(matcher.find()).as("a nesting limit in %s", directory).isTrue();
        return Integer.parseInt(matcher.group(1));
    }

    /**
     * Counts the opening parentheses of the input of a case.
     *
     * @param directory the case directory
     * @return the number of {@code (}
     * @throws IOException if the input cannot be read
     */
    private static int parentheses(@NotNull final Path directory) throws IOException {
        return (int) Files.readString(directory.resolve("input.xini"), StandardCharsets.UTF_8).chars()
                .filter(character -> character == '(').count();
    }
}
