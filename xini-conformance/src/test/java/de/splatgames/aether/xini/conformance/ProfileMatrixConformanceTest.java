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
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reads every matrix input under all three loader profiles and compares the results with the committed ones.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProfileMatrixConformanceTest {

    @Test
    @DisplayName("every matrix input has its expectations and no expectation is orphaned")
    void matrixIsComplete() {
        assertThat(ProfileMatrix.violations(ConformanceLayout.resolved().resolve("profile-matrix"))).isEmpty();
    }

    @TestFactory
    @DisplayName("each profile reads a matrix input as its files say, and the profiles differ")
    @NotNull
    Stream<DynamicTest> profilesReadTheirExpectations() throws IOException {
        final Path root = ConformanceLayout.resolved().resolve("profile-matrix");
        final List<Path> inputs;
        try (Stream<Path> paths = Files.walk(root)) {
            inputs = paths.filter(path -> path.getFileName().toString().endsWith(".ini")).sorted().toList();
        }
        assertThat(inputs).isNotEmpty();
        return inputs.stream().map(input -> DynamicTest.dynamicTest(
                root.relativize(input).toString(), input.toUri(),
                () -> assertThat(ProfileMatrix.check(input)).isEmpty()));
    }
}
