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

package de.splatgames.aether.xini.model.load.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.source.ResourceId;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that a difference in case is derived from directory entries only.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StoredNamesTest {

    /**
     * Temporary fixture parent.
     */
    @TempDir
    @NotNull
    private Path temporary;

    @Test
    @DisplayName("the stored names of a path are found for an exact and for a miscased spelling")
    void tailFindsStoredNames() throws IOException {
        final Path root = this.file("Conf/db.xini");

        assertAll(
                () -> assertThat(StoredNames.tail(root.resolve("Conf/db.xini"), 2, Cancellation.NONE))
                        .containsExactly("Conf", "db.xini"),
                () -> assertThat(StoredNames.tail(root.resolve("CONF/DB.xini"), 2, Cancellation.NONE))
                        .containsExactly("Conf", "db.xini"));
    }

    @Test
    @DisplayName("a missing name, a missing directory and an impossible count give no names")
    void tailWithoutAnswer() throws IOException {
        final Path root = this.file("Conf/db.xini");

        assertAll(
                () -> assertThat(StoredNames.tail(root.resolve("Conf/other.xini"), 1, Cancellation.NONE)).isNull(),
                () -> assertThat(StoredNames.tail(root.resolve("gone/db.xini"), 1, Cancellation.NONE)).isNull(),
                () -> assertThat(StoredNames.tail(root, root.getNameCount() + 1, Cancellation.NONE)).isNull(),
                () -> assertThat(StoredNames.tail(root, 0, Cancellation.NONE)).isNull(),
                () -> assertThat(StoredNames.tail(Path.of("db.xini"), 1, Cancellation.NONE)).isNull());
    }

    @Test
    @DisplayName("two entries that differ by case leave a third spelling undecided")
    void ambiguousEntries() throws IOException {
        final Path root = this.file("db.xini");
        Assumptions.assumeFalse(Files.exists(root.resolve("DB.xini")), "the directory ignores case");
        Files.writeString(root.resolve("DB.xini"), "");

        assertThat(StoredNames.tail(root.resolve("Db.xini"), 1, Cancellation.NONE)).isNull();
    }

    @Test
    @DisplayName("a correction keeps the form of the request and needs the directory of the includer")
    void correctsRequest() throws IOException {
        final Path root = this.file("Conf/db.xini");
        final ResourceId target = ResourceId.file(root.resolve("Conf/db.xini"));
        final ResourceId includer = ResourceId.file(root.resolve("Conf/app.xini"));
        final ResourceId memory = ResourceId.parse("mem:/app.xini");

        assertAll(
                () -> assertThat(StoredNames.correction("../CONF/db.xini", includer, target, Cancellation.NONE))
                        .isEqualTo("../Conf/db.xini"),
                () -> assertThat(StoredNames.correction("db.xini", includer, target, Cancellation.NONE)).isNull(),
                () -> assertThat(StoredNames.correction("Db.xini", memory, target, Cancellation.NONE)).isNull(),
                () -> assertThat(StoredNames.correction(root.resolve("CONF/db.xini").toString(), memory, target,
                        Cancellation.NONE)).endsWith("/Conf/db.xini"),
                () -> assertThat(StoredNames.correction("Db.xini", memory, ResourceId.parse("mem:/db.xini"),
                        Cancellation.NONE)).isEqualTo("db.xini"));
    }

    @Test
    @DisplayName("listing a directory observes cancellation")
    void listingIsCancellable() throws IOException {
        final Path root = this.file("db.xini");
        Assumptions.assumeFalse(Files.exists(root.resolve("DB.xini")), "the directory ignores case");

        assertThatThrownBy(() -> StoredNames.tail(root.resolve("DB.xini"), 1, () -> true))
                .isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("null arguments are rejected by name")
    @SuppressWarnings("DataFlowIssue")
    void rejectsNulls() {
        final ResourceId id = ResourceId.parse("mem:/db.xini");

        assertAll(
                () -> assertThatThrownBy(() -> StoredNames.correction(null, id, id, Cancellation.NONE))
                        .isInstanceOf(NullPointerException.class).hasMessage("request"),
                () -> assertThatThrownBy(() -> StoredNames.correction("a", null, id, Cancellation.NONE))
                        .isInstanceOf(NullPointerException.class).hasMessage("includer"),
                () -> assertThatThrownBy(() -> StoredNames.correction("a", id, null, Cancellation.NONE))
                        .isInstanceOf(NullPointerException.class).hasMessage("target"),
                () -> assertThatThrownBy(() -> StoredNames.correction("a", id, id, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("cancellation"));
    }

    /**
     * Creates one empty file.
     *
     * @param name file name below the fixture root
     * @return the real fixture root
     * @throws IOException if the file cannot be created
     */
    @NotNull
    private Path file(@NotNull final String name) throws IOException {
        final Path root = this.temporary.toRealPath();
        Files.createDirectories(root.resolve(name).getParent());
        Files.writeString(root.resolve(name), "");
        return root;
    }
}
