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

import de.splatgames.aether.xini.DiskProbe;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.edit.XiniSaveResult.Status;
import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.load.XiniLimits;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests saves of several files of which only some can be written.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class PartialSaveTest {

    /**
     * Names of the three files.
     */
    private static final List<String> NAMES = List.of("app.xini", "one.xini", "two.xini");

    /**
     * Directory of the files.
     */
    @TempDir
    Path directory;

    /**
     * Writes three files of which the root includes the others.
     *
     * @throws IOException if the disk refuses
     */
    @BeforeEach
    void createFiles() throws IOException {
        this.put("app.xini", "#xini 1\n#include 'one.xini'\n#include 'two.xini'\n[app]\nk = 1\n");
        this.put("one.xini", "#xini 1\n[one]\nk = 1\n");
        this.put("two.xini", "#xini 1\n[two]\nk = 1\n");
    }

    @Test
    @DisplayName("the files before the failure are saved, the rest stays unsaved and goes out with the next save")
    void savesTheRestLater() throws IOException {
        final boolean[] broken = {true};
        final XiniConfig config = this.load(new DiskProbe() {
            @Override
            public void beforeReplace(final int attempt, @NotNull final Path target) throws IOException {
                if (broken[0] && attempt == 2) {
                    throw new IOException("test");
                }
            }
        });
        config.edit(tx -> {
            tx.set("app.k", 2);
            tx.set("one.k", 2);
            tx.set("two.k", 2);
        });
        final Map<String, String> before = this.contents();

        final XiniSaveResult result = config.trySave();
        final Map<String, String> partial = this.contents();
        final List<String> pending = config.unsavedChanges().stream().map(Object::toString).toList();
        broken[0] = false;
        final XiniSaveResult second = config.trySave();

        final String first = name(result.files().getFirst());
        assertAll(
                () -> assertThat(result.files()).extracting(XiniSaveResult.FileOutcome::status)
                        .containsExactly(Status.WRITTEN, Status.FAILED, Status.NOT_ATTEMPTED),
                () -> assertThat(result.codes()).contains("XINI4035", "XINI4041"),
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.changed()).isTrue(),
                () -> assertThat(result.writtenFiles()).extracting(file -> file.getFileName().toString())
                        .containsExactly(first),
                () -> assertThat(NAMES).allSatisfy(name -> assertThat(partial.get(name).equals(before.get(name)))
                        .isEqualTo(!name.equals(first))),
                () -> assertThat(pending).hasSize(2)
                        .doesNotContain(first.replace(".xini", ".k")),
                () -> assertThat(second.hasErrors()).as(second.render()).isFalse(),
                () -> assertThat(second.files()).extracting(XiniSaveResult.FileOutcome::status)
                        .containsExactly(Status.WRITTEN, Status.WRITTEN),
                () -> assertThat(second.files()).extracting(PartialSaveTest::name).doesNotContain(first),
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(this.contents().values()).containsExactly(
                        "#xini 1\n#include 'one.xini'\n#include 'two.xini'\n[app]\nk = 2\n",
                        "#xini 1\n[one]\nk = 2\n", "#xini 1\n[two]\nk = 2\n"));
    }

    @Test
    @DisplayName("a removal in two files stays unsaved for the file that was not written")
    void keepsHalfARemoval() throws IOException {
        this.put("app.xini", "#xini 1\n#include 'one.xini'\n[one]\nk = 2\nother = 1\n");
        final boolean[] broken = {true};
        final XiniConfig config = this.load(new DiskProbe() {
            @Override
            public void beforeReplace(final int attempt, @NotNull final Path target) throws IOException {
                if (broken[0] && attempt == 2) {
                    throw new IOException("test");
                }
            }
        });
        config.remove("one.k");

        final XiniSaveResult result = config.trySave();
        final List<String> pending = config.unsavedChanges().stream().map(Object::toString).toList();
        final List<String> keys = config.keys();
        broken[0] = false;
        final XiniSaveResult second = config.trySave();

        assertAll(
                () -> assertThat(result.files()).extracting(XiniSaveResult.FileOutcome::status)
                        .containsExactly(Status.WRITTEN, Status.FAILED),
                () -> assertThat(pending).containsExactly("one.k"),
                () -> assertThat(keys).containsExactly("one.other"),
                () -> assertThat(second.hasErrors()).as(second.render()).isFalse(),
                () -> assertThat(second.files()).hasSize(1),
                () -> assertThat(this.contents()).containsEntry("app.xini",
                        "#xini 1\n#include 'one.xini'\n[one]\nother = 1\n"),
                () -> assertThat(this.contents().get("one.xini")).doesNotContain("k ="),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    @Test
    @DisplayName("a half removed key can be set again and both files agree after the next save")
    void setsAHalfRemovedKeyAgain() throws IOException {
        this.put("app.xini", "#xini 1\n#include 'one.xini'\n[one]\nk = 2\nother = 1\n");
        final boolean[] broken = {true};
        final XiniConfig config = this.load(new DiskProbe() {
            @Override
            public void beforeReplace(final int attempt, @NotNull final Path target) throws IOException {
                if (broken[0] && attempt == 2) {
                    throw new IOException("test");
                }
            }
        });
        config.remove("one.k");
        assertThat(config.trySave().hasErrors()).isTrue();
        broken[0] = false;

        config.set("one.k", 7);
        config.save();

        assertAll(
                () -> assertThat(config.getInt("one.k")).isEqualTo(7),
                () -> assertThat(Xini.load(this.directory.resolve("app.xini")).getInt("one.k")).isEqualTo(7));
    }

    @Test
    @DisplayName("a half written change that breaks a load limit keeps every key, and the rest can still be saved")
    void keepsEveryKeyAboveALoadLimit() throws IOException {
        this.put("one.xini", "#xini 1\n[one]\nk = a\nkeep = v\n");
        this.put("app.xini", "#xini 1\n#include 'one.xini'\n[app]\nk = " + "x".repeat(400) + "\n");
        final boolean[] broken = {true};
        final XiniConfig config = ((ConfiguredLoader) Xini.loader()
                .limits(XiniLimits.defaults().withMaxTotalBytes(600)).build()).withFileStore(failingOnSecond(broken))
                .load(this.directory.resolve("app.xini"));
        final List<String> keys = config.keys();
        final String grown = "y".repeat(390);
        config.edit(tx -> {
            tx.set("one.k", grown);
            tx.set("app.k", "s");
        });

        final XiniSaveResult result = config.trySave();
        final List<String> pending = config.unsavedChanges().stream().map(Object::toString).toList();
        final List<String> between = config.keys();
        final String keep = config.getString("one.keep");
        final boolean stale = config.isStale();
        broken[0] = false;
        final XiniSaveResult second = config.trySave();

        assertAll(
                () -> assertThat(result.files()).extracting(XiniSaveResult.FileOutcome::status)
                        .containsExactly(Status.WRITTEN, Status.FAILED),
                () -> assertThat(between).isEqualTo(keys),
                () -> assertThat(keep).isEqualTo("v"),
                () -> assertThat(pending).containsExactly("app.k"),
                () -> assertThat(stale).isFalse(),
                () -> assertThat(second.hasErrors()).as(second.render()).isFalse(),
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(config.getString("one.k")).isEqualTo(grown),
                () -> assertThat(this.contents()).containsEntry("app.xini",
                        "#xini 1\n#include 'one.xini'\n[app]\nk = s\n"));
    }

    @Test
    @DisplayName("the limits of the loader still hold for the save after a partial one")
    void keepsTheLimitsAfterwards() throws IOException {
        this.put("one.xini", "#xini 1\n[one]\nk = a\n");
        this.put("app.xini", "#xini 1\n#include 'one.xini'\n[app]\nk = " + "x".repeat(400) + "\n");
        final boolean[] broken = {true};
        final XiniConfig config = ((ConfiguredLoader) Xini.loader()
                .limits(XiniLimits.defaults().withMaxTotalBytes(600)).build()).withFileStore(failingOnSecond(broken))
                .load(this.directory.resolve("app.xini"));
        config.edit(tx -> {
            tx.set("one.k", "y".repeat(390));
            tx.set("app.k", "s");
        });
        assertThat(config.trySave().changed()).isTrue();
        broken[0] = false;
        config.set("app.k", "z".repeat(300));

        final XiniSaveResult refused = config.trySave();

        assertAll(
                () -> assertThat(refused.hasErrors()).isTrue(),
                () -> assertThat(refused.codes()).doesNotContain("XINI4038"),
                () -> assertThat(refused.changed()).isFalse(),
                () -> assertThat(this.contents().get("app.xini")).contains("xxx"));
    }

    @Test
    @DisplayName("a change above a load limit is refused with the limit, not as an error of the planner")
    void namesTheLimit() throws IOException {
        this.put("one.xini", "#xini 1\n[one]\nk = a\n");
        final XiniConfig config = Xini.loader().limits(XiniLimits.defaults().withMaxTotalBytes(200)).build()
                .load(this.directory.resolve("app.xini"));
        final Map<String, String> before = this.contents();
        config.set("one.k", "y".repeat(390));

        final XiniSaveResult result = config.trySave();

        assertAll(
                () -> assertThat(result.codes()).containsExactly("XINI1412"),
                () -> assertThat(result.render()).contains("200"),
                () -> assertThat(this.contents()).isEqualTo(before),
                () -> assertThat(config.unsavedChanges()).hasSize(1));
    }

    @Test
    @DisplayName("a half written change of a key into a section keeps all keys and can be saved later")
    void keepsEveryKeyOfAHalfMadeSection() throws IOException {
        this.put("app.xini", "#xini 1\n#include 'one.xini'\n[one]\nx = 1\nz = 1\n");
        this.put("one.xini", "#xini 1\n[one]\nk = 1\n[one.x2]\ny = 1\n");
        final boolean[] broken = {true};
        final XiniConfig config = this.load(failingOnSecond(broken));
        config.edit(tx -> {
            tx.remove("one.x");
            tx.set("one.x2.y", 5);
            tx.set("one.k", 2);
        });
        final List<String> keys = config.keys();

        final XiniSaveResult result = config.trySave();
        final List<String> between = config.keys();
        broken[0] = false;
        final XiniSaveResult second = config.trySave();

        assertAll(
                () -> assertThat(result.changed()).isTrue(),
                () -> assertThat(between).isEqualTo(keys),
                () -> assertThat(second.hasErrors()).as(second.render()).isFalse(),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    /**
     * Returns a disk on which the second replacement fails for as long as the flag is set.
     *
     * @param broken one flag, read at every replacement
     * @return faulty store
     */
    @NotNull
    private static DiskProbe failingOnSecond(@NotNull final boolean[] broken) {
        return new DiskProbe() {
            @Override
            public void beforeReplace(final int attempt, @NotNull final Path target) throws IOException {
                if (broken[0] && attempt == 2) {
                    throw new IOException("test");
                }
            }
        };
    }

    /**
     * Returns the file name of an outcome.
     *
     * @param outcome saved file
     * @return last part of its path
     */
    @NotNull
    private static String name(@NotNull final XiniSaveResult.FileOutcome outcome) {
        return String.valueOf(outcome.file().path()).replaceAll(".*[/\\\\]", "");
    }

    /**
     * Loads the root file with a faulty store.
     *
     * @param probe store used by saves
     * @return loaded configuration
     */
    @NotNull
    private XiniConfig load(@NotNull final DiskProbe probe) {
        return ((ConfiguredLoader) Xini.loader().build()).withFileStore(probe)
                .load(this.directory.resolve("app.xini"));
    }

    /**
     * Writes one file.
     *
     * @param name file name
     * @param text content
     * @throws IOException if the disk refuses
     */
    private void put(@NotNull final String name, @NotNull final String text) throws IOException {
        Files.writeString(this.directory.resolve(name), text);
    }

    /**
     * Reads the three files.
     *
     * @return content by name, root first
     * @throws IOException if the disk refuses
     */
    @NotNull
    private Map<String, String> contents() throws IOException {
        final Map<String, String> result = new LinkedHashMap<>();
        for (final String name : NAMES) {
            result.put(name, Files.readString(this.directory.resolve(name)));
        }
        return result;
    }
}
