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

import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests {@code XiniLoader.Builder.strictStrings()}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class StrictStringsTest {

    /**
     * A XINI-level file with typed and undeclared keys.
     */
    private static final String SOURCE = """
            #xini 1
            [s]
            port: int = 8080
            flag: bool = true
            name: string = "xini"
            optional: string? = "set"
            plain = text
            numbers = [1, 2]
            """;

    /**
     * A declared non-string key is refused by every string getter, with the note that names another accessor.
     */
    @Test
    void declaredNonStringIsRefused() {
        final XiniConfig config = strict().load(XiniSource.text("app.xini", SOURCE));

        assertThatThrownBy(() -> config.getString("s.port")).isInstanceOf(XiniTypeException.class)
                .hasMessageContaining("XINI5001")
                .hasMessageContaining("`strictStrings()` is set; read it with `getInt` or `lenient().getString`");
        assertThatThrownBy(() -> config.getString("s.flag", "no")).isInstanceOf(XiniTypeException.class)
                .hasMessageContaining("`getBoolean`");
        assertThatThrownBy(() -> config.findString("s.port")).isInstanceOf(XiniTypeException.class);
        assertThatThrownBy(() -> config.section("s").getString("port")).isInstanceOf(XiniTypeException.class);
        assertThatThrownBy(() -> config.snapshot().getString("s.port")).isInstanceOf(XiniTypeException.class);
        assertThatThrownBy(() -> config.getString("s.numbers")).isInstanceOf(XiniTypeException.class);
    }

    /**
     * Declared strings, undeclared text, absent keys and the lenient view read as before.
     */
    @Test
    void otherReadsAreUnchanged() {
        final XiniConfig config = strict().load(XiniSource.text("app.xini", SOURCE));

        assertThat(config.getString("s.name")).isEqualTo("xini");
        assertThat(config.getString("s.optional")).isEqualTo("set");
        assertThat(config.getString("s.plain")).isEqualTo("text");
        assertThat(config.getString("s.missing", "other")).isEqualTo("other");
        assertThat(config.findString("s.missing")).isNull();
        assertThat(config.lenient().getString("s.port")).isEqualTo("8080");
        assertThat(config.getInt("s.port")).isEqualTo(8080);
    }

    /**
     * An INI-level file has no declared types.
     */
    @Test
    void iniLevelReadsAreUnchanged() {
        final XiniConfig config = strict().load(XiniSource.text("app.ini", "[s]\nport = 8080\n"));

        assertThat(config.getString("s.port")).isEqualTo("8080");
    }

    /**
     * Without the option a declared {@code int} is still read as text.
     */
    @Test
    void offByDefault() {
        final XiniConfig config = Xini.loader().build().load(XiniSource.text("app.xini", SOURCE));

        assertThat(config.getString("s.port")).isEqualTo("8080");
    }

    /**
     * The option survives a change, a reload and a rebuilt loader.
     *
     * @param folder temporary folder
     * @throws IOException if the file cannot be written
     */
    @Test
    void keptAcrossChangeAndReload(@TempDir @NotNull final Path folder) throws IOException {
        final Path file = Files.writeString(folder.resolve("app.xini"), SOURCE);
        final XiniConfig config = strict().toBuilder().build().load(file);

        config.edit(transaction -> transaction.set("s.port", 9090));
        assertThatThrownBy(() -> config.getString("s.port")).isInstanceOf(XiniTypeException.class);
        config.save();
        assertThatThrownBy(() -> config.getString("s.port")).isInstanceOf(XiniTypeException.class);
        Files.writeString(file, SOURCE.replace("8080", "7070"));
        config.reload();
        assertThatThrownBy(() -> config.getString("s.port")).isInstanceOf(XiniTypeException.class);
        assertThat(config.getInt("s.port")).isEqualTo(7070);
    }

    /**
     * Builds a loader with strict string reads.
     *
     * @return the loader
     */
    @NotNull
    private static XiniLoader strict() {
        return Xini.loader().strictStrings().build();
    }
}
