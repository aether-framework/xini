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

import de.splatgames.aether.nodes.testkit.ExpectMode;
import de.splatgames.aether.nodes.testkit.Golden;
import de.splatgames.aether.nodes.testkit.SnapshotMismatchError;
import de.splatgames.aether.xini.architecture.support.LibrarySources;
import de.splatgames.aether.xini.architecture.support.Repository;
import de.splatgames.aether.xini.model.library.LibraryPart;
import de.splatgames.aether.xini.model.library.LibraryTexts;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Compares the generated Java sources of the library texts with the declarations they are rendered from.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class LibraryTextsGoldenTest {

    @Test
    @DisplayName("the library files follow the layout of a module")
    void libraryFilesAreWellFormed() {
        assertThat(LibrarySources.violations(Repository.current())).isEmpty();
    }

    @TestFactory
    @DisplayName("the generated sources equal the declarations")
    @NotNull
    Stream<DynamicTest> generatedSourcesAreCurrent() {
        final Repository repository = Repository.current();
        final Path directory = repository.root().resolve(LibrarySources.GENERATED_DIRECTORY);
        return LibrarySources.render(LibrarySources.read(repository)).entrySet().stream()
                .map(source -> DynamicTest.dynamicTest(source.getKey(), () -> {
                    try {
                        Golden.assertMatches(directory.resolve(source.getKey()), source.getValue());
                    } catch (final SnapshotMismatchError error) {
                        throw new AssertionError("the generated library texts are not current; run:\n"
                                + LibrarySources.regenerationCommand() + "\n\n" + error.getMessage(), error);
                    }
                }));
    }

    @Test
    @DisplayName("no generated source is left of a folder that is gone")
    void noGeneratedSourceIsLeftOver() throws IOException {
        final Repository repository = Repository.current();
        final Set<String> expected = LibrarySources.render(LibrarySources.read(repository)).keySet();
        try (Stream<Path> entries = Files.list(repository.root().resolve(LibrarySources.GENERATED_DIRECTORY))) {
            final List<Path> sources = entries.toList();
            for (final Path source : sources) {
                if (Files.readString(source, StandardCharsets.UTF_8).contains(LibrarySources.GENERATED_MARK)) {
                    assertThat(expected).as("%s carries no library file; delete it", repository.relative(source))
                            .contains(source.getFileName().toString());
                }
            }
        }
    }

    @Test
    @DisplayName("the compiled texts equal the files character for character")
    void compiledTextsEqualTheFiles() {
        Assumptions.assumeFalse(ExpectMode.current().rewritesMismatches(),
                "an update run compares with classes compiled before the update");
        final List<LibraryPart> files = LibrarySources.read(Repository.current());

        assertThat(LibraryTexts.parts()).hasSize(files.size());
        for (int index = 0; index < files.size(); index++) {
            final LibraryPart compiled = LibraryTexts.parts().get(index);
            assertThat(compiled.resource()).isEqualTo(files.get(index).resource());
            assertThat(compiled.module()).isEqualTo(files.get(index).module());
            assertThat(compiled.text()).isEqualTo(files.get(index).text());
        }
    }
}
