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
package de.splatgames.aether.xini.internal.load;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.exception.XiniCancelledException;
import de.splatgames.aether.xini.DiskProbe;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.store.XiniSaveOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies after every way a save can end that the files, the current values and the unsaved changes agree.
 *
 * <p>They agree when a new load of the files and the configuration differ in the keys with unsaved changes only, and
 * when a later save makes both equal.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class SaveAgreementTest {

    /**
     * Text of the root file, which is reached through a link.
     */
    private static final String ROOT = "#xini 1\n#include 'one.xini'\n#include 'two.xini'\n"
            + "[app]\nk = 1 ; comment\nold = 1\n";

    /**
     * Directory of the files.
     */
    @TempDir
    Path directory;

    /**
     * Number of the replacement that fails, or 0 while all succeed.
     */
    private int failing;

    /**
     * Whether the failure also interrupts the thread.
     */
    private boolean interrupts;

    @ParameterizedTest(name = "{0}")
    @EnumSource(Ending.class)
    @DisplayName("files, values and unsaved changes agree after the save and after the next one")
    void agree(@NotNull final Ending ending) throws IOException {
        this.write("v1.xini", ROOT);
        this.write("one.xini", "#xini 1\n[one]\nk = 1\n");
        this.write("two.xini", "#xini 1\n[two]\nk = 1\n");
        this.link("v1.xini");
        final XiniConfig config = ((ConfiguredLoader) Xini.loader().build()).withFileStore(new DiskProbe() {
            @Override
            public void beforeReplace(final int attempt, @NotNull final Path target) throws IOException {
                if (attempt == SaveAgreementTest.this.failing) {
                    if (SaveAgreementTest.this.interrupts) {
                        Thread.currentThread().interrupt();
                        throw new AccessDeniedException(target.toString());
                    }
                    throw new IOException("test");
                }
            }
        }).load(this.directory.resolve("app.xini"));
        config.edit(tx -> {
            tx.set("app.k", 2);
            tx.set("one.k", 2);
            tx.set("two.k", 2);
            tx.set("app.added", 2);
            tx.remove("app.old");
        });
        final Map<String, String> expected = new LinkedHashMap<>(
                Map.of("app.k", "2", "one.k", "2", "two.k", "2", "app.added", "2"));

        final int unsaved = this.save(ending, config, expected);

        this.assertAgreement(config, this.directory.resolve("v1.xini"), expected);
        assertThat(config.unsavedChanges()).hasSize(unsaved);
        this.failing = 0;
        config.save(XiniSaveOptions.defaults().withConflict(XiniSaveOptions.Conflict.MERGE));
        this.assertAgreement(config, this.directory.resolve("app.xini"), expected);
        assertThat(config.unsavedChanges()).isEmpty();
        assertThat(config.isStale()).isFalse();
    }

    /**
     * Saves in a way that ends as wanted.
     *
     * @param ending wanted end
     * @param config configuration with five unsaved changes
     * @param expected values by key, which the method changes when the save does
     * @return expected number of unsaved changes afterwards
     * @throws IOException if the disk refuses
     */
    private int save(@NotNull final Ending ending, @NotNull final XiniConfig config,
                     @NotNull final Map<String, String> expected) throws IOException {
        switch (ending) {
            case WHOLE -> config.save();
            case PARTIAL -> {
                this.failing = 2;
                assertThat(config.trySave().codes()).contains("XINI4041");
                return 4;
            }
            case REFUSED -> {
                config.edit(tx -> tx.set("app.k", 3));
                expected.put("app.k", "3");
                this.write("two.xini", "#xini 1\n; outside\n[two]\nk = 1\n");
                assertThat(config.trySave().codes()).containsExactly("XINI4031");
                return 5;
            }
            case INTERRUPTED -> {
                this.failing = 2;
                this.interrupts = true;
                assertThatThrownBy(config::trySave).isInstanceOf(XiniCancelledException.class);
                assertThat(Thread.interrupted()).isTrue();
                return 4;
            }
            case MERGED -> {
                this.write("two.xini", "#xini 1\n[two]\nk = 1\noutside = 7\n");
                expected.put("two.outside", "7");
                config.save(XiniSaveOptions.defaults().withConflict(XiniSaveOptions.Conflict.MERGE));
            }
            case DOCUMENT -> {
                final XiniDocument document = config.document();
                config.saveDocument(document.withText(document.text().replace("k = 2", "k = 5"), Cancellation.NONE));
                expected.put("app.k", "5");
                return 2;
            }
            case INTERRUPTED_DOCUMENT -> {
                this.failing = 1;
                this.interrupts = true;
                final XiniDocument document = config.document();
                final XiniDocument edited = document.withText(document.text().replace("k = 2", "k = 5"),
                        Cancellation.NONE);
                assertThatThrownBy(() -> config.saveDocument(edited)).isInstanceOf(XiniCancelledException.class);
                assertThat(Thread.interrupted()).isTrue();
                return 5;
            }
            case COPIED -> {
                config.saveTo(this.directory.resolve("copy.xini"));
                return 5;
            }
            case RETARGETED -> {
                this.write("v2.xini", ROOT + "outside = 7\n");
                this.link("v2.xini");
                assertThat(config.trySave().codes()).containsExactly("XINI4031");
                this.assertAgreement(config, this.directory.resolve("v1.xini"), expected);
                this.link("v1.xini");
                return 5;
            }
        }
        return 0;
    }

    /**
     * Compares the configuration with the expected values and with its files.
     *
     * @param config configuration
     * @param root root file to load
     * @param expected values by key
     */
    private void assertAgreement(@NotNull final XiniConfig config, @NotNull final Path root,
                                 @NotNull final Map<String, String> expected) {
        final Map<String, String> stored = values(Xini.load(root));
        final Map<String, String> live = values(config);
        assertThat(live).containsExactlyInAnyOrderEntriesOf(expected);
        final List<String> unsaved = config.unsavedChanges().stream().map(Object::toString).toList();
        final TreeSet<String> different = new TreeSet<>(stored.keySet());
        different.addAll(live.keySet());
        different.removeIf(key -> stored.containsKey(key) && stored.get(key).equals(live.get(key)));
        assertThat(different).containsExactlyInAnyOrderElementsOf(unsaved);
    }

    /**
     * Reads every key of the fixture that exists.
     *
     * @param config configuration
     * @return texts by key
     */
    @NotNull
    private static Map<String, String> values(@NotNull final XiniConfig config) {
        final Map<String, String> result = new LinkedHashMap<>();
        for (final String key : List.of("app.k", "app.old", "app.added", "app.outside", "one.k", "two.k",
                "two.outside")) {
            if (config.has(key)) {
                result.put(key, config.getString(key));
            }
        }
        return result;
    }

    /**
     * Writes one file.
     *
     * @param name file name
     * @param text content
     * @throws IOException if the disk refuses
     */
    private void write(@NotNull final String name, @NotNull final String text) throws IOException {
        Files.writeString(this.directory.resolve(name), text);
    }

    /**
     * Lets the link of the root file lead to a file.
     *
     * @param target file name
     * @throws IOException if the disk refuses
     */
    private void link(@NotNull final String target) throws IOException {
        final Path link = this.directory.resolve("app.xini");
        Files.deleteIfExists(link);
        try {
            Files.createSymbolicLink(link, this.directory.resolve(target));
        } catch (final IOException | UnsupportedOperationException unsupported) {
            Assumptions.abort("the file system has no symbolic links");
        }
    }

    /**
     * Ways a save can end.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Ending {
        /**
         * Every file is written.
         */
        WHOLE,

        /**
         * The second file cannot be written.
         */
        PARTIAL,

        /**
         * Another program changed a file, and nothing is written.
         */
        REFUSED,

        /**
         * The thread is interrupted at the second file.
         */
        INTERRUPTED,

        /**
         * The change of another program is taken over.
         */
        MERGED,

        /**
         * An edited document is written.
         */
        DOCUMENT,

        /**
         * The thread is interrupted before an edited document is written.
         */
        INTERRUPTED_DOCUMENT,

        /**
         * The root file is written to another file.
         */
        COPIED,

        /**
         * The link of the root file leads to another file.
         */
        RETARGETED
    }
}
