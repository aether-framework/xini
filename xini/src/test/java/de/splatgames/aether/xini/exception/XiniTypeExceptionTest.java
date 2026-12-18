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

package de.splatgames.aether.xini.exception;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.read.XiniRender;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests stable typed-access exception metadata, rendering and serialization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniTypeExceptionTest {

    @Test
    @DisplayName("a type exception carries its code, path, types and positioned message")
    void carriesCodePathTypesAndPositionedMessage() {
        final XiniConfig config = Xini.load(XiniSource.text("a.xini", "#xini 1\n[s]\nport = host\n"));
        final XiniTypeException exception = assertThrows(XiniTypeException.class, () -> config.getInt("s.port"));
        assertAll(
                () -> assertThat(exception.code()).isEqualTo("XINI5001"),
                () -> assertThat(exception.path().toString()).isEqualTo("s.port"),
                () -> assertThat(exception.expected()).isEqualTo("int"),
                () -> assertThat(exception.found()).isEqualTo("string"),
                () -> assertThat(exception.summary()).isEqualTo("error[XINI5001]: "
                        + "`s.port` is of type `string`, the application reads it as `int` (mem:/a.xini:3:8)"),
                () -> assertThat(exception.getMessage()).contains("read by getInt(\"s.port\")"));
    }

    @Test
    @DisplayName("serialization preserves all stable type-exception accessors")
    void serializationPreservesAllStableAccessors() throws IOException, ClassNotFoundException {
        final XiniTypeException original = assertThrows(XiniTypeException.class,
                () -> Xini.parse("value = text\n").getLong("value"));
        final XiniTypeException restored = roundTrip(original);
        assertAll(
                () -> assertThat(restored.code()).isEqualTo(original.code()),
                () -> assertThat(restored.path()).isEqualTo(original.path()),
                () -> assertThat(restored.expected()).isEqualTo(original.expected()),
                () -> assertThat(restored.found()).isEqualTo(original.found()),
                () -> assertThat(restored.summary()).isEqualTo(original.summary()),
                () -> assertThat(restored.getMessage()).isEqualTo(original.getMessage()),
                () -> assertThat(restored.diagnostics()).isEqualTo(original.diagnostics()),
                () -> assertThat(restored.render()).isEqualTo(original.render()),
                () -> assertThat(restored.render(XiniRender.terminal())).isEqualTo(restored.render()));
    }

    @Test
    @DisplayName("long paths and enum listings stay bounded and single-line")
    void longPathsAndEnumListingsStayBoundedAndSingleLine() {
        final String path = "x".repeat(5_000);
        final XiniTypeException pathException = assertThrows(XiniTypeException.class,
                () -> Xini.parse(path + " = value\n").getInt(path));
        final XiniTypeException enumException = assertThrows(XiniTypeException.class,
                () -> Xini.parse("value = missing\n").getEnum("value", LongName.class));
        final String listedName = LongName.LONG_ENUM_CONSTANT_NAME_THAT_EXERCISES_LISTING.name();
        assertAll(
                () -> assertThat(pathException.summary()).doesNotContain("\n", "\r"),
                () -> assertThat(pathException.getMessage()).hasSizeLessThanOrEqualTo(8_192),
                () -> assertThat(enumException.summary()).doesNotContain("\n", "\r"),
                () -> assertThat(enumException.getMessage()).hasSizeLessThanOrEqualTo(8_192),
                () -> assertThat(enumException.getMessage()).contains(listedName));
    }

    /**
     * Supplies a long constant name for enum-listing diagnostics.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum LongName {
        /**
         * Supplies the long listing name.
         */
        LONG_ENUM_CONSTANT_NAME_THAT_EXERCISES_LISTING
    }

    /**
     * Serializes and deserializes one typed exception.
     * @param exception source exception
     * @return restored exception
     * @throws IOException if serialization fails
     * @throws ClassNotFoundException if deserialization cannot resolve a class
     */
    @NotNull
    private static XiniTypeException roundTrip(@NotNull final XiniTypeException exception)
            throws IOException, ClassNotFoundException {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
            output.writeObject(exception);
        }
        try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return (XiniTypeException) input.readObject();
        }
    }
}
