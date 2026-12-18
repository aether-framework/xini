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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs directory-form include graph and safety cases.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IncludeConformanceTest {

    /**
     * Minimum committed include cases.
     */
    private static final long MINIMUM_INCLUDE_CASES = 47L;

    /**
     * Minimum committed safety cases.
     */
    private static final long MINIMUM_SAFETY_CASES = 39L;

    @TestFactory
    @DisplayName("include graph cases match their snapshots")
    @NotNull
    Stream<DynamicNode> includes() {
        return AetherDynamicTests.toDynamicNodes(CaseDirectories.of(
                ConformanceLayout.resolved().resolve("include"), LoadGraphSubject.create()));
    }

    @TestFactory
    @DisplayName("include safety cases match their snapshots")
    @NotNull
    Stream<DynamicNode> safety() {
        return AetherDynamicTests.toDynamicNodes(CaseDirectories.of(
                ConformanceLayout.resolved().resolve("safety"), LoadGraphSubject.create()));
    }

    @Test
    @DisplayName("include and safety groups retain their committed case-count bounds")
    void layout() {
        final Path root = ConformanceLayout.resolved();
        assertThat(directoryCases(root.resolve("include"))).isGreaterThanOrEqualTo(MINIMUM_INCLUDE_CASES);
        assertThat(directoryCases(root.resolve("safety"))).isGreaterThanOrEqualTo(MINIMUM_SAFETY_CASES);
    }

    /**
     * Counts manifests below one group with an explicit bound.
     *
     * @param root group resource root
     * @return number of case directories
     * @throws IllegalStateException if more than 100,000 manifests are present
     * @throws UncheckedIOException if walking fails
     */
    private static long directoryCases(@NotNull final Path root) {
        try (Stream<Path> paths = Files.walk(root)) {
            final List<Path> manifests = paths.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().equals(ConformanceLayout.MANIFEST))
                    .limit(100_001L)
                    .toList();
            if (manifests.size() > 100_000) {
                throw new IllegalStateException("more than 100,000 cases below " + root);
            }
            return manifests.size();
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot count cases below " + root, exception);
        }
    }
}
