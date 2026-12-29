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

import de.splatgames.aether.xini.exception.XiniSaveException;
import de.splatgames.aether.xini.exception.XiniWriteException;
import de.splatgames.aether.xini.load.XiniSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Tests writing the current root text into another file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class SaveToTest {

    /**
     * Directory of all files.
     */
    @TempDir
    Path directory;

    /**
     * Loaded root file.
     */
    private Path root;

    /**
     * Configuration with one unsaved change.
     */
    private XiniConfig config;

    /**
     * Loads a root with an included file and changes it.
     *
     * @throws IOException if the disk refuses
     */
    @BeforeEach
    void load() throws IOException {
        Files.writeString(this.directory.resolve("base.xini"), "#xini 1\nbase = 1\n");
        this.root = Files.writeString(this.directory.resolve("app.xini"),
                "#xini 1\n#include 'base.xini'\nport = 8080 ; c\n");
        this.config = Xini.load(this.root);
        this.config.set("port", 9090);
    }

    @Test
    @DisplayName("another file receives the current text while the change stays unsaved")
    void writesAnotherFile() throws IOException {
        final Path copy = this.directory.resolve("copy.xini");

        this.config.saveTo(copy);

        assertAll(
                () -> assertThat(Files.readString(copy))
                        .isEqualTo("#xini 1\n#include 'base.xini'\nport = 9090 ; c\n"),
                () -> assertThat(Files.readString(this.root)).contains("port = 8080"),
                () -> assertThat(this.config.hasUnsavedChanges()).isTrue());
        this.config.save();
        assertAll(
                () -> assertThat(Files.readString(this.root)).contains("port = 9090"),
                () -> assertThat(this.config.hasUnsavedChanges()).isFalse());
    }

    @Test
    @DisplayName("the files of the configuration are refused as targets, also through links and other spellings")
    void refusesItsOwnFiles() throws IOException {
        final Path link = this.directory.resolve("link.xini");
        try {
            Files.createSymbolicLink(link, this.root);
        } catch (final IOException | UnsupportedOperationException exception) {
            assumeTrue(false, "symbolic links are not available");
        }
        final Path sub = Files.createDirectory(this.directory.resolve("sub"));
        final Path viaDirectory = Files.createSymbolicLink(this.directory.resolve("dir"), this.directory);

        assertAll(
                () -> assertThatThrownBy(() -> this.config.saveTo(this.root))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> this.config.saveTo(this.directory.resolve("base.xini")))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> this.config.saveTo(link))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> this.config.saveTo(sub.resolve("../app.xini")))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> this.config.saveTo(viaDirectory.resolve("app.xini")))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThat(Files.readString(this.root)).contains("port = 8080"),
                () -> assertThat(this.config.hasUnsavedChanges()).isTrue());
    }

    @Test
    @DisplayName("a deleted file of the configuration is still refused as a target")
    void refusesADeletedOwnFile() throws IOException {
        Files.delete(this.root);

        assertAll(
                () -> assertThatThrownBy(() -> this.config.saveTo(this.root))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThat(this.root).doesNotExist());
    }

    @Test
    @DisplayName("a target without a directory fails with a save exception")
    void reportsAMissingDirectory() throws IOException {
        // No includes, so nothing but the missing directory can refuse the write.
        final XiniConfig plain = Xini.load(Files.writeString(this.directory.resolve("plain.xini"),
                "#xini 1\nport = 1\n"));
        plain.set("port", 2);

        assertAll(
                () -> assertThatThrownBy(() -> plain.saveTo(this.directory.resolve("none/copy.xini")))
                        .isInstanceOf(XiniSaveException.class)
                        .hasMessageContaining("XINI4035"),
                () -> assertThat(plain.hasUnsavedChanges()).isTrue());
    }

    @Test
    @DisplayName("a path of another file system is refused")
    void refusesAnotherFileSystem() throws IOException {
        try (FileSystem zip = FileSystems.newFileSystem(this.directory.resolve("files.zip"),
                Map.of("create", "true"))) {
            assertThatThrownBy(() -> this.config.saveTo(zip.getPath("/copy.xini")))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    @DisplayName("another directory is refused when the root includes a file by a relative path")
    void refusesAMovedInclude() throws IOException {
        final Path copy = Files.createDirectory(this.directory.resolve("other")).resolve("copy.xini");

        assertAll(
                () -> assertThatThrownBy(() -> this.config.saveTo(copy))
                        .isInstanceOf(XiniSaveException.class)
                        .hasMessageContaining("XINI4044")
                        .hasMessageContaining("base.xini"),
                () -> assertThat(copy).doesNotExist());
    }

    @Test
    @DisplayName("another directory is refused also for an optional include that is missing")
    void refusesAMovedOptionalInclude() throws IOException {
        final Path file = Files.writeString(this.directory.resolve("opt.xini"),
                "#xini 1\n#include? 'local.xini'\nport = 1\n");
        final Path copy = Files.createDirectory(this.directory.resolve("other")).resolve("copy.xini");

        assertAll(
                () -> assertThatThrownBy(() -> Xini.load(file).saveTo(copy))
                        .isInstanceOf(XiniSaveException.class),
                () -> assertThat(copy).doesNotExist());
    }

    @Test
    @DisplayName("another directory is refused when an absolute include would leave its allowed roots")
    void refusesAnAbsoluteIncludeIntoTheOldDirectory() throws IOException {
        final Path app = Files.createDirectory(this.directory.resolve("app"));
        final Path base = Files.writeString(app.resolve("base.xini"), "#xini 1\nbase = 1\n").toRealPath();
        final Path file = Files.writeString(app.resolve("app.xini"),
                "#xini 1\n#include '" + base.toString().replace('\\', '/') + "'\nport = 1\n");
        final Path copy = Files.createDirectory(this.directory.resolve("other")).resolve("copy.xini");

        assertAll(
                () -> assertThatThrownBy(() -> Xini.load(file).saveTo(copy))
                        .isInstanceOf(XiniSaveException.class)
                        .hasMessageContaining("XINI4044"),
                () -> assertThat(copy).doesNotExist());
    }

    @Test
    @DisplayName("a directory above the included file is written and the copy loads")
    void writesWhereAnAbsoluteIncludeStaysAllowed() throws IOException {
        final Path app = Files.createDirectory(this.directory.resolve("app"));
        final Path base = Files.writeString(app.resolve("base.xini"), "#xini 1\nbase = 1\n").toRealPath();
        final Path file = Files.writeString(app.resolve("app.xini"),
                "#xini 1\n#include '" + base.toString().replace('\\', '/') + "'\nport = 1\n");
        final Path copy = this.directory.resolve("copy.xini");

        Xini.load(file).saveTo(copy);

        assertThat(Xini.load(copy).getInt("base")).isEqualTo(1);
    }

    @Test
    @DisplayName("another directory is written when the root includes nothing")
    void writesAnotherDirectory() throws IOException {
        final Path file = Files.writeString(this.directory.resolve("plain.xini"), "#xini 1\nport = 1\n");
        final Path copy = Files.createDirectory(this.directory.resolve("other")).resolve("copy.xini");

        Xini.load(file).saveTo(copy);

        assertThat(Files.readString(copy)).isEqualTo("#xini 1\nport = 1\n");
    }

    @Test
    @DisplayName("text with half a surrogate pair is refused with a write code")
    void refusesAnUnpairedSurrogate() {
        assertAll(
                () -> assertThatThrownBy(() -> this.config.set("port", "\uD83D"))
                        .isInstanceOf(XiniWriteException.class)
                        .hasMessageContaining("XINI4006"),
                () -> assertThat(this.config.trySet("port", List.of("a\uDC00")).hasErrors()).isTrue());
    }

    @Test
    @DisplayName("an unchanged configuration is copied byte for byte")
    void copiesAnUnchangedConfiguration() throws IOException {
        final Path copy = this.directory.resolve("copy.ini");

        Xini.load(XiniSource.text("app.ini", "﻿a=1\r\n; end")).saveTo(copy);

        assertThat(Files.readString(copy)).isEqualTo("﻿a=1\r\n; end");
    }
}
