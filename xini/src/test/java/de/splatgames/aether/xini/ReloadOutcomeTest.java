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
package de.splatgames.aether.xini;

import de.splatgames.aether.xini.event.XiniChange;
import de.splatgames.aether.xini.exception.XiniLoadException;
import de.splatgames.aether.xini.internal.live.SaveOutcomeTest;
import de.splatgames.aether.xini.live.ReloadOptions;
import de.splatgames.aether.xini.live.XiniReloadResult;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.schema.XiniSchema;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests what a reload publishes, what it removes, and that a failed one leaves everything as it was.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class ReloadOutcomeTest {

    /**
     * File with one ordinary and one volatile key.
     */
    private static final String BASE = "#xini 1\n[server]\nport = 8080\nvolatile level = 1\n";

    /**
     * Directory of the disk files.
     */
    @TempDir
    Path directory;

    @ParameterizedTest
    @EnumSource(SaveOutcomeTest.Place.class)
    @DisplayName("a reload publishes the files as one new state, and old snapshots keep their values")
    void readsTheFilesAgain(@NotNull final SaveOutcomeTest.Place place) throws IOException {
        final PlacedFiles files = new PlacedFiles(place, this.directory).put("app.xini", BASE);
        final XiniConfig config = files.load("app.xini");
        final XiniSnapshot before = config.snapshot();
        files.put("app.xini", "#xini 1\n[server]\nport = 9090\nvolatile level = 1\nhost = \"a\"\n");

        final XiniReloadResult result = config.tryReload();

        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.changed()).isTrue(),
                () -> assertThat(texts(result.changedPaths())).containsExactly("server.port", "server.host"),
                () -> assertThat(result.codes()).isEmpty(),
                () -> assertThat(result.toString())
                        .isEqualTo("XiniReloadResult[changed, 2 changed, 0 discarded, 0 dropped]"),
                () -> assertThat(config.getInt("server.port")).isEqualTo(9090),
                () -> assertThat(config.getString("server.host")).isEqualTo("a"),
                () -> assertThat(config.snapshot().revision()).isEqualTo(2),
                () -> assertThat(before.getInt("server.port")).isEqualTo(8080),
                () -> assertThat(before.has("server.host")).isFalse());
        config.set("server.port", 1);
        config.save();
        assertThat(files.text("app.xini"))
                .isEqualTo("#xini 1\n[server]\nport = 1\nvolatile level = 1\nhost = \"a\"\n");
    }

    @ParameterizedTest
    @CsvSource({"DISK, BROKEN, XINI", "MEMORY, BROKEN, XINI", "DISK, MISSING, XINI", "MEMORY, MISSING, XINI",
            "DISK, UNDECODABLE, XINI", "MEMORY, UNDECODABLE, XINI", "DISK, TOO_LARGE, XINI",
            "MEMORY, TOO_LARGE, XINI", "DISK, SCHEMA, XINI506", "MEMORY, SCHEMA, XINI506"})
    @DisplayName("files that cannot be loaded leave the state, the changes and the revision as they were")
    void keepsEverythingOnFailure(@NotNull final SaveOutcomeTest.Place place, @NotNull final Fault fault,
                                  @NotNull final String code) throws IOException {
        final PlacedFiles files = new PlacedFiles(place, this.directory).put("app.xini", BASE);
        final XiniLoader loader = Xini.loader().schema(XiniSchema.of(XiniKey.ofInt("server.port")))
                .limits(XiniLimits.defaults().withMaxFileBytes(256)).build();
        final XiniConfig config = loader.load(files.source("app.xini"));
        config.set("server.port", 1234);
        config.set("server.level", 7);
        final XiniSnapshot before = config.snapshot();
        final List<XiniChange> seen = new ArrayList<>();
        config.onChange(seen::add);
        fault.apply(files);

        final XiniReloadResult result = config.tryReload();
        final XiniLoadException thrown = catchThrowableOfType(XiniLoadException.class, config::reload);

        assertAll(
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.changed()).isFalse(),
                () -> assertThat(result.codes().getFirst()).isEqualTo("XINI4060"),
                () -> assertThat(result.diagnostics().getFirst().message())
                        .isEqualTo("the previous configuration stays in effect"),
                () -> assertThat(result.codes().get(1)).startsWith(code),
                () -> assertThat(thrown.code()).isEqualTo(result.codes().get(1)),
                () -> assertThat(result.discardedChanges()).isEmpty(),
                () -> assertThat(result.droppedChanges()).isEmpty(),
                () -> assertThat(config.snapshot()).isSameAs(before),
                () -> assertThat(before.revision()).isEqualTo(3),
                () -> assertThat(config.getInt("server.port")).isEqualTo(1234),
                () -> assertThat(config.getInt("server.level")).isEqualTo(7),
                () -> assertThat(texts(config.unsavedChanges())).containsExactly("server.port"),
                () -> assertThat(seen).isEmpty());
        files.put("app.xini", BASE);
        config.save();
        assertThat(files.text("app.xini"))
                .isEqualTo("#xini 1\n[server]\nport = 1234\nvolatile level = 1\n");
    }

    @ParameterizedTest
    @EnumSource(SaveOutcomeTest.Place.class)
    @DisplayName("a reload without options drops unsaved changes with a warning, and volatile changes")
    void forgetsChangesByDefault(@NotNull final SaveOutcomeTest.Place place) throws IOException {
        final PlacedFiles files = new PlacedFiles(place, this.directory).put("app.xini", BASE);
        final XiniConfig config = files.load("app.xini");
        config.set("server.port", 1234);
        config.set("server.level", 7);
        config.set("server.name", "n");

        final XiniReloadResult result = config.tryReload();

        assertAll(
                () -> assertThat(result.changed()).isTrue(),
                () -> assertThat(texts(result.discardedChanges())).containsExactly("server.port", "server.name"),
                () -> assertThat(result.droppedChanges()).isEmpty(),
                () -> assertThat(result.codes()).containsExactly("XINI4061"),
                () -> assertThat(result.diagnostics().getFirst().message())
                        .isEqualTo("2 unsaved changes were dropped"),
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(config.getInt("server.port")).isEqualTo(8080),
                () -> assertThat(config.getInt("server.level")).isEqualTo(1),
                () -> assertThat(config.has("server.name")).isFalse());
    }

    @ParameterizedTest
    @EnumSource(SaveOutcomeTest.Place.class)
    @DisplayName("a reload of unchanged files with the same kept changes publishes nothing")
    void publishesNothingWithoutAChange(@NotNull final SaveOutcomeTest.Place place) throws IOException {
        final PlacedFiles files = new PlacedFiles(place, this.directory).put("app.xini", BASE);
        final XiniConfig config = files.load("app.xini");
        final XiniSnapshot loaded = config.snapshot();

        assertThat(config.tryReload().changed()).isFalse();
        assertThat(config.snapshot()).isSameAs(loaded);

        config.set("server.name", "n");
        config.set("server.level", 7);
        config.set("server.port", 1234);
        final XiniSnapshot edited = config.snapshot();
        final XiniReloadResult kept = config.tryReload(ReloadOptions.defaults().keepPending().keepVolatile());

        assertAll(
                () -> assertThat(kept.hasErrors()).isFalse(),
                () -> assertThat(kept.changed()).isFalse(),
                () -> assertThat(kept.codes()).isEmpty(),
                () -> assertThat(kept.toString())
                        .isEqualTo("XiniReloadResult[unchanged, 0 changed, 0 discarded, 0 dropped]"),
                () -> assertThat(config.snapshot()).isSameAs(edited));
    }

    @ParameterizedTest
    @EnumSource(SaveOutcomeTest.Place.class)
    @DisplayName("a change of a comment gives a new state without a changed key and without a notification")
    void publishesACommentSilently(@NotNull final SaveOutcomeTest.Place place) throws IOException {
        final PlacedFiles files = new PlacedFiles(place, this.directory).put("app.xini", BASE);
        final XiniConfig config = files.load("app.xini");
        final List<XiniChange> seen = new ArrayList<>();
        config.onChange(seen::add);
        files.put("app.xini", BASE + "; new\n");

        final XiniReloadResult result = config.tryReload();

        assertAll(
                () -> assertThat(result.changed()).isTrue(),
                () -> assertThat(result.changedPaths()).isEmpty(),
                () -> assertThat(config.snapshot().revision()).isEqualTo(2),
                () -> assertThat(seen).isEmpty());
        config.set("server.port", 1);
        config.save();
        assertThat(files.text("app.xini"))
                .isEqualTo("#xini 1\n[server]\nport = 1\nvolatile level = 1\n; new\n");
    }

    @Test
    @DisplayName("text and byte sources are reloaded as they were last saved")
    void reloadsTheSavedText() {
        for (final XiniSource source : List.of(XiniSource.text("app.xini", BASE),
                XiniSource.bytes("app.xini", BASE.getBytes(StandardCharsets.UTF_8)))) {
            final XiniConfig config = Xini.load(source);
            config.set("server.port", 9090);
            config.save();
            config.set("server.port", 1);

            final XiniReloadResult result = config.tryReload();

            assertAll(
                    () -> assertThat(config.getInt("server.port")).isEqualTo(9090),
                    () -> assertThat(texts(result.discardedChanges())).containsExactly("server.port"),
                    () -> assertThat(Xini.load(source).getInt("server.port")).isEqualTo(8080));
        }
    }

    @ParameterizedTest
    @EnumSource(SaveOutcomeTest.Place.class)
    @DisplayName("a reload follows the version in the header, there and back")
    void followsTheVersion(@NotNull final SaveOutcomeTest.Place place) throws IOException {
        final String data = "#scripts allow\nminor: int = ${xini.minor}\n#if xini.minor >= 1\n"
                + "text = ${ [80, 443].to_string() }\n#else\ntext = old\n#endif\n";
        final String always = "#scripts allow\nminor: int = ${xini.minor}\ntext = ${ [80, 443].to_string() }\n";
        final PlacedFiles files = new PlacedFiles(place, this.directory).put("app.xini", "#xini 1\n" + data);
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).load(files.source("app.xini"));
        assertThat(config.getInt("minor")).isZero();
        assertThat(config.getString("text")).isEqualTo("old");

        files.put("app.xini", "#xini 1.1\n" + data);
        assertThat(config.tryReload().codes()).isEmpty();
        assertThat(config.getInt("minor")).isEqualTo(1);
        assertThat(config.getString("text")).isEqualTo("[80, 443]");

        files.put("app.xini", "#xini 1\n" + always);
        assertThat(config.tryReload().codes()).containsExactly("XINI4060", "XINI2209");
        assertThat(config.getString("text")).isEqualTo("[80, 443]");

        files.put("app.xini", "#xini 1\n" + data);
        assertThat(config.tryReload().codes()).isEmpty();
        assertThat(config.getInt("minor")).isZero();
        assertThat(config.getString("text")).isEqualTo("old");
    }

    @ParameterizedTest
    @EnumSource(SaveOutcomeTest.Place.class)
    @DisplayName("a reload follows a changed set of included files")
    void followsNewIncludes(@NotNull final SaveOutcomeTest.Place place) throws IOException {
        final PlacedFiles files = new PlacedFiles(place, this.directory)
                .put("app.xini", "#xini 1\n#include \"a.xini\"\n").put("a.xini", "#xini 1\n[a]\nk = 1\n")
                .put("b.xini", "#xini 1\n[b]\nk = 2\n");
        final XiniConfig config = files.load("app.xini");
        files.put("app.xini", "#xini 1\n#include \"b.xini\"\n");

        config.reload();
        config.set("b.k", 3);
        config.save();

        assertAll(
                () -> assertThat(config.has("a.k")).isFalse(),
                () -> assertThat(files.text("b.xini")).isEqualTo("#xini 1\n[b]\nk = 3\n"),
                () -> assertThat(files.text("a.xini")).isEqualTo("#xini 1\n[a]\nk = 1\n"));
    }

    /**
     * Writes paths as text.
     *
     * @param paths paths
     * @return their text
     */
    @NotNull
    private static List<String> texts(@NotNull final List<?> paths) {
        return paths.stream().map(Object::toString).toList();
    }

    /**
     * Names the ways in which files stop being loadable.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Fault {

        /**
         * Text with a syntax error.
         */
        BROKEN {
            /**
             * Writes broken text.
             *
             * @param files files of the case
             * @throws IOException if the disk refuses
             */
            @Override
            void apply(@NotNull final PlacedFiles files) throws IOException {
                files.put("app.xini", "#xini 1\n[server]\nport: int = \"x\"\n");
            }
        },

        /**
         * Deleted file.
         */
        MISSING {
            /**
             * Deletes the file.
             *
             * @param files files of the case
             * @throws IOException if the disk refuses
             */
            @Override
            void apply(@NotNull final PlacedFiles files) throws IOException {
                files.delete("app.xini");
            }
        },

        /**
         * Bytes outside the character set.
         */
        UNDECODABLE {
            /**
             * Writes bytes that are not UTF-8.
             *
             * @param files files of the case
             * @throws IOException if the disk refuses
             */
            @Override
            void apply(@NotNull final PlacedFiles files) throws IOException {
                files.putBytes("app.xini", new byte[]{'a', '=', (byte) 0xFF, '\n'});
            }
        },

        /**
         * File above the limit of the loader.
         */
        TOO_LARGE {
            /**
             * Writes more bytes than the loader accepts.
             *
             * @param files files of the case
             * @throws IOException if the disk refuses
             */
            @Override
            void apply(@NotNull final PlacedFiles files) throws IOException {
                files.put("app.xini", BASE + "; " + "x".repeat(256) + "\n");
            }
        },

        /**
         * File that loads but violates the schema.
         */
        SCHEMA {
            /**
             * Writes a file without the required key.
             *
             * @param files files of the case
             * @throws IOException if the disk refuses
             */
            @Override
            void apply(@NotNull final PlacedFiles files) throws IOException {
                files.put("app.xini", "#xini 1\n[server]\nvolatile level = 1\n");
            }
        };

        /**
         * Damages the root file.
         *
         * @param files files of the case
         * @throws IOException if the disk refuses
         */
        abstract void apply(@NotNull final PlacedFiles files) throws IOException;
    }
}
