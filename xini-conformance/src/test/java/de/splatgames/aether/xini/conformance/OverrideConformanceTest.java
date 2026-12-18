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
 * Runs directory-form override cases against merged-value and diagnostic snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OverrideConformanceTest {

    /**
     * Minimum number of committed override case directories.
     */
    private static final long MINIMUM_CASES = 86L;

    @TestFactory
    @DisplayName("override cases match their snapshots")
    @NotNull
    Stream<DynamicNode> overriding() {
        return AetherDynamicTests.toDynamicNodes(CaseDirectories.of(
                ConformanceLayout.resolved().resolve("override"), new OverrideSubject()));
    }

    @Test
    @DisplayName("override resources retain the committed case-count bound")
    void layout() {
        final Path root = ConformanceLayout.resolved().resolve("override");
        assertThat(directoryCases(root)).isGreaterThanOrEqualTo(MINIMUM_CASES);
    }

    /**
     * Counts manifests under the override root with an explicit bound.
     *
     * @param root override resource root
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
                throw new IllegalStateException(
                        "more than 100,000 override cases below " + root);
            }
            return manifests.size();
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot count override cases below " + root, exception);
        }
    }

    /**
     * Restricts the general load subject to the snapshot kinds owned by override cases.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class OverrideSubject implements CaseSubject {

        /**
         * General load subject that computes the actual snapshots.
         */
        @NotNull
        private final CaseSubject delegate = LoadGraphSubject.create();

        /**
         * Reports that override cases pass their host settings to the graph-backed delegate.
         *
         * @return always {@code true}
         */
        @Override
        public boolean acceptsHost() {
            return this.delegate.acceptsHost();
        }

        /**
         * Delegates one allowed override snapshot.
         *
         * @param subject case and parsed manifest
         * @param kind requested snapshot kind
         * @return deterministic snapshot text
         * @throws Exception if subject processing cannot complete
         */
        @NotNull
        @Override
        public String snapshot(@NotNull final ConformanceCase subject,
                               @NotNull final String kind) throws Exception {
            if (!kind.equals("diagnostics") && !kind.equals("merged") && !kind.equals("rendered")) {
                throw new IllegalArgumentException("unknown override snapshot kind '" + kind + "'");
            }
            return this.delegate.snapshot(subject, kind);
        }

        /**
         * Delegates effective error detection.
         *
         * @param subject case and parsed manifest
         * @return whether model checking emits an error
         * @throws Exception if subject processing cannot complete
         */
        @Override
        public boolean hasErrors(@NotNull final ConformanceCase subject) throws Exception {
            return this.delegate.hasErrors(subject);
        }

        /**
         * Checks the override manifest shape and its expected error mark.
         *
         * @param subject case and parsed manifest
         * @throws Exception if subject processing cannot complete
         */
        @Override
        public void check(@NotNull final ConformanceCase subject) throws Exception {
            final List<String> snapshots = subject.manifest().snapshots();
            if (!snapshots.equals(List.of("diagnostics"))
                    && !snapshots.equals(List.of("merged", "diagnostics"))
                    && !snapshots.equals(List.of("diagnostics", "rendered"))
                    && !snapshots.equals(List.of("merged", "diagnostics", "rendered"))) {
                throw new AssertionError(subject.name()
                        + ": override cases require diagnostics, optionally preceded by merged"
                        + " and followed by rendered");
            }
            final boolean actual = this.hasErrors(subject);
            if (actual != subject.manifest().expectErrors()) {
                throw new AssertionError(subject.name() + ": error mark does not match diagnostics");
            }
        }
    }
}
