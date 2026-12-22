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

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.LevelDetection;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies public diagnostic ownership across every physical and embedded corpus input.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CorpusPrimaryCodesTest {

    /**
     * Bounded fixture depth, two levels above the measured maximum of six path elements below the corpus root.
     */
    private static final int MAX_WALK_DEPTH = 8;

    /**
     * Canonical opening and closing header pair preceding one corpus input.
     */
    @NotNull
    private static final Pattern CORPUS_HEADER = Pattern.compile("(?m)^===\\n([^\\n]+)\\n(?::[^\\n]*\\n)*===\\n");

    @ParameterizedTest(name = "{0}")
    @MethodSource("inputs")
    @DisplayName("corpus inputs expose only XINI primary codes and no frontend defects")
    void inputsUsePublicCodesWithoutBugs(@NotNull final String name,
                                         @NotNull final String text,
                                         @NotNull final XiniProfile profile) {
        final SourceText source = SourceText.of(name, text);
        final SourceUnit unit = SourceUnit.standalone(source);
        final LevelDetection detection = XiniLanguage.detectLevel(source, null, name);
        for (final SyntaxLimits limits : List.of(SyntaxLimits.defaults(), SyntaxLimits.strict())) {
            final XiniParseOptions options = XiniParseOptions.defaults().withProfile(profile).withLimits(limits)
                    .forVersion(detection);
            final XiniParse parse = XiniLanguage.of(detection.level(), options).parse(unit);
            final String description = name + " under " + profile.id() + " and " + limits;

            SyntaxChecks.primaryCodes(description, parse.diagnostics());
            assertThat(parse.diagnostics()).as(description)
                    .noneMatch(diagnostic -> diagnostic.severity() == Severity.BUG);
        }
    }

    /**
     * Finds every physical source and every embedded case input through one sorted bounded corpus walk.
     *
     * @return sorted input descriptions, exact texts and applicable profiles
     */
    @NotNull
    private static Stream<Arguments> inputs() {
        final Path root = ConformanceLayout.resolved();
        final List<Arguments> result = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(root, MAX_WALK_DEPTH)) {
            final List<Path> files = paths.filter(Files::isRegularFile)
                    .filter(CorpusPrimaryCodesTest::isInput)
                    .sorted(Comparator.comparing(Path::toString))
                    .toList();
            for (final Path file : files) {
                if (file.getFileName().toString().endsWith(".corpus")) {
                    result.addAll(corpusInputs(file, root));
                } else {
                    final String text = readInput(file);
                    for (final XiniProfile profile : profilesFor(file, root)) {
                        result.add(Arguments.of(file.toString(), text, profile));
                    }
                }
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot walk conformance inputs below " + root, exception);
        }
        return result.stream();
    }

    /**
     * Extracts the case inputs from one committed corpus file.
     *
     * @param file corpus file with canonical delimiters
     * @param root conformance corpus root
     * @return case names, exact inputs and applicable profiles
     */
    @NotNull
    private static List<Arguments> corpusInputs(@NotNull final Path file, @NotNull final Path root) {
        final String corpus = readInput(file);
        final Matcher headers = CORPUS_HEADER.matcher(corpus);
        final List<Arguments> result = new ArrayList<>();
        while (headers.find()) {
            final int inputStart = headers.end();
            final int inputEnd = corpus.indexOf("\n---\n", inputStart);
            final int nextHeader = corpus.indexOf("\n===\n", inputStart);
            if (inputEnd < 0 || (nextHeader >= 0 && nextHeader < inputEnd)) {
                throw new IllegalArgumentException("missing corpus expectation separator in " + file);
            }
            final String name = headers.group(1);
            final String input = corpus.substring(inputStart, inputEnd);
            for (final XiniProfile profile : profilesFor(file, root)) {
                result.add(Arguments.of(file + "/" + name, input, profile));
            }
        }
        return result;
    }

    /**
     * Reads a physical source or corpus fixture with replacement for malformed source-byte coverage.
     *
     * @param file fixture to decode
     * @return decoded fixture text
     */
    @NotNull
    private static String readInput(@NotNull final Path file) {
        try {
            // Replacement decoding keeps intentionally malformed byte fixtures in the ownership sweep.
            return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read conformance input " + file, exception);
        }
    }

    /**
     * Selects the INI profiles under which a conformance group is read.
     *
     * @param file input file below the corpus root
     * @param root conformance corpus root
     * @return every profile for the matrix, otherwise the one profile of the group
     */
    @NotNull
    @Unmodifiable
    private static List<XiniProfile> profilesFor(@NotNull final Path file, @NotNull final Path root) {
        final Path relative = root.relativize(file);
        if (relative.getNameCount() == 0) {
            return List.of(XiniProfile.INI_1);
        }
        return switch (relative.getName(0).toString()) {
            case "profile-configparser" -> List.of(XiniProfile.CONFIGPARSER);
            case "profile-windows" -> List.of(XiniProfile.WINDOWS);
            case "profile-matrix" -> List.of(XiniProfile.values());
            default -> List.of(XiniProfile.INI_1);
        };
    }

    /**
     * Recognizes the lower-case physical and embedded source forms used by committed conformance inputs.
     *
     * @param file candidate path
     * @return whether the path names an INI, XINI or corpus source
     */
    private static boolean isInput(@NotNull final Path file) {
        final String name = file.getFileName().toString();
        return name.endsWith(".ini") || name.endsWith(".xini") || name.endsWith(".corpus");
    }
}
