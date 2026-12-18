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

import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves that the script mode of a file changes neither its quantity types nor its unit literals.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class QuantityModesTest {

    /**
     * First line of every core corpus input.
     */
    private static final String MARKER = "#xini 1\n";

    /**
     * Snapshot functions of the quantity corpora, each compared across all script modes.
     */
    private static final Map<String, CorpusKind> KINDS = Map.of(
            CoreSnapshots.ENTRIES, kind(CoreSnapshots::entries, CoreSnapshots::entriesOf),
            CoreSnapshots.VALUES, kind(CoreSnapshots::values, CoreSnapshots::valuesOf),
            CoreSnapshots.DIAGNOSTICS, kind(CoreSnapshots::diagnostics, CoreSnapshots::diagnosticsOf));

    /**
     * Directory-name suffixes of the cases that differ only in their script mode, the compared one first.
     */
    private static final List<String> MODE_SUFFIXES = List.of("-deny", "-text", "-allow");

    /**
     * Snapshot files that every case of one mode triple shares.
     */
    private static final List<String> SHARED_SNAPSHOTS = List.of("expected.values", "expected.diagnostics");

    /**
     * Minimum number of committed mode triples.
     */
    private static final int MINIMUM_TRIPLES = 2;

    @TestFactory
    @DisplayName("quantity corpus cases mean the same in every script mode")
    @NotNull
    Stream<DynamicNode> modes() {
        final Path root = ConformanceLayout.resolved().resolve("core/quantity");
        return AetherDynamicTests.toDynamicNodes(CorpusGroups.ofKinds(root, KINDS, List.of()));
    }

    @Test
    @DisplayName("cross-file cases that differ only in their script mode share values and diagnostics")
    void directoryTriplesShareTheirExpectations() throws IOException {
        final Path root = ConformanceLayout.resolved().resolve("core/quantity/modes-and-files");
        final TreeSet<String> stems = new TreeSet<>();
        try (Stream<Path> children = Files.list(root)) {
            children.map(path -> path.getFileName().toString()).forEach(name -> {
                for (final String suffix : MODE_SUFFIXES) {
                    if (name.endsWith(suffix)) {
                        stems.add(name.substring(0, name.length() - suffix.length()));
                    }
                }
            });
        }

        assertThat(stems).hasSizeGreaterThanOrEqualTo(MINIMUM_TRIPLES);
        for (final String stem : stems) {
            for (final String snapshot : SHARED_SNAPSHOTS) {
                final String reference = read(root.resolve(stem + MODE_SUFFIXES.getFirst()).resolve(snapshot));
                for (final String suffix : MODE_SUFFIXES) {
                    assertThat(read(root.resolve(stem + suffix).resolve(snapshot)))
                            .as("%s of %s", snapshot, stem + suffix)
                            .isEqualTo(reference);
                }
            }
            for (final String suffix : MODE_SUFFIXES) {
                final Path directory = root.resolve(stem + suffix);
                final String mode = suffix.substring(1);
                assertThat(directory).as("directory of %s", stem + suffix).isDirectory();
                try (Stream<Path> files = Files.list(directory)) {
                    for (final Path file : files.filter(path -> path.getFileName().toString().endsWith(".xini"))
                            .toList()) {
                        final Path reference = root.resolve(stem + MODE_SUFFIXES.getFirst())
                                .resolve(file.getFileName());
                        assertThat(read(file).replaceAll("(?m)^#scripts \\w+$", "#scripts MODE"))
                                .as("%s of %s", file.getFileName(), stem + suffix)
                                .isEqualTo(read(reference).replaceAll("(?m)^#scripts \\w+$", "#scripts MODE"));
                        assertThat(read(file))
                                .as("%s of %s declares its mode", file.getFileName(), stem + suffix)
                                .contains("#scripts " + mode + "\n");
                    }
                }
                assertThat(read(directory.resolve("case.json")))
                        .as("host ceiling of %s", stem + suffix)
                        .contains("\"ceiling\": \"" + mode + "\"");
                final List<String> modes = Files.readAllLines(directory.resolve("expected.modes"),
                        StandardCharsets.UTF_8);
                assertThat(modes).as("modes of %s", stem + suffix).isNotEmpty()
                        .allSatisfy(line -> assertThat(line).contains("effective=" + mode + " "));
            }
        }
    }

    @Test
    @DisplayName("only diagnostic lines move down when a directive is inserted")
    void shiftsDiagnosticLinesOnly() {
        assertThat(shifted("x = quantity fixed T 1 | 1t\nerror XINI1102 9:12\nwarning XINI1032 10:3\n"
                + "error XINI0002 -\n"))
                .isEqualTo("x = quantity fixed T 1 | 1t\nerror XINI1102 10:12\nwarning XINI1032 11:3\n"
                        + "error XINI0002 -\n");
    }

    /**
     * Builds one corpus kind whose snapshot is verified in every script mode before it is compared with the file.
     *
     * @param snapshot normal snapshot function of the kind
     * @param renderer renderer of one completed load for the same kind
     * @return corpus kind with the XINI error classifier
     */
    @NotNull
    private static CorpusKind kind(@NotNull final Function<String, String> snapshot,
                                   @NotNull final Function<XiniLoad, String> renderer) {
        return new CorpusKind(input -> {
            final String normal = snapshot.apply(input);
            final String expected = shifted(normal);
            for (final ScriptMode mode : ScriptMode.values()) {
                final String rewritten = MARKER + "#scripts " + mode.name().toLowerCase(Locale.ROOT) + '\n'
                        + input.substring(MARKER.length());
                assertThat(renderer.apply(XiniModel.load(rewritten, mode)))
                        .as("snapshot in script mode %s", mode)
                        .isEqualTo(expected);
            }
            return normal;
        }, input -> XiniModel.load(input).hasErrors());
    }

    /**
     * Moves every located diagnostic line of one snapshot down by the inserted directive line.
     *
     * @param snapshot newline-terminated snapshot, or empty text
     * @return snapshot of the same input with one more line behind the marker
     */
    @NotNull
    private static String shifted(@NotNull final String snapshot) {
        final StringBuilder result = new StringBuilder();
        snapshot.lines().forEach(line -> {
            final String[] parts = line.split(" ", -1);
            final int colon = parts.length == 3 ? parts[2].indexOf(':') : -1;
            if (colon < 0 || !(parts[0].equals("error") || parts[0].equals("warning"))) {
                result.append(line).append('\n');
                return;
            }
            result.append(parts[0]).append(' ').append(parts[1]).append(' ')
                    .append(Integer.parseInt(parts[2].substring(0, colon)) + 1)
                    .append(parts[2].substring(colon)).append('\n');
        });
        return result.toString();
    }

    /**
     * Reads one committed snapshot.
     *
     * @param file snapshot file
     * @return complete UTF-8 text
     * @throws UncheckedIOException if the file is missing or cannot be read
     */
    @NotNull
    private static String read(@NotNull final Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + file, exception);
        }
    }
}
