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

import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests that an open transaction refuses every save and is not disturbed by it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class SaveInTransactionTest {

    /**
     * Directory for the file that must not be created.
     */
    @TempDir
    Path directory;

    @Test
    @DisplayName("saving inside an edit is refused, the edit completes, and a preview sees the published state")
    void refusesSavesInsideAnEdit() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", "#xini 1\na = 1\nb = 1\n");
        final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));
        config.set("a", 2);
        final Path copy = this.directory.resolve("copy.xini");

        config.edit(tx -> {
            tx.set("b", 2);
            assertAll(
                    () -> assertThatThrownBy(config::save).isInstanceOf(IllegalStateException.class),
                    () -> assertThatThrownBy(config::trySave).isInstanceOf(IllegalStateException.class),
                    () -> assertThatThrownBy(() -> config.saveTo(copy)).isInstanceOf(IllegalStateException.class),
                    () -> assertThatThrownBy(config::reload).isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("reloaded"),
                    () -> assertThatThrownBy(config::tryReload).isInstanceOf(IllegalStateException.class),
                    () -> assertThatThrownBy(() -> config.saveDocument(config.document()))
                            .isInstanceOf(IllegalStateException.class),
                    () -> assertThat(config.isStale()).isFalse(),
                    () -> assertThat(config.previewSave().files().getFirst().paths())
                            .extracting(Object::toString).containsExactly("a"));
        });

        assertAll(
                () -> assertThat(copy).doesNotExist(),
                () -> assertThat(files.text("app.xini")).isEqualTo("#xini 1\na = 1\nb = 1\n"),
                () -> assertThat(config.getInt("b")).isEqualTo(2),
                () -> assertThat(config.unsavedChanges()).extracting(Object::toString).containsExactly("a", "b"));
        config.save();
        assertThat(files.text("app.xini")).isEqualTo("#xini 1\na = 2\nb = 2\n");
    }

    @Test
    @DisplayName("a listener may save after the change was published")
    void savesFromAListener() throws Exception {
        final Path file = Files.writeString(this.directory.resolve("app.xini"), "#xini 1\na = 1\n");
        final XiniConfig config = Xini.load(file);
        config.onChange(event -> config.save());

        config.set("a", 2);

        assertAll(
                () -> assertThat(Files.readString(file)).isEqualTo("#xini 1\na = 2\n"),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }
}
