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
package de.splatgames.aether.xini.internal.live;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.xini.exception.XiniCancelledException;
import de.splatgames.aether.xini.DiskProbe;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.exception.XiniSaveConflictException;
import de.splatgames.aether.xini.exception.XiniSaveException;
import de.splatgames.aether.xini.internal.state.StateDiff;
import de.splatgames.aether.xini.internal.load.ConfiguredLoader;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.store.XiniSaveOptions.CommentRemoval;
import de.splatgames.aether.xini.store.XiniSaveOptions.Conflict;
import de.splatgames.aether.xini.store.XiniSaveOptions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Tests every outcome of a save on disk files and on in-memory files.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
public class SaveOutcomeTest {

    /**
     * File used by most cases.
     */
    private static final String TEXT = "#xini 1\n[server]\nport = 8080 ; c\n";

    /**
     * Hash of {@link #TEXT}.
     */
    private static final String TEXT_HASH = "6cbb356b14aae03fff73636b86dc73906f176fa71078acabe7a9b62a85c63b98";

    /**
     * {@link #TEXT} with the port 9090.
     */
    private static final String SAVED = "#xini 1\n[server]\nport = 9090 ; c\n";

    /**
     * Hash of {@link #SAVED}.
     */
    private static final String SAVED_HASH = "d01a31068b1c308811b35333aa0929be4b2e94eab9a1a64f2c9b08a93a8974ee";

    /**
     * Version another program wrote meanwhile.
     */
    private static final String FOREIGN = "#xini 1\n[server]\nport = 1 ; c\n";

    /**
     * Hash of {@link #FOREIGN}.
     */
    private static final String FOREIGN_HASH = "d32520f9d81ce1065d943729cc41d668cf7e5a9e459253e798320219f2e9ca75";

    /**
     * {@link #TEXT} with an include of a second file.
     */
    private static final String INCLUDING = "#xini 1\n#include 'other.xini'\n[server]\nport = 8080 ; c\n";

    /**
     * Directory of disk files.
     */
    @TempDir
    Path directory;

    /**
     * In-memory files.
     */
    @NotNull
    private final XiniMemoryFiles memory = XiniMemoryFiles.create();

    @ParameterizedTest
    @EnumSource
    @DisplayName("a save writes the edited value and describes the file it wrote")
    void writesTheEditedValue(@NotNull final Place place) throws IOException {
        this.put(place, "app.xini", TEXT);
        final XiniConfig config = this.load(place, "app.xini");
        config.set("server.port", 9090);

        final XiniSaveResult result = config.trySave();

        final XiniSaveResult.FileOutcome file = result.files().getFirst();
        final XiniSaveResult.Edit edit = file.edits().getFirst();
        assertAll(
                () -> assertThat(this.text(place, "app.xini")).isEqualTo(SAVED),
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.changed()).isTrue(),
                () -> assertThat(result.codes()).isEmpty(),
                () -> assertThat(result.render()).isEmpty(),
                () -> assertThat(result.files()).hasSize(1),
                () -> assertThat(file.status()).isEqualTo(XiniSaveResult.Status.WRITTEN),
                () -> assertThat(file.file().isRoot()).isTrue(),
                () -> assertThat(file.paths()).extracting(Object::toString).containsExactly("server.port"),
                () -> assertThat(file.beforeHash()).isEqualTo(TEXT_HASH),
                () -> assertThat(file.afterHash()).isEqualTo(SAVED_HASH),
                () -> assertThat(file.edits()).hasSize(1),
                () -> assertThat(edit.offset()).isEqualTo(24),
                () -> assertThat(edit.length()).isEqualTo(4),
                () -> assertThat(edit.line()).isEqualTo(3),
                () -> assertThat(edit.replacement()).isEqualTo("9090"),
                () -> assertThat(result.writtenFiles()).isEqualTo(place == Place.MEMORY ? List.of()
                        : List.of(this.directory.resolve("app.xini").toRealPath())),
                () -> assertThat(result).hasToString("XiniSaveResult[1 file, 1 written]"),
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(config.isModified("server.port")).isFalse(),
                () -> assertThat(config.getInt("server.port")).isEqualTo(9090));
    }

    @ParameterizedTest
    @EnumSource
    @DisplayName("a save without unsaved changes touches no file, also with volatile changes and after a save")
    void touchesNothingWithoutChanges(@NotNull final Place place) throws IOException {
        this.put(place, "app.xini", "#xini 1\na = 1\nvolatile b = 2\n");
        final DiskProbe probe = new DiskProbe();
        final XiniConfig config = loader(probe).load(this.source(place, "app.xini"));
        config.set("b", 3);

        final XiniSaveResult idle = config.trySave();
        final int idleCalls = probe.calls.get();
        config.set("a", 5);
        config.save();
        final int savedCalls = probe.calls.get();
        final XiniSaveResult second = config.trySave();

        assertAll(
                () -> assertThat(idle.changed()).isFalse(),
                () -> assertThat(idle.files()).isEmpty(),
                () -> assertThat(idle.writtenFiles()).isEmpty(),
                () -> assertThat(idleCalls).isZero(),
                () -> assertThat(second.changed()).isFalse(),
                () -> assertThat(second.files()).isEmpty(),
                () -> assertThat(probe.calls.get()).isEqualTo(savedCalls),
                () -> assertThat(this.memory.writeCount("app.xini")).isEqualTo(place == Place.MEMORY ? 1 : 0),
                () -> assertThat(config.getInt("b")).isEqualTo(3),
                () -> assertThat(this.text(place, "app.xini")).isEqualTo("#xini 1\na = 5\nvolatile b = 2\n"));
    }

    @ParameterizedTest
    @CsvSource({"DISK, FAIL, XINI4031", "MEMORY, FAIL, XINI4031", "DISK, MERGE, XINI4062", "MEMORY, MERGE, XINI4062"})
    @DisplayName("a file changed by someone else is a conflict and stops the save before any file is written")
    void refusesAChangedFile(@NotNull final Place place, @NotNull final Conflict conflict,
                             @NotNull final String code) throws IOException {
        this.put(place, "app.xini", INCLUDING);
        this.put(place, "other.xini", "#xini 1\n[other]\nk = 1\n");
        final XiniConfig config = this.load(place, "app.xini");
        config.set("other.k", 2);
        config.set("server.port", 9090);
        this.put(place, "app.xini", FOREIGN);

        final XiniSaveConflictException failure = catchThrowableOfType(XiniSaveConflictException.class,
                () -> config.save(XiniSaveOptions.defaults().withConflict(conflict)));

        assertAll(
                () -> assertThat(failure.code()).isEqualTo(code),
                () -> assertThat(failure.file().isRoot()).isTrue(),
                () -> assertThat(failure.loadedHash()).hasSize(64).isNotEqualTo(FOREIGN_HASH),
                () -> assertThat(failure.currentHash()).isEqualTo(FOREIGN_HASH),
                () -> assertThat(failure.result().files()).extracting(XiniSaveResult.FileOutcome::status)
                        .containsExactlyInAnyOrder(XiniSaveResult.Status.CONFLICT,
                                XiniSaveResult.Status.NOT_ATTEMPTED),
                () -> assertThat(failure.result().changed()).isFalse(),
                () -> assertThatThrownBy(failure.result()::orThrow).isSameAs(failure),
                () -> assertThat(this.text(place, "app.xini")).isEqualTo(FOREIGN),
                () -> assertThat(this.text(place, "other.xini")).isEqualTo("#xini 1\n[other]\nk = 1\n"),
                () -> assertThat(config.unsavedChanges()).extracting(Object::toString)
                        .containsExactly("other.k", "server.port"),
                () -> assertThat(config.getInt("server.port")).isEqualTo(9090));
    }

    @ParameterizedTest
    @EnumSource
    @DisplayName("overwriting replaces the version of someone else and says so")
    void overwritesAChangedFile(@NotNull final Place place) throws IOException {
        this.put(place, "app.xini", TEXT);
        final XiniConfig config = this.load(place, "app.xini");
        config.set("server.port", 9090);
        this.put(place, "app.xini", FOREIGN);

        final XiniSaveResult result = config.trySave(XiniSaveOptions.defaults().withConflict(Conflict.OVERWRITE));

        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.codes()).containsExactly("XINI4042"),
                () -> assertThat(this.text(place, "app.xini")).isEqualTo(SAVED),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    @ParameterizedTest
    @EnumSource
    @DisplayName("a deleted file is a conflict without a current hash, and overwriting creates it again")
    void reportsADeletedFile(@NotNull final Place place) throws IOException {
        this.put(place, "app.xini", TEXT);
        final XiniConfig config = this.load(place, "app.xini");
        config.set("server.port", 9090);
        this.delete(place, "app.xini");

        final XiniSaveConflictException failure = catchThrowableOfType(XiniSaveConflictException.class,
                config::save);
        final String afterFailure = this.text(place, "app.xini");
        final boolean stillUnsaved = config.hasUnsavedChanges();
        config.save(XiniSaveOptions.defaults().withConflict(Conflict.OVERWRITE));

        assertAll(
                () -> assertThat(failure.code()).isEqualTo("XINI4032"),
                () -> assertThat(failure.loadedHash()).isEqualTo(TEXT_HASH),
                () -> assertThat(failure.currentHash()).isNull(),
                () -> assertThat(afterFailure).isNull(),
                () -> assertThat(stillUnsaved).isTrue(),
                () -> assertThat(this.text(place, "app.xini")).isEqualTo(SAVED),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    @Test
    @DisplayName("a memory file deleted from its set is not saved into another set that holds the name")
    void doesNotFallThroughToAnotherSet() {
        this.memory.put("app.xini", TEXT);
        final XiniMemoryFiles other = XiniMemoryFiles.of(java.util.Map.of("app.xini", TEXT));
        final XiniConfig config = Xini.loader().files(other).build()
                .load(XiniSource.memory(this.memory, "app.xini"));
        config.set("server.port", 9090);
        this.memory.delete("app.xini");

        final XiniSaveResult result = config.trySave();

        assertAll(
                () -> assertThat(result.codes()).contains("XINI4032"),
                () -> assertThat(other.text("app.xini")).isEqualTo(TEXT),
                () -> assertThat(other.writeCount("app.xini")).isZero());
    }

    @Test
    @DisplayName("an included memory file is saved into the loader's set it was read from")
    void savesIntoTheSetOfTheLoader() {
        final XiniMemoryFiles shared = XiniMemoryFiles.of(java.util.Map.of("base.xini", "#xini 1\nk = 1\n"));
        final XiniConfig config = Xini.loader().files(shared).build()
                .load(XiniSource.text("root.xini", "#xini 1\n#include 'base.xini'\n"));
        config.set("k", 2);

        config.save();

        assertAll(
                () -> assertThat(shared.text("base.xini")).isEqualTo("#xini 1\nk = 2\n"),
                () -> assertThat(shared.writeCount("base.xini")).isEqualTo(1));
    }

    @Test
    @DisplayName("a file that is not writable any more fails before the first write and keeps the change")
    void reportsAFileThatIsNotWritable() throws IOException {
        this.put(Place.DISK, "app.xini", TEXT);
        final boolean[] writable = {true};
        final DiskProbe probe = new DiskProbe() {
            @Override
            public boolean isWritable(@NotNull final Path file) {
                return writable[0] && super.isWritable(file);
            }
        };
        final XiniConfig config = loader(probe).load(this.source(Place.DISK, "app.xini"));
        config.set("server.port", 9090);
        writable[0] = false;

        final XiniSaveResult result = config.trySave();

        this.assertNothingWritten(config, result, "XINI4035");
    }

    @ParameterizedTest
    @CsvSource({"DENIED, XINI4033", "NOT_ATOMIC, XINI4034", "BROKEN, XINI4035"})
    @DisplayName("a refused replacement leaves the file, no temporary file and the change")
    void reportsARefusedReplacement(@NotNull final String kind, @NotNull final String code) throws IOException {
        this.put(Place.DISK, "app.xini", TEXT);
        final XiniConfig config = loader(new DiskProbe() {
            @Override
            public void beforeReplace(final int attempt, @NotNull final Path target) throws IOException {
                throw switch (kind) {
                    case "DENIED" -> new AccessDeniedException(target.toString());
                    case "NOT_ATOMIC" -> new AtomicMoveNotSupportedException(null, null, "test");
                    default -> new IOException("test");
                };
            }
        }).load(this.source(Place.DISK, "app.xini"));
        config.set("server.port", 9090);

        final XiniSaveResult result = config.trySave();

        this.assertNothingWritten(config, result, code);
    }

    @Test
    @DisplayName("an allowed rewrite in place is reported as such and settles the change")
    void rewritesInPlaceWhenAllowed() throws IOException {
        this.put(Place.DISK, "app.xini", TEXT);
        final XiniLoader loader = ((ConfiguredLoader) Xini.loader()
                .saveOptions(XiniSaveOptions.defaults().withInPlaceFallback(true)).build())
                .withFileStore(new DiskProbe() {
                    @Override
                    public void beforeReplace(final int attempt, @NotNull final Path target) throws IOException {
                        throw new AtomicMoveNotSupportedException(null, null, "test");
                    }
                });
        final XiniConfig config = loader.load(this.source(Place.DISK, "app.xini"));
        config.set("server.port", 9090);

        final XiniSaveResult result = config.trySave();

        assertAll(
                () -> assertThat(result.codes()).containsExactly("XINI4039"),
                () -> assertThat(result.files().getFirst().status())
                        .isEqualTo(XiniSaveResult.Status.WRITTEN_IN_PLACE),
                () -> assertThat(result.changed()).isTrue(),
                () -> assertThat(this.text(Place.DISK, "app.xini")).isEqualTo(SAVED),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    @Test
    @DisplayName("a root behind a symbolic link is saved at the target, and the link stays")
    void keepsASymbolicLink() throws IOException {
        this.put(Place.DISK, "real.xini", TEXT);
        final Path link = this.directory.resolve("link.xini");
        try {
            Files.createSymbolicLink(link, Path.of("real.xini"));
        } catch (final IOException | UnsupportedOperationException exception) {
            assumeTrue(false, "symbolic links are not available");
        }
        final XiniConfig config = Xini.load(link);
        config.set("server.port", 9090);

        config.save();

        assertAll(
                () -> assertThat(Files.isSymbolicLink(link)).isTrue(),
                () -> assertThat(this.text(Place.DISK, "real.xini")).isEqualTo(SAVED));
    }

    @ParameterizedTest
    @EnumSource
    @DisplayName("a typed key without a value receives its first value")
    void writesAValueIntoATypedDeclaration(@NotNull final Place place) throws IOException {
        this.put(place, "app.xini", "#xini 1\nk: int? ; c\n");
        final XiniConfig config = this.load(place, "app.xini");
        config.set("k", 5);

        config.save();

        assertAll(
                () -> assertThat(this.text(place, "app.xini")).isEqualTo("#xini 1\nk: int? = 5 ; c\n"),
                () -> assertThat(this.load(place, "app.xini").getInt("k")).isEqualTo(5));
    }

    @ParameterizedTest
    @EnumSource
    @DisplayName("a file that would become larger than the loader reads is not written")
    void refusesAFileAboveTheLimit(@NotNull final Place place) throws IOException {
        this.put(place, "app.xini", "#xini 1\nk = \"a\"\n");
        final XiniConfig config = Xini.loader().limits(XiniLimits.defaults().withMaxFileBytes(40)).build()
                .load(this.source(place, "app.xini"));
        config.set("k", "0123456789012345678901234567890123456789");

        final XiniSaveResult result = config.trySave();

        assertAll(
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.codes()).contains("XINI4003"),
                () -> assertThat(config.previewSave().codes()).contains("XINI4003"),
                () -> assertThat(this.text(place, "app.xini")).isEqualTo("#xini 1\nk = \"a\"\n"),
                () -> assertThat(config.hasUnsavedChanges()).isTrue());
    }

    @Test
    @DisplayName("an interruption before the first file leaves everything and keeps the interrupt flag")
    void interrupted() throws IOException {
        this.put(Place.DISK, "app.xini", TEXT);
        final XiniConfig config = loader(interruptingFrom(1)).load(this.source(Place.DISK, "app.xini"));
        config.set("server.port", 9090);

        final Throwable failure = catchThrowableOfType(XiniCancelledException.class, config::save);
        final boolean flag = Thread.interrupted();

        assertAll(
                () -> assertThat(failure).isNotNull(),
                () -> assertThat(failure.getCause()).isInstanceOf(CancelledException.class),
                () -> assertThat(flag).isTrue(),
                () -> assertThat(this.text(Place.DISK, "app.xini")).isEqualTo(TEXT),
                () -> assertThat(this.names()).containsExactly("app.xini"),
                () -> assertThat(config.hasUnsavedChanges()).isTrue());
    }

    @Test
    @DisplayName("an interruption at the second file keeps the first one saved")
    void interruptedAfterTheFirstFile() throws IOException {
        this.put(Place.DISK, "app.xini", INCLUDING);
        this.put(Place.DISK, "other.xini", "#xini 1\n[other]\nk = 1\n");
        final XiniConfig config = loader(interruptingFrom(2)).load(this.source(Place.DISK, "app.xini"));
        config.set("other.k", 2);
        config.set("server.port", 9090);

        final Throwable failure = catchThrowableOfType(XiniCancelledException.class, config::save);
        final boolean flag = Thread.interrupted();
        final boolean rootWritten = this.text(Place.DISK, "app.xini")
                .equals(SAVED.replace("[server]", "#include 'other.xini'\n[server]"));
        final boolean otherWritten = this.text(Place.DISK, "other.xini").equals("#xini 1\n[other]\nk = 2\n");

        assertAll(
                () -> assertThat(failure).isNotNull(),
                () -> assertThat(flag).isTrue(),
                () -> assertThat(rootWritten).isNotEqualTo(otherWritten),
                () -> assertThat(config.unsavedChanges()).extracting(Object::toString)
                        .containsExactly(rootWritten ? "other.k" : "server.port"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "port=1\nname = old text ; not a comment\n[s]\nflag=yes\n",
        "#xini 1\nport = 1\nname = \"old text\" ; c\n[s]\nflag = true\nsize: int? = 12\n",
    })
    @DisplayName("a saved configuration reads like a fresh load, without a new revision or a notification")
    void equalsAReload(@NotNull final String text) throws IOException {
        for (final Place place : Place.values()) {
            final String name = text.startsWith("#xini") ? "app.xini" : "app.ini";
            this.put(place, name, text);
            final XiniConfig config = this.load(place, name);
            config.set("port", 77);
            config.set("name", "new; \"text\"");
            config.remove("s.flag");
            config.set("s.added", "x");
            final List<Object> notified = new ArrayList<>();
            config.onChange(notified::add);
            final XiniSnapshot before = config.snapshot();

            config.save();

            final XiniConfig fresh = this.load(place, name);
            assertAll(
                    () -> assertThat(StateDiff.changedPaths(((LiveConfig) config).state(),
                            ((LiveConfig) fresh).state())).isEmpty(),
                    () -> assertThat(config.keys()).isEqualTo(fresh.keys()),
                    () -> assertThat(config.toMap()).isEqualTo(fresh.toMap()),
                    () -> assertThat(config.getInt("port")).isEqualTo(77),
                    () -> assertThat(config.getString("name")).isEqualTo("new; \"text\""),
                    () -> assertThat(config.keys()).doesNotContain("s.flag"),
                    () -> assertThat(config.snapshot().revision()).isEqualTo(before.revision()),
                    () -> assertThat(notified).isEmpty(),
                    () -> assertThat(before.getInt("port")).isEqualTo(77),
                    () -> assertThat(before.isModified("port")).isTrue(),
                    () -> assertThat(config.isModified("port")).isFalse());
        }
    }

    @Test
    @DisplayName("a configuration can be changed and saved again after a save")
    void savesRepeatedly() {
        this.memory.put("app.xini", TEXT);
        final XiniConfig config = this.load(Place.MEMORY, "app.xini");
        final XiniFile root = config.trySave().hasErrors() ? null : firstFile(config);

        config.set("server.port", 9090);
        config.save();
        config.set("server.port", 1);
        config.edit(tx -> tx.into(root).set("server.added", "x"));
        config.save();

        assertAll(
                () -> assertThat(this.memory.text("app.xini"))
                        .isEqualTo("#xini 1\n[server]\nport = 1 ; c\nadded = \"x\"\n"),
                () -> assertThat(this.memory.writeCount("app.xini")).isEqualTo(2));
    }

    @Test
    @DisplayName("text given to the loader is saved inside the configuration only")
    void savesTextInsideTheConfiguration() {
        final XiniSource source = XiniSource.text("app.xini", TEXT);
        final XiniConfig config = Xini.load(source);
        config.set("server.port", 9090);

        final XiniSaveResult first = config.trySave();
        config.set("server.port", 9091);
        final XiniSaveResult second = config.trySave();

        assertAll(
                () -> assertThat(first.changed()).isTrue(),
                () -> assertThat(second.hasErrors()).isFalse(),
                () -> assertThat(second.files().getFirst().beforeHash()).isEqualTo(SAVED_HASH),
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(Xini.load(source).getInt("server.port")).isEqualTo(8080));
    }

    @Test
    @DisplayName("the comment rule of the save options applies to pending removals")
    void appliesTheCommentRule() {
        this.memory.put("kept.xini", "#xini 1\n; about a\na = 1\nb = 2\n");
        this.memory.put("gone.xini", "#xini 1\n; about a\na = 1\nb = 2\n");
        final XiniConfig kept = this.load(Place.MEMORY, "kept.xini");
        final XiniConfig gone = this.load(Place.MEMORY, "gone.xini");
        kept.remove("a");
        gone.remove("a");

        kept.save(XiniSaveOptions.defaults().withCommentRemoval(CommentRemoval.NONE));
        gone.save(XiniSaveOptions.defaults().withCommentRemoval(CommentRemoval.ATTACHED));

        assertAll(
                () -> assertThat(this.memory.text("kept.xini")).isEqualTo("#xini 1\n; about a\nb = 2\n"),
                () -> assertThat(this.memory.text("gone.xini")).isEqualTo("#xini 1\nb = 2\n"));
    }

    @Test
    @DisplayName("a configuration loaded with lenient overrides can be saved")
    void savesWithLenientOverrides() {
        this.memory.put("base.xini", "#xini 1\nfinal port = 1\n");
        this.memory.put("app.xini", "#xini 1\n#include 'base.xini'\nport = 2\nk = 1\n");
        final XiniConfig config = Xini.loader().lenientOverrides(true).build()
                .load(XiniSource.memory(this.memory, "app.xini"));
        config.set("k", 2);

        config.save();

        assertAll(
                () -> assertThat(this.memory.text("app.xini"))
                        .isEqualTo("#xini 1\n#include 'base.xini'\nport = 2\nk = 2\n"),
                () -> assertThat(config.getInt("port")).isEqualTo(1),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    @Test
    @DisplayName("a preview shows the edits and the hash of the save that follows, and writes nothing")
    void previewsTheNextSave() {
        this.memory.put("app.xini", TEXT);
        final XiniConfig config = this.load(Place.MEMORY, "app.xini");
        final XiniSaveResult idle = config.previewSave();
        config.set("server.port", 9090);

        final XiniSaveResult preview = config.previewSave();

        final XiniSaveResult.FileOutcome file = preview.files().getFirst();
        assertAll(
                () -> assertThat(idle.files()).isEmpty(),
                () -> assertThat(preview.hasErrors()).isFalse(),
                () -> assertThat(preview.changed()).isFalse(),
                () -> assertThat(file.status()).isEqualTo(XiniSaveResult.Status.NOT_ATTEMPTED),
                () -> assertThat(file.edits().getFirst().replacement()).isEqualTo("9090"),
                () -> assertThat(file.beforeHash()).isEqualTo(TEXT_HASH),
                () -> assertThat(file.afterHash()).isEqualTo(SAVED_HASH),
                () -> assertThat(this.memory.text("app.xini")).isEqualTo(TEXT),
                () -> assertThat(this.memory.writeCount("app.xini")).isZero(),
                () -> assertThat(config.hasUnsavedChanges()).isTrue());
    }

    @Test
    @DisplayName("a configuration returns the loader that created it")
    void returnsItsLoader() {
        final XiniLoader loader = Xini.loader().build();

        assertThat(loader.load(XiniSource.text("k = 1\n")).loader()).isSameAs(loader);
    }

    /**
     * Requires the untouched file, the pending change and no leftover file.
     *
     * @param config configuration that failed to save
     * @param result outcome of the save
     * @param code expected diagnostic
     */
    private void assertNothingWritten(@NotNull final XiniConfig config, @NotNull final XiniSaveResult result,
                                      @NotNull final String code) {
        assertAll(
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.codes()).contains(code),
                () -> assertThat(result.changed()).isFalse(),
                () -> assertThat(result.files().getFirst().status()).isEqualTo(XiniSaveResult.Status.FAILED),
                () -> assertThat(result.files().getFirst().afterHash()).isNull(),
                () -> assertThatThrownBy(result::orThrow).isExactlyInstanceOf(XiniSaveException.class),
                () -> assertThat(this.text(Place.DISK, "app.xini")).isEqualTo(TEXT),
                () -> assertThat(this.names()).containsExactly("app.xini"),
                () -> assertThat(config.unsavedChanges()).extracting(Object::toString)
                        .containsExactly("server.port"),
                () -> assertThat(config.getInt("server.port")).isEqualTo(9090));
    }

    /**
     * Creates a store that interrupts the thread and refuses replacements from one attempt on.
     *
     * @param first one-based first refused replacement
     * @return interrupting store
     */
    @NotNull
    private static DiskProbe interruptingFrom(final int first) {
        return new DiskProbe() {
            @Override
            public void beforeReplace(final int attempt, @NotNull final Path target) throws IOException {
                if (attempt >= first) {
                    Thread.currentThread().interrupt();
                    throw new AccessDeniedException(target.toString());
                }
            }
        };
    }

    /**
     * Returns the root file of a configuration.
     *
     * @param config loaded configuration
     * @return root description of the current state
     */
    @NotNull
    private static XiniFile firstFile(@NotNull final XiniConfig config) {
        return ((LiveConfig) config).state().snapshot().files().getFirst();
    }

    /**
     * Creates a default loader saving through a probe.
     *
     * @param probe disk store
     * @return loader
     */
    @NotNull
    private static XiniLoader loader(@NotNull final DiskProbe probe) {
        return ((ConfiguredLoader) Xini.loader().build()).withFileStore(probe);
    }

    /**
     * Loads one file with default settings.
     *
     * @param place storage of the file
     * @param name file name
     * @return loaded configuration
     */
    @NotNull
    private XiniConfig load(@NotNull final Place place, @NotNull final String name) {
        return Xini.load(this.source(place, name));
    }

    /**
     * Describes one file as a source.
     *
     * @param place storage of the file
     * @param name file name
     * @return source
     */
    @NotNull
    private XiniSource source(@NotNull final Place place, @NotNull final String name) {
        return place == Place.DISK ? XiniSource.file(this.directory.resolve(name))
                : XiniSource.memory(this.memory, name);
    }

    /**
     * Creates or replaces one file from outside the configuration.
     *
     * @param place storage of the file
     * @param name file name
     * @param text content
     * @throws IOException if the disk refuses
     */
    private void put(@NotNull final Place place, @NotNull final String name, @NotNull final String text)
            throws IOException {
        if (place == Place.DISK) {
            Files.writeString(this.directory.resolve(name), text);
        } else {
            this.memory.put(name, text);
        }
    }

    /**
     * Deletes one file from outside the configuration.
     *
     * @param place storage of the file
     * @param name file name
     * @throws IOException if the disk refuses
     */
    private void delete(@NotNull final Place place, @NotNull final String name) throws IOException {
        if (place == Place.DISK) {
            Files.delete(this.directory.resolve(name));
        } else {
            this.memory.delete(name);
        }
    }

    /**
     * Reads one file.
     *
     * @param place storage of the file
     * @param name file name
     * @return content, or null for a missing file
     * @throws IOException if the disk refuses
     */
    @Nullable
    private String text(@NotNull final Place place, @NotNull final String name) throws IOException {
        if (place == Place.MEMORY) {
            return this.memory.text(name);
        }
        final Path file = this.directory.resolve(name);
        return Files.exists(file) ? Files.readString(file) : null;
    }

    /**
     * Lists the disk directory.
     *
     * @return sorted file names
     * @throws IOException if the disk refuses
     */
    @NotNull
    private List<String> names() throws IOException {
        try (Stream<Path> files = Files.list(this.directory)) {
            return files.map(file -> file.getFileName().toString()).sorted().toList();
        }
    }

    /**
     * Names where the files of a case are stored.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Place {

        /**
         * Temporary directory.
         */
        DISK,

        /**
         * In-memory file set.
         */
        MEMORY
    }
}
