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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests how a part of a module that is opened alone finds the door of its module and is read through it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ModuleDoorsTest {

    /**
     * The address of the part under test.
     */
    private static final String PART = "file:///w/geo/vector.xini";

    /**
     * The text of the part under test.
     */
    private static final String PART_TEXT = "#xini 1.1\n#module geo\n[v]\nx = 1\n";

    /**
     * The address of the door beside the part.
     */
    private static final String DOOR = "file:///w/geo/module.xini";

    /**
     * Verifies that a door beside the part that lists it is found and becomes the root of the part's load.
     */
    @Test
    @DisplayName("a part listed by the door beside it is read through the door")
    void doorBesideThePart() {
        final Seen seen = see(PART, PART_TEXT, new MapFileLoader()
                .put(DOOR, "#xini 1.1\n#module geo\n#include 'vector.xini'\n#include 'angle.xini'\n")
                .put("file:///w/geo/angle.xini", "#xini 1.1\n#module geo\n[a]\nd = 2\n"));
        assertThat(seen.door).isEqualTo(DOOR);
        assertThat(seen.files).containsExactlyInAnyOrder(DOOR, PART, "file:///w/geo/angle.xini");
        assertThat(seen.rootFile).isEqualTo(PART);
        assertThat(seen.throughDoor).isTrue();
    }

    /**
     * Verifies that a door some folders above the part is found.
     */
    @Test
    @DisplayName("a door in a folder above the part is found")
    void doorAboveThePart() {
        final Seen seen = see("file:///w/geo/parts/deep/vector.xini", PART_TEXT, new MapFileLoader()
                .put(DOOR, "#xini 1.1\n#module geo\n#include 'parts/deep/vector.xini'\n"));
        assertThat(seen.door).isEqualTo(DOOR);
        assertThat(seen.rootFile).isEqualTo("file:///w/geo/parts/deep/vector.xini");
    }

    /**
     * Verifies that the search stops after the bounded number of folders.
     */
    @Test
    @DisplayName("a door further up than the bound is not searched")
    void doorTooFarAway() {
        final Seen seen = see("file:///w/geo/a/b/c/d/vector.xini", PART_TEXT, new MapFileLoader()
                .put(DOOR, "#xini 1.1\n#module geo\n#include 'a/b/c/d/vector.xini'\n"));
        assertThat(seen.door).isNull();
        assertThat(seen.files).containsExactly("file:///w/geo/a/b/c/d/vector.xini");
    }

    /**
     * Verifies that a door of the same module that does not list the file leaves the file alone.
     */
    @Test
    @DisplayName("a file that the door of its module does not list is read alone")
    void notListed() {
        final Seen seen = see(PART, PART_TEXT, new MapFileLoader()
                .put(DOOR, "#xini 1.1\n#module geo\n#include 'angle.xini'\n")
                .put("file:///w/geo/angle.xini", "#xini 1.1\n#module geo\n"));
        assertThat(seen.door).isNull();
        assertThat(seen.files).containsExactly(PART);
        assertThat(seen.rootFile).isEqualTo(PART);
        assertThat(seen.throughDoor).isFalse();
    }

    /**
     * Verifies that the door of another module is no door of the file.
     */
    @Test
    @DisplayName("the door of another module is passed by")
    void otherModule() {
        final Seen seen = see(PART, PART_TEXT, new MapFileLoader()
                .put(DOOR, "#xini 1.1\n#module shapes\n#include 'vector.xini'\n"));
        assertThat(seen.door).isNull();
        assertThat(seen.files).containsExactly(PART);
    }

    /**
     * Verifies that the door itself and a file without a module name are their own roots.
     */
    @Test
    @DisplayName("a door and a file without a module name are read as they are")
    void noPart() {
        final MapFileLoader disk = new MapFileLoader().put(PART, PART_TEXT);
        assertThat(see(DOOR, "#xini 1.1\n#module geo\n#include 'vector.xini'\n", disk).door).isNull();
        assertThat(see(PART, "#xini 1.1\n[v]\nx = 1\n", new MapFileLoader()
                .put(DOOR, "#xini 1.1\n#module geo\n#include 'vector.xini'\n")).door).isNull();
    }

    /**
     * Verifies that the messages of the door stay in the door while the part keeps its own.
     */
    @Test
    @DisplayName("a part shows its own messages and none of the door")
    void messagesStayInTheirFile() {
        final String part = "#xini 1.1\n#module geo\n#include 'gone.xini'\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(PART, part, XiniLanguageFeatures.create(), new MapFileLoader()
                .put(DOOR, "#xini 1.1\n#module geo\n#include 'vector.xini'\n#include 'missing.xini'\n"))) {
            final List<String> found = new ArrayList<>();
            for (final FileDiagnostic item : fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE)) {
                found.add(item.diagnostic().code() + " " + part.substring(item.range().start(), item.range().end()));
            }
            assertThat(found).contains("XINI1403 'gone.xini'")
                    .noneMatch(line -> line.contains("missing.xini"));
        }
    }

    /**
     * Runs one request at a document and records what its load reads.
     *
     * @param uri the address of the document
     * @param text the text of the document
     * @param disk the other files
     * @return what the request saw
     */
    @NotNull
    private static Seen see(@NotNull final String uri, @NotNull final String text, @NotNull final MapFileLoader disk) {
        final Seen seen = new Seen();
        final LanguageFeatures probing = probing(context -> {
            final VfsPath door = ModuleDoors.door(context);
            seen.door = door == null ? null : door.value();
            try (XiniEditorLoad load = XiniEditorLoad.openShared(context, context.path())) {
                for (final XiniDocument document : load.graph().documents()) {
                    seen.files.add(document.unit().resource().canonical());
                }
                seen.rootFile = load.rootFile().resource().canonical();
                seen.throughDoor = load.isThroughDoor();
            }
        });
        try (XiniAnalysis open = XiniAnalysis.open(uri, text, probing, disk)) {
            assertThat(open.analysis().documentHighlights(new FilePosition(open.file(), 0), Cancellation.none()))
                    .isEmpty();
        }
        return seen;
    }

    /**
     * Returns features whose highlights run an action and find nothing.
     *
     * @param action the action
     * @return the features
     */
    @NotNull
    private static LanguageFeatures probing(@NotNull final Consumer<FeatureContext> action) {
        return XiniLanguageFeatures.builder(XiniParseOptions.defaults()).documentHighlights((context, _) -> {
            action.accept(Objects.requireNonNull(context, "context"));
            return List.of();
        }).build();
    }

    /**
     * What one request saw.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Seen {

        /**
         * The door that was found, or {@code null}.
         */
        @Nullable
        private String door;

        /**
         * The files that the load read.
         */
        @NotNull
        private final List<String> files = new ArrayList<>();

        /**
         * The file that the load is about.
         */
        @Nullable
        private String rootFile;

        /**
         * Whether the load read the document through a door.
         */
        private boolean throughDoor;

        /**
         * Creates an empty record.
         */
        private Seen() {
        }
    }
}
