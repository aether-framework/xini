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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the quantity type group {@code script/quantity/types}.
 *
 * <p>The snapshots of the group run in {@link ScriptHarnessConformanceTest}. This runner checks the layout of the
 * group, that it skips no case, and that every case id of the quantity type tests of the script layer has its data
 * here: an id is covered by a corpus case or a directory case of the same name, or of the name followed by
 * {@code -<n>} when one id stands for several rows.
 *
 * <p>The ids that bind an external function with a quantity type in its signature stay with the tests of the script
 * layer: a case host grants external functions over built-in types only, so their data cannot be written as a case.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class QuantityTypesConformanceTest {

    /**
     * Case ids of the quantity type tests of the script layer that the group covers, each with the number of rows
     * that the tests of the script layer give it.
     */
    private static final Map<String, Integer> LIFTED = rowMap(
            "ambiguous-unit", 2, "arith-table", 3, "binary-expected", 2, "clash-fn-allowed", 1, "clash-struct", 1,
            "computed-inferred", 1, "computed-list", 1, "constants", 2, "constants-qualified", 1, "count", 2,
            "ctor-alias", 2, "fn-result", 1, "impl-quantity", 1, "import", 1, "literal-ambiguous", 1,
            "literal-expected", 4, "literal-fraction", 1, "literal-fraction-not-last", 1, "literal-mismatch", 1,
            "literal-negative-unsigned", 1, "literal-no-quantity-type", 1, "literal-not-whole", 1,
            "literal-order", 1, "literal-other-operand", 4, "literal-range", 1, "literal-secret-masked", 2,
            "literal-unique-pair", 2, "literal-unknown", 1, "literal-unknown-mixed", 1, "map-key", 1,
            "map-key-not-storable", 1, "match-catch-all", 1, "match-other-type", 1, "match-range", 1,
            "module-not-visible", 1, "nominal-import", 1, "nominal-key", 1, "ordering-builtins", 2,
            "override-without-use", 1, "own-type-positions", 1, "private-qualified", 1, "private-use", 1,
            "pub-signature-private", 1, "qualified-no-use", 1, "to-conversion", 1, "two-files", 1, "use-allow", 1,
            "use-deny", 1, "use-renamed", 1, "use-renamed-annotation", 1, "use-text", 1);

    /**
     * Case ids of the quantity type tests of the script layer that need a host function over a quantity type.
     */
    private static final Set<String> HOST_ONLY = Set.of(
            "extern-deny", "extern-imported", "extern-mismatch", "extern-own");

    /**
     * The header of one corpus case, capturing its name.
     */
    private static final Pattern CASE_HEADER = Pattern.compile("(?m)^===\\n([^\\n]+)\\n(?::[^\\n]*\\n)*===\\n");

    /**
     * Upper bound of entries read from the group.
     */
    private static final int MAX_ENTRIES = 10_000;

    @Test
    @DisplayName("the quantity type group holds its corpora and directory cases")
    void layout() {
        assertThat(ScriptGroups.layout(group(), 178, 21,
                Set.of(ScriptSnapshots.TYPES, ScriptSnapshots.DIAGNOSTICS))).isEmpty();
    }

    @Test
    @DisplayName("the quantity type group has no skipped case")
    void noSkippedCase() {
        assertThat(SkippedCases.below(group())).isEmpty();
    }

    @Test
    @DisplayName("every lifted case id of the script layer has a case for each of its rows in the group")
    void liftedIdsAreComplete() throws IOException {
        assertThat(LIFTED).hasSize(51);
        assertThat(LIFTED.keySet()).doesNotContainAnyElementsOf(HOST_ONLY);
        assertThat(uncovered(LIFTED, caseNames(group()))).isEmpty();
    }

    @Test
    @DisplayName("an id is covered by its own name or its name with a row number, one case for each row")
    void coverageNeedsTheIdOrARow() {
        final Set<String> names = Set.of("count", "literal-range-2", "use-text-a", "match", "clash-struct-x1",
                "arith-table", "arith-table-1", "binary-expected-1");

        assertThat(uncovered(Map.of("count", 1, "literal-range", 1, "use-text", 1, "match-range", 1,
                "clash-struct", 1, "arith-table", 3, "binary-expected", 2), names))
                .containsExactly("arith-table", "binary-expected", "clash-struct", "match-range", "use-text");
        assertThat(uncovered(Map.of("count", 1, "literal-range", 1, "arith-table", 2, "binary-expected", 1), names))
                .isEmpty();
    }

    @Test
    @DisplayName("every id that needs a host function is a case id of the script layer's tests")
    void hostOnlyIdsExist() throws IOException {
        final Path tests = Path.of(System.getProperty("basedir", System.getProperty("user.dir")))
                .resolve("../xini-script/src/test/java").toAbsolutePath().normalize();
        final String sources;
        try (Stream<Path> walk = Files.walk(tests)) {
            final StringBuilder all = new StringBuilder();
            for (final Path file : walk.filter(path -> path.toString().endsWith(".java")).limit(MAX_ENTRIES)
                    .sorted().toList()) {
                all.append(Files.readString(file, StandardCharsets.UTF_8)).append('\n');
            }
            sources = all.toString();
        }

        assertThat(HOST_ONLY).allSatisfy(id -> assertThat(sources)
                .as("a test of the script layer that names %s", id)
                .containsPattern("@DisplayName\\(\"(?:[a-z0-9-]+, )*" + Pattern.quote(id) + "[,:]"));
    }

    /**
     * Lists the ids that too few case names cover.
     *
     * <p>A name covers an id when it equals the id, or when it is the id followed by a hyphen and digits. An id with
     * several rows needs a different covering name for each of them.
     *
     * @param ids case ids to look for, each with its number of rows
     * @param names case names present in the group
     * @return the uncovered ids, sorted
     */
    @NotNull
    private static Set<String> uncovered(@NotNull final Map<String, Integer> ids, @NotNull final Set<String> names) {
        final Set<String> result = new TreeSet<>();
        for (final Map.Entry<String, Integer> id : ids.entrySet()) {
            final Pattern row = Pattern.compile(Pattern.quote(id.getKey()) + "(?:-[0-9]+)?");
            if (names.stream().filter(name -> row.matcher(name).matches()).count() < id.getValue()) {
                result.add(id.getKey());
            }
        }
        return result;
    }

    /**
     * Builds the table of ids with their numbers of rows.
     *
     * @param pairs alternating id and row count
     * @return the table in id order
     */
    @NotNull
    private static Map<String, Integer> rowMap(@NotNull final Object... pairs) {
        final Map<String, Integer> result = new TreeMap<>();
        for (int index = 0; index < pairs.length; index += 2) {
            result.put((String) pairs[index], (Integer) pairs[index + 1]);
        }
        return Map.copyOf(result);
    }

    /**
     * Collects the names of the corpus cases and the directory cases of a group.
     *
     * @param group group directory with corpora and a {@code files} directory
     * @return the case names
     * @throws IOException if the group cannot be read
     */
    @NotNull
    private static Set<String> caseNames(@NotNull final Path group) throws IOException {
        final Set<String> names = new TreeSet<>();
        try (Stream<Path> children = Files.list(group)) {
            for (final Path child : children.limit(MAX_ENTRIES).toList()) {
                if (child.getFileName().toString().endsWith(".corpus")) {
                    final Matcher matcher = CASE_HEADER.matcher(
                            Files.readString(child, StandardCharsets.UTF_8).replace("\r\n", "\n"));
                    while (matcher.find()) {
                        names.add(matcher.group(1));
                    }
                }
            }
        }
        try (Stream<Path> directories = Files.list(group.resolve("files"))) {
            directories.limit(MAX_ENTRIES).filter(Files::isDirectory)
                    .forEach(directory -> names.add(directory.getFileName().toString()));
        }
        return names;
    }

    /**
     * Resolves the group directory.
     *
     * @return the directory {@code script/quantity/types}
     */
    @NotNull
    private static Path group() {
        return ScriptGroups.root().resolve("quantity").resolve("types");
    }
}
