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

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.call.XiniCallResult;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * Verifies that a script and Java can write a key whose type is an enumeration of a script.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(60)
final class EnumKeyWriteTest {

    /**
     * Declarations in front of the written key. The module declares an enumeration with the name of one of the file.
     */
    @NotNull
    private static final String HEAD = """
            #xini 1.1
            #module app
            #scripts allow
            #include 'lib.xini'
            script { enum L { A, B, C(int) } type M = L; enum Q { X, W } }
            """;

    /**
     * Loads files with permission to write.
     *
     * @param files the files
     * @return the configuration of {@code app.xini}
     */
    @NotNull
    private static XiniConfig load(@NotNull final XiniMemoryFiles files) {
        return Xini.loader().scripts(ScriptPolicy.allow().allowWrites().build()).build()
                .load(XiniSource.memory(files, "app.xini"));
    }

    /**
     * Stores a file with one key and a function that writes it.
     *
     * @param key declaration of the key {@code z}
     * @param value expression that the function writes
     * @return the files
     */
    @NotNull
    private static XiniMemoryFiles files(@NotNull final String key, @NotNull final String value) {
        final String secret = key.startsWith("secret ") ? "secret " : "";
        return XiniMemoryFiles.create()
                .put("app.xini", HEAD + key + "\n" + secret + "mut fn w() { self.z = " + value + "; }\n")
                .put("lib.xini", "#xini 1.1\n#module lib\n#scripts allow\nscript { pub enum Q { X, Y } }\n");
    }

    @ParameterizedTest(name = "{0} <- {1}")
    @CsvSource(delimiter = '|', textBlock = """
            z: L = A          | L::B       | z: L = B
            z: L = A          | L::A       | z: L = A
            z: L? = A         | Some(L::B) | z: L? = B
            z: M = A          | L::B       | z: M = B
            z: Q = X          | Q::W       | z: Q = W
            z: lib::Q = X     | lib::Q::Y  | z: lib::Q = Y
            secret z: L = A   | L::B       | secret z: L = B
            z: L = A  ; why   | L::B       | z: L = B  ; why
            """)
    @DisplayName("a script writes a variant without values, and the saved file reads back the same value")
    void writesAVariant(@NotNull final String key, @NotNull final String value, @NotNull final String saved) {
        final XiniMemoryFiles files = files(key, value);
        final XiniConfig config = load(files);

        final XiniCallResult result = config.function("w").tryCall();

        assertThat(result.hasErrors()).as(result.render()).isFalse();
        config.save();
        assertThat(files.text("app.xini")).contains("\n" + saved + "\n");
        assertThat(load(files).getValue("z")).isEqualTo(config.getValue("z"));
    }

    @Test
    @DisplayName("a volatile key takes the variant and its file stays as it is")
    void writesAVolatileKey() {
        final XiniMemoryFiles files = files("volatile z: L = A", "L::B");
        final String before = files.text("app.xini");
        final XiniConfig config = load(files);

        final XiniCallResult result = config.function("w").tryCall();

        assertThat(result.hasErrors()).as(result.render()).isFalse();
        assertThat(((XiniValue.Struct) config.getValue("z")).variant()).isEqualTo("B");
        config.save();
        assertThat(files.text("app.xini")).isEqualTo(before);
    }

    @ParameterizedTest(name = "{0} <- {1}")
    @CsvSource(delimiter = '|', textBlock = """
            z: L = A          | L::C(3)
            volatile z: L = A | L::C(3)
            z: List<L> = []   | [L::B]
            """)
    @DisplayName("a value that no file can state is refused and changes nothing")
    void refusesWhatAFileCannotState(@NotNull final String key, @NotNull final String value) {
        final XiniConfig config = load(files(key, value));
        final XiniValue before = config.getValue("z");

        final XiniCallResult result = config.function("w").tryCall();

        assertThat(result.render()).contains("XINI3021").contains("XINI4001");
        assertThat(config.getValue("z")).isEqualTo(before);
        assertThat(config.hasUnsavedChanges()).isFalse();
    }

    @Test
    @DisplayName("Java writes back a variant it has read")
    void setsAVariantFromJava() {
        final XiniMemoryFiles files = files("z: L = A\ny: L = B", "L::A");
        final XiniConfig config = load(files);

        config.set("z", config.getValue("y"));
        config.save();

        assertThat(files.text("app.xini")).contains("\nz: L = B\n");
    }

    @Test
    @DisplayName("Java cannot write a variant that the enumeration does not have, nor one with values")
    void refusesAForgedVariant() {
        final XiniConfig config = load(files("z: L = A", "L::A"));
        final XiniType type = ((XiniValue.Struct) config.getValue("z")).type();

        final XiniTypeException unknown = catchThrowableOfType(XiniTypeException.class,
                () -> config.set("z", new XiniValue.Struct(type, "Nope", List.of())));
        final XiniTypeException carrying = catchThrowableOfType(XiniTypeException.class,
                () -> config.set("z", new XiniValue.Struct(type, "C", List.of(XiniValue.of(3)))));

        assertThat(unknown).isNotNull();
        assertThat(unknown.render()).contains("XINI4001");
        assertThat(carrying).isNotNull();
        assertThat(carrying.render()).contains("XINI4001", "a variant without values");
    }
}
