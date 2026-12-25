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

package de.splatgames.aether.xini.lsp.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FileLoader;
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies that library addresses are answered from the bundled library alone and every other path by the next loader.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class LibraryDocumentsTest {

    @Test
    @DisplayName("a library address loads the text of its part without diagnostics")
    void libraryAddressLoadsItsPart() {
        final LoadedFile loaded = LibraryDocuments.over(FileLoader.none())
                .load(VfsPath.of("xini:clock/time"), Cancellation.NONE);

        assertThat(loaded).isNotNull();
        assertThat(Objects.requireNonNull(loaded).text().name()).isEqualTo("xini:clock/time");
        assertThat(loaded.text().asString()).startsWith("#xini 1.1\n#module xini.clock\n");
        assertThat(loaded.loadDiagnostics()).isEmpty();
    }

    @Test
    @DisplayName("an unknown library address is absent and is never asked of the next loader")
    void unknownLibraryAddressIsAbsent() {
        final List<String> asked = new ArrayList<>();
        final FileLoader next = (path, cancellation) -> {
            asked.add(path.value());
            return new MapFileLoader().put(path.value(), "stray").load(path, cancellation);
        };
        final FileLoader loader = LibraryDocuments.over(next);

        for (final String address : List.of("xini:", "xini:nothing", "xini:prelude", "xini:clock",
                "xini:capability/clock", "xini:clock/time.xini", "xini:/clock", "xini:../clock",
                "xini:prelude/../clock/time", "xini:%63lock/time")) {
            assertThat(loader.load(VfsPath.of(address), Cancellation.NONE)).as(address).isNull();
        }
        assertThat(asked).isEmpty();
    }

    @Test
    @DisplayName("every other path is loaded by the next loader")
    void otherPathsAreDelegated() {
        final FileLoader loader = LibraryDocuments.over(new MapFileLoader().put("file:///w/a.xini", "k = 1"));

        final LoadedFile loaded = loader.load(VfsPath.of("file:///w/a.xini"), Cancellation.NONE);
        assertThat(Objects.requireNonNull(loaded).text().asString()).isEqualTo("k = 1");
        assertThat(loader.load(VfsPath.of("file:///w/b.xini"), Cancellation.NONE)).isNull();
    }

    @Test
    @DisplayName("only the scheme decides what a library address is")
    void schemeDecides() {
        assertThat(LibraryDocuments.isLibrary(VfsPath.of("xini:clock/time"))).isTrue();
        assertThat(LibraryDocuments.isLibrary(VfsPath.of("xini:no/such/part"))).isTrue();
        assertThat(LibraryDocuments.isLibrary(VfsPath.of("file:///w/xini:clock"))).isFalse();
        assertThat(LibraryDocuments.isLibrary(VfsPath.of("xinix:clock"))).isFalse();
    }

    @Test
    @DisplayName("null arguments are rejected by name")
    void nullArgumentsAreRejected() {
        final FileLoader loader = LibraryDocuments.over(FileLoader.none());

        assertThatNullPointerException().isThrownBy(() -> LibraryDocuments.over(null)).withMessage("next");
        assertThatNullPointerException().isThrownBy(() -> LibraryDocuments.isLibrary(null)).withMessage("path");
        assertThatNullPointerException().isThrownBy(() -> loader.load(null, Cancellation.NONE)).withMessage("path");
        assertThatNullPointerException().isThrownBy(() -> loader.load(VfsPath.of("xini:clock/time"), null))
                .withMessage("cancellation");
    }
}
