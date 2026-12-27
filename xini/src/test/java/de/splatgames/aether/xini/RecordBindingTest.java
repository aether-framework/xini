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

import de.splatgames.aether.xini.bind.BindOptions;
import de.splatgames.aether.xini.bind.XiniNodeWriter;
import de.splatgames.aether.xini.bind.XiniNode;
import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.read.XiniResult;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.invoke.MethodHandles;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Pins record binding of nested collections, of sizes to {@code long} and of enums with relaxed spelling.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class RecordBindingTest {

    /**
     * Options that reach the package-private fixtures.
     */
    private static final BindOptions OPTIONS = BindOptions.defaults().withLookup(MethodHandles.lookup());

    @Test
    @DisplayName("lists of lists, maps of lists and lists of maps bind as record components")
    void nestedCollections() {
        final XiniSection s = Xini.parse("""
                #xini 1
                [s]
                matrix: List<List<int>> = [[1], [2, 3]]
                table = {a = [1, 2], b = []}
                rows = [{x = 1}, {y = 2}]
                nested = {outer = {inner = 4}}
                """).section("s");
        assertThat(s.bind(Nested.class, OPTIONS)).isEqualTo(new Nested(List.of(List.of(1), List.of(2, 3)),
                Map.of("a", List.of(1L, 2L), "b", List.of()), List.of(Map.of("x", 1), Map.of("y", 2)),
                Map.of("outer", Map.of("inner", 4))));
    }

    @Test
    @DisplayName("a size binds to a long component in bytes; the largest size is Long.MAX_VALUE")
    void sizeToLong() {
        final XiniSection s = Xini.parse("""
                #xini 1
                [s]
                cache: size = 64MiB
                boxed: size = 1KiB
                sizes: List<size> = [1KiB, 2KiB]
                """).section("s");
        assertAll(
                () -> assertThat(s.bind(Sizes.class, OPTIONS))
                        .isEqualTo(new Sizes(67_108_864L, 1_024L, List.of(1_024L, 2_048L))),
                () -> assertThat(Xini.parse("#xini 1\ncache: size = 9223372036854775807B\nboxed: size = 1B\n"
                        + "sizes: List<size> = [1B]\n").bind(Sizes.class, OPTIONS).cache())
                        .isEqualTo(9_223_372_036_854_775_807L));
    }

    @Test
    @DisplayName("a duration does not bind to a long component")
    void durationStaysADuration() {
        final XiniResult<Millis> result = Xini.parse("#xini 1\ntimeout: duration = 30s\n")
                .tryBind(Millis.class, OPTIONS);
        assertThat(result.codes()).contains("XINI5001");
    }

    @Test
    @DisplayName("relaxedEnums() binds very-fast and Very_Fast, never veryfast; without it the help names the option")
    void relaxedEnums() {
        final XiniConfig config = Xini.parse("""
                #xini 1
                [a]
                mode = very-fast
                modes = ["Very_Fast", "slow"]
                [b]
                mode = veryfast
                modes = ["SLOW"]
                """);
        final XiniResult<Modes> strict = config.section("a").tryBind(Modes.class, OPTIONS);
        final XiniResult<Modes> unknown = config.section("b").tryBind(Modes.class, OPTIONS.relaxedEnums());
        assertAll(
                () -> assertThat(config.section("a").bind(Modes.class, OPTIONS.relaxedEnums()))
                        .isEqualTo(new Modes(Mode.VERY_FAST, List.of(Mode.VERY_FAST, Mode.SLOW))),
                () -> assertThat(strict.codes()).contains("XINI5007"),
                () -> assertThat(strict.render()).contains("`BindOptions.relaxedEnums()` accepts this spelling")
                        .doesNotContain("lenient accessor"),
                () -> assertThat(unknown.codes()).contains("XINI5007"),
                () -> assertThat(OPTIONS.relaxedEnums().relaxesEnums()).isTrue(),
                () -> assertThat(OPTIONS.relaxesEnums()).isFalse(),
                () -> assertThat(OPTIONS.relaxedEnums()).isNotEqualTo(OPTIONS));
    }

    @Test
    @DisplayName("relaxedEnums() reads exact and relaxed spellings in nested lists and maps")
    void nestedRelaxedEnums() {
        final XiniSection s = Xini.parse("""
                #xini 1
                [s]
                lists = [["VERY_FAST", "very-fast"], ["Slow"]]
                maps = {a = ["SLOW", "Very_Fast"]}
                """).section("s");
        assertThat(s.bind(NestedModes.class, OPTIONS.relaxedEnums())).isEqualTo(new NestedModes(
                List.of(List.of(Mode.VERY_FAST, Mode.VERY_FAST), List.of(Mode.SLOW)),
                Map.of("a", List.of(Mode.SLOW, Mode.VERY_FAST))));
    }

    @Test
    @DisplayName("a nested enum fault names relaxedEnums(), never the lenient accessor, and stays strict")
    void nestedEnumFaultNamesTheBindingRemedy() {
        final XiniSection s = Xini.parse("""
                #xini 1
                [s]
                lists = [["very-fast"]]
                maps = {a = ["SLOW"]}
                """).section("s");
        final XiniResult<NestedModes> strict = s.tryBind(NestedModes.class, OPTIONS);
        assertAll(
                () -> assertThat(strict.codes()).isNotEmpty(),
                () -> assertThat(strict.render()).contains("XINI5007")
                        .contains("`BindOptions.relaxedEnums()` accepts this spelling")
                        .doesNotContain("lenient"));
    }

    @Test
    @DisplayName("a nested list of a generic or raw class binds through the codec registered for the class")
    void nestedGenericClassWithCodec() {
        final XiniSection s = Xini.parse("#xini 1\n[s]\nm = [[\"a\"], [\"b\"]]\n").section("s");
        final BindOptions options = OPTIONS.withCodec(Box.class, boxCodec());
        assertAll(
                () -> assertThat(s.bind(Boxes.class, options).m())
                        .isEqualTo(List.of(List.of(new Box<>("a")), List.of(new Box<>("b")))),
                () -> assertThat(s.bind(RawBoxes.class, options).m()).hasSize(2));
    }

    @Test
    @DisplayName("seventeen nested lists with a registered codec still bind")
    void deepNestingWithCodecBinds() {
        final String text = "[".repeat(17) + "\"a\"" + "]".repeat(17);
        final XiniResult<Deep> result = Xini.parse("#xini 1\n[s]\nm = " + text + "\n").section("s")
                .tryBind(Deep.class, OPTIONS.withCodec(Box.class, boxCodec()));
        assertThat(result.codes()).isEmpty();
    }

    @Test
    @DisplayName("sizes bind to long in nested lists and maps, beside plain numbers in another list")
    void nestedSizeToLong() {
        final XiniSection s = Xini.parse("""
                #xini 1
                [s]
                lists = [[1KiB, 2KiB], []]
                maps = {a = [1KiB], b = []}
                """).section("s");
        assertThat(s.bind(NestedSizes.class, OPTIONS)).isEqualTo(new NestedSizes(
                List.of(List.of(1_024L, 2_048L), List.of()), Map.of("a", List.of(1_024L), "b", List.of())));
    }

    /**
     * Builds a codec that boxes a text.
     *
     * @return codec for the raw box class
     */
    @NotNull
    @SuppressWarnings("rawtypes")
    private static XiniCodec<Box> boxCodec() {
        return new XiniCodec<>() {
            @NotNull
            @Override
            public Box decode(@NotNull final XiniNode node) {
                return new Box<>(node.value().text());
            }

            @Override
            public void encode(@NotNull final Box value, @NotNull final XiniNodeWriter out) {
                out.value(value.v());
            }
        };
    }

    /**
     * Fixture enum.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    enum Mode {
        /**
         * Fast.
         */
        VERY_FAST,
        /**
         * Slow.
         */
        SLOW
    }

    /**
     * Fixture with nested collections.
     *
     * @param matrix list of lists
     * @param table map of lists
     * @param rows list of maps
     * @param nested map of maps
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Nested(@NotNull List<List<Integer>> matrix,
                  @NotNull Map<String, List<Long>> table,
                  @NotNull List<Map<String, Integer>> rows,
                  @NotNull Map<String, Map<String, Integer>> nested) {
    }

    /**
     * Fixture with sizes.
     *
     * @param cache primitive size
     * @param boxed boxed size
     * @param sizes list of sizes
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Sizes(long cache,
                 @NotNull Long boxed,
                 @NotNull List<Long> sizes) {
    }

    /**
     * Fixture with a duration read as a number.
     *
     * @param timeout duration as a number
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Millis(long timeout) {
    }

    /**
     * Fixture with enums.
     *
     * @param mode one constant
     * @param modes list of constants
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Modes(@NotNull Mode mode,
                 @NotNull List<Mode> modes) {
    }

    /**
     * Fixture with nested enums.
     *
     * @param lists list of lists
     * @param maps map of lists
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record NestedModes(@NotNull List<List<Mode>> lists,
                       @NotNull Map<String, List<Mode>> maps) {
    }

    /**
     * Generic fixture read by a codec.
     *
     * @param v text
     * @param <A> unused type argument
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Box<A>(@NotNull String v) {
    }

    /**
     * Fixture with parameterized leaves.
     *
     * @param m nested boxes
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Boxes(@NotNull List<List<Box<String>>> m) {
    }

    /**
     * Fixture with raw leaves.
     *
     * @param m nested boxes
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @SuppressWarnings("rawtypes")
    record RawBoxes(@NotNull List<List<Box>> m) {
    }

    /**
     * Fixture with seventeen nested lists.
     *
     * @param m nested boxes
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Deep(@NotNull List<List<List<List<List<List<List<List<List<
            List<List<List<List<List<List<List<List<Box<String>>>>>>>>>>>>>>>>>> m) {
    }

    /**
     * Fixture with nested sizes.
     *
     * @param lists list of lists
     * @param maps map of lists
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record NestedSizes(@NotNull List<List<Long>> lists,
                       @NotNull Map<String, List<Long>> maps) {
    }
}
