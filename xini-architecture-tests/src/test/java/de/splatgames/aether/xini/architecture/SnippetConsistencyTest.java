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

package de.splatgames.aether.xini.architecture;

import de.splatgames.aether.xini.architecture.support.Findings;
import de.splatgames.aether.xini.architecture.support.Repository;
import de.splatgames.aether.xini.architecture.support.SyntheticRepository;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that JavaDoc code examples are inline snippets that match a compiled region of the examples module.
 *
 * <!-- @formatter:off -->
 * <p>IDEs render inline snippets but cannot resolve external snippet classes from another module, so published
 * sources show every example inline as {@code {@snippet lang=java id=<region> : ...}}. The inline code must equal the
 * <!-- @formatter:on -->
 * region of the same name in {@code xini-examples}, where it compiles. Documentation comments inside a region
 * are not part of the comparison, because an inline snippet cannot contain a comment terminator; blank-line runs are
 * collapsed and the common indentation is removed on both sides.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SnippetConsistencyTest {

    /**
     * The module whose main sources hold the compiled snippet regions.
     */
    private static final String EXAMPLES = "xini-examples";

    /**
     * Modules whose sources are not published documentation.
     */
    private static final List<String> SKIPPED = List.of(
            EXAMPLES, "xini-architecture-tests", "xini-conformance");

    /**
     * A region start marker in an examples source.
     */
    private static final Pattern REGION_START = Pattern.compile("^\\s*// @start region=\"?([A-Za-z0-9_-]+)\"?\\s*$");

    /**
     * A region end marker, optionally naming the region.
     */
    private static final Pattern REGION_END = Pattern.compile("^\\s*// @end(?:\\s+region=\"?[A-Za-z0-9_-]+\"?)?\\s*$");

    /**
     * A documentation-comment line inside a region.
     */
    private static final Pattern DOC_LINE = Pattern.compile("^\\s*(?:/\\*\\*.*|\\*.*|\\*/)\\s*$");

    /**
     * The opening line of an inline snippet with its region id.
     */
    private static final Pattern INLINE_START =
            Pattern.compile("\\{@snippet\\s+lang=java\\s+id=([A-Za-z0-9_-]+)\\s*:\\s*$");

    /**
     * Any snippet tag.
     */
    private static final Pattern ANY_SNIPPET = Pattern.compile("\\{@snippet\\b");

    /**
     * The comment prefix of a JavaDoc line.
     */
    private static final Pattern COMMENT_PREFIX = Pattern.compile("^\\s*\\* ?");

    /**
     * Required spelling of a snippet or region name.
     */
    private static final Pattern CAMEL_CASE = Pattern.compile("[a-z][A-Za-z0-9]*");

    @Test
    @DisplayName("every JavaDoc example is an inline snippet equal to its compiled region")
    void inlineSnippetsMatchCompiledRegions() {
        assertThat(findViolations(Repository.current())).as("snippet violations").isEmpty();
    }

    /**
     * Finds inline snippets without a matching region, snippets that differ from their region, and snippet tags that
     * an IDE cannot render.
     *
     * @param repository repository to inspect
     * @return sorted immutable finding list
     * @throws NullPointerException if {@code repository} is {@code null}
     * @throws UncheckedIOException if reading a source fails
     */
    @NotNull
    static List<String> findViolations(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final Findings findings = Findings.create();
        final Map<String, List<String>> regions = new TreeMap<>();
        if (repository.existingModules().contains(EXAMPLES)) {
            final Path examples = repository.moduleDirectory(EXAMPLES).resolve("src/main/java");
            for (final Path file : repository.walk(examples, SnippetConsistencyTest::isJava)) {
                collectRegions(repository, file, regions, findings);
            }
        }
        for (final String module : repository.existingModules()) {
            if (SKIPPED.contains(module)) {
                continue;
            }
            final Path sources = repository.moduleDirectory(module).resolve("src/main/java");
            for (final Path file : repository.walk(sources, SnippetConsistencyTest::isJava)) {
                checkSource(repository, file, regions, findings);
            }
        }
        return findings.list();
    }

    /**
     * Reports whether a path names a Java source.
     *
     * @param file candidate path
     * @return {@code true} for a {@code .java} file
     */
    private static boolean isJava(@NotNull final Path file) {
        return file.getFileName().toString().endsWith(".java");
    }

    /**
     * Reads a source as lines.
     *
     * @param file source file
     * @return the lines without terminators
     * @throws UncheckedIOException if reading fails
     */
    @NotNull
    private static List<String> lines(@NotNull final Path file) {
        try {
            return List.of(Files.readString(file, StandardCharsets.UTF_8).split("\n", -1));
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + file, exception);
        }
    }

    /**
     * Collects the normalized regions of one examples source.
     *
     * @param repository owning repository
     * @param file examples source
     * @param regions destination map from region name to normalized lines
     * @param findings destination findings for duplicate or unterminated regions
     * @throws UncheckedIOException if reading fails
     */
    private static void collectRegions(@NotNull final Repository repository, @NotNull final Path file,
                                       @NotNull final Map<String, List<String>> regions,
                                       @NotNull final Findings findings) {
        final List<String> lines = lines(file);
        boolean formatterOff = false;
        int lastOffLine = 0;
        int index = 0;
        while (index < lines.size()) {
            final int marker = formatterMarker(lines.get(index));
            if (marker > 0) {
                formatterOff = true;
                lastOffLine = index + 1;
            } else if (marker < 0) {
                formatterOff = false;
            }
            final Matcher start = REGION_START.matcher(lines.get(index));
            if (!start.matches()) {
                index++;
                continue;
            }
            final String name = start.group(1);
            final int startLine = index + 1;
            boolean formatted = formatterOff;
            final List<String> body = new ArrayList<>();
            index++;
            while (index < lines.size() && !REGION_END.matcher(lines.get(index)).matches()) {
                final String line = lines.get(index);
                final int bodyMarker = formatterMarker(line);
                if (bodyMarker > 0) {
                    formatterOff = true;
                    lastOffLine = index + 1;
                } else if (bodyMarker < 0) {
                    formatterOff = false;
                }
                formatted &= formatterOff;
                if (!DOC_LINE.matcher(line).matches()) {
                    body.add(line);
                }
                index++;
            }
            if (index == lines.size()) {
                findings.add(repository.relative(file), startLine, "region " + name + " has no @end");
                addUnclosedFormatter(repository, file, formatterOff, lastOffLine, findings);
                return;
            }
            final int endMarker = formatterMarker(lines.get(index));
            if (endMarker > 0) {
                formatterOff = true;
                lastOffLine = index + 1;
            } else if (endMarker < 0) {
                formatterOff = false;
            }
            formatted &= formatterOff;
            if (!CAMEL_CASE.matcher(name).matches()) {
                findings.add(repository.relative(file), startLine, "region " + name + " is not named in camelCase");
            }
            if (!formatted) {
                findings.add(repository.relative(file), startLine,
                        "region " + name + " is not between @formatter:off and @formatter:on");
            }
            if (regions.putIfAbsent(name, normalize(body)) != null) {
                findings.add(repository.relative(file), startLine, "region " + name + " is declared twice");
            }
            index++;
        }
        addUnclosedFormatter(repository, file, formatterOff, lastOffLine, findings);
    }

    /**
     * Checks every snippet tag of one published source.
     *
     * @param repository owning repository
     * @param file published source
     * @param regions normalized regions by name
     * @param findings destination findings
     * @throws UncheckedIOException if reading fails
     */
    private static void checkSource(@NotNull final Repository repository, @NotNull final Path file,
                                    @NotNull final Map<String, List<String>> regions,
                                    @NotNull final Findings findings) {
        final List<String> lines = lines(file);
        boolean formatterOff = false;
        int lastOffLine = 0;
        int index = 0;
        while (index < lines.size()) {
            final String line = lines.get(index);
            final int marker = formatterMarker(line);
            if (marker > 0) {
                formatterOff = true;
                lastOffLine = index + 1;
            } else if (marker < 0) {
                formatterOff = false;
            }
            final Matcher inline = INLINE_START.matcher(line);
            if (!inline.find()) {
                if (ANY_SNIPPET.matcher(line).find() && !line.contains("{@code {@snippet")) {
                    findings.add(repository.relative(file), index + 1L,
                            "snippet is not an inline snippet with lang=java and a region id");
                }
                index++;
                continue;
            }
            final String name = inline.group(1);
            final int startLine = index + 1;
            boolean formatted = formatterOff;
            final List<String> body = new ArrayList<>();
            int depth = 0;
            index++;
            while (index < lines.size()) {
                final String sourceLine = lines.get(index);
                final int bodyMarker = formatterMarker(sourceLine);
                if (bodyMarker > 0) {
                    formatterOff = true;
                    lastOffLine = index + 1;
                } else if (bodyMarker < 0) {
                    formatterOff = false;
                }
                formatted &= formatterOff;
                final String content = COMMENT_PREFIX.matcher(sourceLine).replaceFirst("");
                if (depth == 0 && content.strip().equals("}")) {
                    break;
                }
                depth += braceBalance(content);
                body.add(content);
                index++;
            }
            if (index == lines.size()) {
                findings.add(repository.relative(file), startLine, "inline snippet " + name + " is not closed");
                addUnclosedFormatter(repository, file, formatterOff, lastOffLine, findings);
                return;
            }
            formatted &= formatterOff;
            if (!CAMEL_CASE.matcher(name).matches()) {
                findings.add(repository.relative(file), startLine,
                        "inline snippet " + name + " is not named in camelCase");
            }
            if (!formatted) {
                findings.add(repository.relative(file), startLine,
                        "inline snippet " + name + " is not between @formatter:off and @formatter:on");
            }
            final List<String> region = regions.get(name);
            if (region == null) {
                findings.add(repository.relative(file), startLine,
                        "inline snippet " + name + " has no compiled region in " + EXAMPLES);
            } else if (!region.equals(normalize(body))) {
                findings.add(repository.relative(file), startLine,
                        "inline snippet " + name + " differs from its compiled region in " + EXAMPLES);
            }
            index++;
        }
        addUnclosedFormatter(repository, file, formatterOff, lastOffLine, findings);
    }

    /**
     * Returns the formatter marker that occurs last in a formatter comment on a line.
     *
     * @param line source line
     * @return {@code 1} for off, {@code -1} for on, or {@code 0} for no marker
     */
    private static int formatterMarker(@NotNull final String line) {
        final String stripped = line.stripLeading();
        if (stripped.startsWith("//")) {
            return markerInComment(stripped.substring(2));
        }
        if (!stripped.startsWith("*")) {
            return 0;
        }
        final String content = stripped.substring(1).stripLeading();
        if (!content.startsWith("<!--") || !content.endsWith("-->")) {
            return 0;
        }
        return markerInComment(content);
    }

    /**
     * Returns the formatter marker that occurs last in one comment body.
     *
     * @param comment comment body to inspect
     * @return {@code 1} for off, {@code -1} for on, or {@code 0} for no marker
     */
    private static int markerInComment(@NotNull final String comment) {
        final int off = comment.lastIndexOf("@formatter:off");
        final int on = comment.lastIndexOf("@formatter:on");
        if (off < 0 && on < 0) {
            return 0;
        }
        return off > on ? 1 : -1;
    }

    /**
     * Reports a formatter-off marker that remains active at end of file.
     *
     * @param repository owning repository
     * @param file source file
     * @param formatterOff whether formatting remains disabled
     * @param lastOffLine line of the active off marker
     * @param findings destination findings
     */
    private static void addUnclosedFormatter(@NotNull final Repository repository, @NotNull final Path file,
                                             final boolean formatterOff, final int lastOffLine,
                                             @NotNull final Findings findings) {
        if (formatterOff) {
            findings.add(repository.relative(file), lastOffLine,
                    "@formatter:off is not followed by @formatter:on");
        }
    }

    /**
     * Returns the difference between opening and closing braces in one line.
     *
     * @param line code line
     * @return opening minus closing braces
     */
    private static int braceBalance(@NotNull final String line) {
        int balance = 0;
        for (int index = 0; index < line.length(); index++) {
            final char character = line.charAt(index);
            if (character == '{') {
                balance++;
            } else if (character == '}') {
                balance--;
            }
        }
        return balance;
    }

    /**
     * Collapses blank-line runs, trims outer blank lines, strips trailing spaces and removes the common indentation.
     *
     * @param lines raw code lines
     * @return normalized immutable lines
     */
    @NotNull
    private static List<String> normalize(@NotNull final List<String> lines) {
        final List<String> collapsed = new ArrayList<>();
        for (final String line : lines) {
            final String stripped = line.stripTrailing();
            if (stripped.isEmpty() && (collapsed.isEmpty() || collapsed.getLast().isEmpty())) {
                continue;
            }
            collapsed.add(stripped);
        }
        while (!collapsed.isEmpty() && collapsed.getLast().isEmpty()) {
            collapsed.removeLast();
        }
        int indent = Integer.MAX_VALUE;
        for (final String line : collapsed) {
            if (!line.isEmpty()) {
                indent = Math.min(indent, line.length() - line.stripLeading().length());
            }
        }
        final List<String> result = new ArrayList<>(collapsed.size());
        for (final String line : collapsed) {
            result.add(line.isEmpty() ? line : line.substring(indent));
        }
        return List.copyOf(result);
    }

    /**
     * Verifies the checker against isolated repository trees.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class CheckerItself {

        /**
         * Test-owned directory for synthetic repositories.
         */
        @TempDir
        @NotNull
        Path directory;

        @Test
        @DisplayName("accepts an inline snippet equal to its region apart from documentation comments")
        void acceptsMatchingSnippet() {
            final Repository repository = repositoryWith("""
                    /**
                     * Summary.
                     *
                     * <!-- @formatter:off -->
                     * {@snippet lang=java id=demo :
                     * int value = 1;
                     *
                     * if (value > 0) {
                     *     value++;
                     * }
                     * }
                     * <!-- @formatter:on -->
                     */
                    class A { }
                    """);

            assertThat(findViolations(repository)).isEmpty();
        }

        @Test
        @DisplayName("reports an inline snippet that differs from its region")
        void reportsDifferentSnippet() {
            final Repository repository = repositoryWith("""
                    /**
                     * <!-- @formatter:off -->
                     * {@snippet lang=java id=demo :
                     * int value = 2;
                     * }
                     * <!-- @formatter:on -->
                     */
                    class A { }
                    """);

            assertThat(findViolations(repository)).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:3: "
                            + "inline snippet demo differs from its compiled region in xini-examples");
        }

        @Test
        @DisplayName("reports an inline snippet without a compiled region")
        void reportsUnknownRegion() {
            final Repository repository = repositoryWith("""
                    /**
                     * <!-- @formatter:off -->
                     * {@snippet lang=java id=missing :
                     * int value = 1;
                     * }
                     * <!-- @formatter:on -->
                     */
                    class A { }
                    """);

            assertThat(findViolations(repository)).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:3: "
                            + "inline snippet missing has no compiled region in xini-examples");
        }

        @Test
        @DisplayName("reports an external snippet an IDE cannot render")
        void reportsExternalSnippet() {
            final Repository repository = repositoryWith("""
                    /**
                     * {@snippet class=p.Examples region=demo}
                     */
                    class A { }
                    """);

            assertThat(findViolations(repository)).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: "
                            + "snippet is not an inline snippet with lang=java and a region id");
        }

        @Test
        @DisplayName("hyphenated region and snippet names are recognized and reported")
        void reportsHyphenatedNames() {
            final Repository repository = repositoryWithSources("""
                    // @formatter:off
                    // @start region="demo-one"
                    int value = 1;
                    // @end
                    // @formatter:on
                    """, "xini-syntax", """
                    /**
                     * <!-- @formatter:off -->
                     * {@snippet lang=java id=demo-one :
                     * int value = 1;
                     * }
                     * <!-- @formatter:on -->
                     */
                    class A { }
                    """);

            assertThat(findViolations(repository)).containsExactly(
                    "xini-examples/src/main/java/de/splatgames/aether/xini/examples/Examples.java:2: "
                            + "region demo-one is not named in camelCase",
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:3: "
                            + "inline snippet demo-one is not named in camelCase");
        }

        @Test
        @DisplayName("reports an inline snippet outside formatter markers")
        void reportsSnippetOutsideFormatterMarkers() {
            final Repository repository = repositoryWith("""
                    /**
                     * {@snippet lang=java id=demo :
                     * int value = 1;
                     *
                     * if (value > 0) {
                     *     value++;
                     * }
                     * }
                     */
                    class A { }
                    """);

            assertThat(findViolations(repository)).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: "
                            + "inline snippet demo is not between @formatter:off and @formatter:on");
        }

        @Test
        @DisplayName("reports a compiled region outside formatter markers")
        void reportsRegionOutsideFormatterMarkers() {
            final Repository repository = repositoryWithSources("""
                    // @start region="demo"
                    int value = 1;
                    // @end
                    """, "xini-syntax", """
                    /**
                     * <!-- @formatter:off -->
                     * {@snippet lang=java id=demo :
                     * int value = 1;
                     * }
                     * <!-- @formatter:on -->
                     */
                    class A { }
                    """);

            assertThat(findViolations(repository)).containsExactly(
                    "xini-examples/src/main/java/de/splatgames/aether/xini/examples/Examples.java:1: "
                            + "region demo is not between @formatter:off and @formatter:on");
        }

        @Test
        @DisplayName("reports a formatter-off marker left active at end of file")
        void reportsFormatterLeftOff() {
            final Repository repository = repositoryWith("""
                    /**
                     * <!-- @formatter:off -->
                     * {@snippet lang=java id=demo :
                     * int value = 1;
                     *
                     * if (value > 0) {
                     *     value++;
                     * }
                     * }
                     */
                    class A { }
                    """);

            assertThat(findViolations(repository)).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: "
                            + "@formatter:off is not followed by @formatter:on");
        }

        @Test
        @DisplayName("formatter marker text in strings or prose does not change formatter state")
        void ignoresFormatterMarkerTextOutsideComments() {
            final Repository repository = repositoryWith("""
                    /**
                     * The text @formatter:on describes an IDE marker.
                     */
                    final class A {
                        String marker = "@formatter:off";
                    }
                    """);

            assertThat(findViolations(repository)).isEmpty();
        }

        @Test
        @DisplayName("the last formatter marker on a line determines the region state")
        void acceptsFormatterOffAsLastMarkerOnLine() {
            final Repository repository = repositoryWithSources("""
                    // @formatter:on // @formatter:off
                    // @start region="demo"
                    int value = 1;

                    if (value > 0) {
                        value++;
                    }
                    // @end
                    // @formatter:on
                    """, "xini-syntax", """
                    /**
                     * <!-- @formatter:off -->
                     * {@snippet lang=java id=demo :
                     * int value = 1;
                     *
                     * if (value > 0) {
                     *     value++;
                     * }
                     * }
                     * <!-- @formatter:on -->
                     */
                    class A { }
                    """);

            assertThat(findViolations(repository)).isEmpty();
        }

        @Test
        @DisplayName("an unterminated region also reports a formatter marker left active")
        void reportsUnclosedFormatterWithUnterminatedRegion() {
            final Repository repository = repositoryWithSources("""
                    // @formatter:off
                    // @start region="demo"
                    int value = 1;
                    """, "xini-conformance", "");

            assertThat(findViolations(repository)).containsExactly(
                    "xini-examples/src/main/java/de/splatgames/aether/xini/examples/Examples.java:1: "
                            + "@formatter:off is not followed by @formatter:on",
                    "xini-examples/src/main/java/de/splatgames/aether/xini/examples/Examples.java:2: "
                            + "region demo has no @end");
        }

        @Test
        @DisplayName("an unclosed snippet also reports a formatter marker left active")
        void reportsUnclosedFormatterWithUnterminatedSnippet() {
            final Repository repository = repositoryWith("""
                    /**
                     * <!-- @formatter:off -->
                     * {@snippet lang=java id=demo :
                     * int value = 1;
                     */
                    class A { }
                    """);

            assertThat(findViolations(repository)).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: "
                            + "@formatter:off is not followed by @formatter:on",
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:3: "
                            + "inline snippet demo is not closed");
        }

        @Test
        @DisplayName("a region requires formatting to remain off through its end")
        void reportsRegionWhenFormatterIsEnabledBeforeItsEnd() {
            final Repository repository = repositoryWithSources("""
                    // @formatter:off
                    // @start region="demo"
                    int value = 1;
                    // @formatter:on
                    // @end
                    """, "xini-conformance", "");

            assertThat(findViolations(repository)).containsExactly(
                    "xini-examples/src/main/java/de/splatgames/aether/xini/examples/Examples.java:2: "
                            + "region demo is not between @formatter:off and @formatter:on");
        }

        @Test
        @DisplayName("a snippet requires formatting to remain off through its closing brace")
        void reportsSnippetWhenFormatterIsEnabledBeforeItsClosingBrace() {
            final Repository repository = repositoryWith("""
                    /**
                     * <!-- @formatter:off -->
                     * {@snippet lang=java id=demo :
                     * int value = 1;
                     * <!-- @formatter:on -->
                     * }
                     */
                    class A { }
                    """);

            assertThat(findViolations(repository)).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:3: "
                            + "inline snippet demo differs from its compiled region in xini-examples",
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:3: "
                            + "inline snippet demo is not between @formatter:off and @formatter:on");
        }

        @Test
        @DisplayName("a formatter transition within a region or snippet body is reported")
        void reportsFormatterEnabledWithinBodies() {
            final Repository repository = repositoryWithSources("""
                    // @formatter:off
                    // @start region="demo"
                    // @formatter:on
                    int value = 1;
                    // @formatter:off
                    // @end
                    // @formatter:on
                    """, "xini-syntax", """
                    /**
                     * <!-- @formatter:off -->
                     * {@snippet lang=java id=demo :
                     * <!-- @formatter:on -->
                     * int value = 1;
                     * <!-- @formatter:off -->
                     * }
                     * <!-- @formatter:on -->
                     */
                    class A { }
                    """);

            assertThat(findViolations(repository)).containsExactly(
                    "xini-examples/src/main/java/de/splatgames/aether/xini/examples/Examples.java:2: "
                            + "region demo is not between @formatter:off and @formatter:on",
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:3: "
                            + "inline snippet demo differs from its compiled region in xini-examples",
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:3: "
                            + "inline snippet demo is not between @formatter:off and @formatter:on");
        }

        @Test
        @DisplayName("an upper-case region and snippet name is not camelCase")
        void reportsUpperCaseNames() {
            final Repository repository = repositoryWithSources("""
                    // @formatter:off
                    // @start region="Demo"
                    int value = 1;
                    // @end
                    // @formatter:on
                    """, "xini-syntax", """
                    /**
                     * <!-- @formatter:off -->
                     * {@snippet lang=java id=Demo :
                     * int value = 1;
                     * }
                     * <!-- @formatter:on -->
                     */
                    class A { }
                    """);

            assertThat(findViolations(repository)).containsExactly(
                    "xini-examples/src/main/java/de/splatgames/aether/xini/examples/Examples.java:2: "
                            + "region Demo is not named in camelCase",
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:3: "
                            + "inline snippet Demo is not named in camelCase");
        }

        @Test
        @DisplayName("an underscore region and snippet name is not camelCase")
        void reportsUnderscoreNames() {
            final Repository repository = repositoryWithSources("""
                    // @formatter:off
                    // @start region="demo_one"
                    int value = 1;
                    // @end
                    // @formatter:on
                    """, "xini-syntax", """
                    /**
                     * <!-- @formatter:off -->
                     * {@snippet lang=java id=demo_one :
                     * int value = 1;
                     * }
                     * <!-- @formatter:on -->
                     */
                    class A { }
                    """);

            assertThat(findViolations(repository)).containsExactly(
                    "xini-examples/src/main/java/de/splatgames/aether/xini/examples/Examples.java:2: "
                            + "region demo_one is not named in camelCase",
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:3: "
                            + "inline snippet demo_one is not named in camelCase");
        }

        @Test
        @DisplayName("unpublished conformance sources are not checked for snippets")
        void skipsUnpublishedModules() {
            final Repository repository = repositoryWithSources("""
                    // @formatter:off
                    // @start region="demo"
                    int value = 1;
                    // @end
                    // @formatter:on
                    """, "xini-conformance", """
                    /**
                     * {@snippet lang=java id=demo :
                     * int value = 2;
                     * }
                     */
                    class A { }
                    """);

            assertThat(findViolations(repository)).isEmpty();
        }

        /**
         * Builds a synthetic repository with one examples region and one published source.
         *
         * @param content exact published source content
         * @return synthetic repository
         */
        @NotNull
        private Repository repositoryWith(@NotNull final String content) {
            return this.repositoryWithSources("""
                    final class Examples {
                        void demo() {
                            // @formatter:off
                            // @start region="demo"
                            /** Documents the value. */
                            int value = 1;

                            if (value > 0) {
                                value++;
                            }
                            // @end
                            // @formatter:on
                        }
                    }
                    """, "xini-syntax", content);
        }

        /**
         * Builds a synthetic repository with supplied examples and one checked source.
         *
         * @param examples exact examples source content
         * @param module module containing the checked source
         * @param content exact checked source content
         * @return synthetic repository
         */
        @NotNull
        private Repository repositoryWithSources(@NotNull final String examples, @NotNull final String module,
                                                 @NotNull final String content) {
            final String packagePath = module.substring("xini-".length()).replace('-', '/');
            return SyntheticRepository.in(this.directory)
                    .module(module)
                    .module(EXAMPLES)
                    .file("xini-examples/src/main/java/de/splatgames/aether/xini/examples/Examples.java", examples)
                    .file(module + "/src/main/java/de/splatgames/aether/xini/" + packagePath + "/A.java", content)
                    .build();
        }
    }
}
