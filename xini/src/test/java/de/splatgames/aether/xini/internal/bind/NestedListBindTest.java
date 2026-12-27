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

package de.splatgames.aether.xini.internal.bind;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.internal.read.JavaTarget;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.nio.file.Path;
import java.time.Instant;
import java.time.Period;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that record binding composes list codecs recursively for lists of lists.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NestedListBindTest {

    @Test
    void bindsListsOfListsOfScalarsAndEnums() {
        final XiniSection section = Xini.parse("""
                #xini 1
                [s]
                grid = [[1, 2], [3], []]
                words = [["a", "b"], ["c"]]
                modes = [["ON", "OFF"], ["OFF"]]
                cube = [[[1], [2, 3]], [[4]]]
                """).section("s");
        final Grid grid = section.bind(Grid.class, de.splatgames.aether.xini.bind.BindOptions.defaults()
                .withLookup(MethodHandles.lookup()));
        assertAll(
                () -> assertThat(grid.grid()).containsExactly(List.of(1, 2), List.of(3), List.of()),
                () -> assertThat(grid.words()).containsExactly(List.of("a", "b"), List.of("c")),
                () -> assertThat(grid.modes()).containsExactly(List.of(Mode.ON, Mode.OFF), List.of(Mode.OFF)),
                () -> assertThat(grid.cube()).containsExactly(
                        List.of(List.of(1), List.of(2, 3)), List.of(List.of(4))));
    }

    /**
     * Fixture enum.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Mode {
        /**
         * On.
         */
        ON,
        /**
         * Off.
         */
        OFF
    }

    /**
     * Fixture record.
     *
     * @param grid ints
     * @param words strings
     * @param modes enums
     * @param cube three levels
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Grid(@org.jetbrains.annotations.NotNull List<List<Integer>> grid,
                @org.jetbrains.annotations.NotNull List<List<String>> words,
                @org.jetbrains.annotations.NotNull List<List<Mode>> modes,
                @org.jetbrains.annotations.NotNull List<List<List<Integer>>> cube) {
    }

    /**
     * Lists every class that a single list binds: the type of each constant of the Java targets and every other class
     * that the lookup of targets accepts.
     *
     * @return the classes
     * @throws IllegalAccessException if a constant cannot be read
     */
    @org.jetbrains.annotations.NotNull
    static Stream<Class<?>> elementClasses() throws IllegalAccessException {
        final Set<Class<?>> classes = new LinkedHashSet<>();
        for (final Field field : JavaTarget.class.getFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == JavaTarget.class) {
                classes.add(((JavaTarget<?>) field.get(null)).type());
            }
        }
        classes.addAll(List.of(Period.class, Byte.class, Short.class, Character.class, Instant.class, Path.class,
                URI.class, UUID.class, XiniQuantity.class, Mode.class));
        return classes.stream();
    }

    @ParameterizedTest
    @MethodSource("elementClasses")
    @DisplayName("a list of lists binds every element class that a single list binds")
    void nestedListsBindEveryElementOfASingleList(@org.jetbrains.annotations.NotNull final Class<?> element) {
        assertAll(
                () -> assertThat(JavaTarget.of(element)).as("a single list binds %s", element).isNotNull(),
                () -> assertThat(ComponentShape.scalarCodec(element, false)).as("a nested list binds %s", element)
                        .isNotNull());
    }

    @Test
    @DisplayName("a list of lists of a class that only the target lookup knows binds its values")
    void bindsNestedListsOfLessCommonClasses() {
        final Less less = Xini.parse("""
                #xini 1
                [s]
                bytes = [[1, 2], [3]]
                ids = [["123e4567-e89b-12d3-a456-426614174000"]]
                """).section("s").bind(Less.class, de.splatgames.aether.xini.bind.BindOptions.defaults()
                .withLookup(MethodHandles.lookup()));

        assertAll(
                () -> assertThat(less.bytes()).containsExactly(List.of((byte) 1, (byte) 2), List.of((byte) 3)),
                () -> assertThat(less.ids()).containsExactly(
                        List.of(UUID.fromString("123e4567-e89b-12d3-a456-426614174000"))));
    }

    /**
     * Fixture record.
     *
     * @param bytes bytes
     * @param ids uuids
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Less(@org.jetbrains.annotations.NotNull List<List<Byte>> bytes,
                @org.jetbrains.annotations.NotNull List<List<UUID>> ids) {
    }

    /**
     * Binds a section of the given text to a record, which must fail.
     *
     * @param text the file text
     * @param type the record class
     * @return the failure
     */
    @org.jetbrains.annotations.NotNull
    private static Throwable failure(@org.jetbrains.annotations.NotNull final String text,
                                     @org.jetbrains.annotations.NotNull final Class<? extends Record> type) {
        return org.assertj.core.api.Assertions.catchThrowable(() -> Xini.parse(text).section("s").bind(type,
                de.splatgames.aether.xini.bind.BindOptions.defaults().withLookup(MethodHandles.lookup())));
    }

    @Test
    @DisplayName("a wrong inner element fails with the position of the element and without a secret's value")
    void failsOnAWrongElement() {
        final Throwable plain = failure("#xini 1\n[s]\ngrid = [[1, 2], [3, \"x\"]]\n", Ints.class);
        final Throwable secret = failure("#xini 1\n[s]\nsecret grid = [[1, 2], [3, \"hunter2\"]]\n", Ints.class);

        assertAll(
                () -> assertThat(plain).isInstanceOf(XiniException.class),
                () -> assertThat(plain.getMessage()).contains("grid"),
                () -> assertThat(secret).isInstanceOf(XiniException.class),
                () -> assertThat(secret.getMessage()).doesNotContain("hunter2"));
    }

    @Test
    @DisplayName("a list of lists of an unsupported class is refused")
    void refusesAnUnsupportedElement() {
        final Throwable failure = failure("#xini 1\n[s]\ngrid = [[1]]\n", Objects.class);

        assertThat(failure).isInstanceOf(XiniException.class);
        assertThat(failure.getMessage()).contains("grid").contains("java.util.List<java.util.List<java.lang.Object>>");
    }

    /**
     * Fixture record.
     *
     * @param grid ints
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Ints(@org.jetbrains.annotations.NotNull List<List<Integer>> grid) {
    }

    /**
     * Fixture record with an element class that nothing binds.
     *
     * @param grid objects
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Objects(@org.jetbrains.annotations.NotNull List<List<Object>> grid) {
    }
}
