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

import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.load.XiniSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Pins reads through a {@link XiniTypeToken}: nested lists, maps and optionals, refused tokens and element paths.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class TypeTokenReadTest {

    /**
     * File with nested collections.
     */
    private static final String SOURCE = """
            #xini 1
            [s]
            matrix: List<List<int>> = [[1], [2, 3]]
            table = {a = [1, 2], b = []}
            rows = [{x = 1}, {y = 2, z = 3}]
            names = ["x", "y"]
            port = 8080
            bad = [[], ["x"]]
            secret hidden = [["s3cr3t-value"]]
            """;

    @Test
    @DisplayName("nested lists, maps of lists, lists of maps and optionals read through a token")
    void readsNestedTypes() {
        final XiniSection s = Xini.parse(SOURCE).section("s");
        assertAll(
                () -> assertThat(s.get("matrix", new XiniTypeToken<List<List<Integer>>>() { }))
                        .isEqualTo(List.of(List.of(1), List.of(2, 3))),
                () -> assertThat(s.get("table", new XiniTypeToken<Map<String, List<Long>>>() { }))
                        .isEqualTo(Map.of("a", List.of(1L, 2L), "b", List.of())),
                () -> assertThat(s.get("rows", new XiniTypeToken<List<Map<String, Integer>>>() { }))
                        .isEqualTo(List.of(Map.of("x", 1), Map.of("y", 2, "z", 3))),
                () -> assertThat(s.get("names", new XiniTypeToken<Optional<List<String>>>() { }))
                        .isEqualTo(Optional.of(List.of("x", "y"))),
                () -> assertThat(s.get("absent", new XiniTypeToken<Optional<List<String>>>() { }))
                        .isEqualTo(Optional.empty()),
                () -> assertThat(s.get("port", new XiniTypeToken<Integer>() { })).isEqualTo(8080),
                () -> assertThat(s.find("absent", new XiniTypeToken<List<List<Integer>>>() { })).isNull(),
                () -> assertThat(s.find("matrix", new XiniTypeToken<List<List<Integer>>>() { }))
                        .isEqualTo(List.of(List.of(1), List.of(2, 3))),
                () -> assertThatThrownBy(() -> s.get("absent", new XiniTypeToken<List<Integer>>() { }))
                        .isInstanceOf(XiniMissingKeyException.class));
    }

    @Test
    @DisplayName("a token reads from the configuration root with a dotted path")
    void readsFromTheRoot() {
        final XiniConfig config = Xini.parse(SOURCE);
        assertThat(config.get("s.matrix", new XiniTypeToken<List<List<Integer>>>() { }))
                .isEqualTo(List.of(List.of(1), List.of(2, 3)));
    }

    @Test
    @DisplayName("an element that does not match its declared type is XINI5001 naming the element's path")
    void elementMismatchNamesThePath() {
        final XiniSection s = Xini.parse(SOURCE).section("s");
        assertThatThrownBy(() -> s.get("bad", new XiniTypeToken<List<List<Integer>>>() { }))
                .isInstanceOfSatisfying(XiniTypeException.class, failure -> assertAll(
                        () -> assertThat(failure.code()).isEqualTo("XINI5001"),
                        () -> assertThat(failure.getMessage()).contains("[1][0]")));
    }

    @Test
    @DisplayName("a secret nested value is read through the token and masked in its failure")
    void secretElementsAreMasked() {
        final XiniSection s = Xini.parse(SOURCE).section("s");
        assertAll(
                () -> assertThat(s.get("hidden", new XiniTypeToken<List<List<String>>>() { }))
                        .isEqualTo(List.of(List.of("s3cr3t-value"))),
                () -> assertThatThrownBy(() -> s.get("hidden", new XiniTypeToken<List<List<Integer>>>() { }))
                        .isInstanceOfSatisfying(XiniTypeException.class,
                                failure -> assertThat(failure.getMessage()).doesNotContain("s3cr3t")));
    }

    @Test
    @DisplayName("a wildcard, a type variable, a raw collection or a map with non-string keys is refused at creation")
    void refusesUnsupportedTokens() {
        assertAll(
                () -> assertThatThrownBy(() -> new XiniTypeToken<List<? extends Number>>() { })
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(TypeTokenReadTest::variableToken)
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new XiniTypeToken<Map<Integer, String>>() { })
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new XiniTypeToken<List<Optional<String>>>() { })
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(RawToken::new).isInstanceOf(IllegalStateException.class));
    }

    @Test
    @DisplayName("collections nest up to sixteen levels, a deeper token is refused")
    void boundsTheNesting() {
        assertAll(
                () -> assertThat(new XiniTypeToken<List<List<List<List<List<List<List<List<
                        List<List<List<List<List<List<List<List<Integer>>>>>>>>>>>>>>>>>() { }.type())
                        .isNotNull(),
                () -> assertThatThrownBy(() -> new XiniTypeToken<List<List<List<List<List<List<List<List<
                        List<List<List<List<List<List<List<List<List<Integer>>>>>>>>>>>>>>>>>>() { })
                        .isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    @DisplayName("the captured type is the type argument of the anonymous subclass")
    void capturesTheType() {
        assertThat(new XiniTypeToken<List<String>>() { }.type().getTypeName())
                .isEqualTo("java.util.List<java.lang.String>");
    }

    @Test
    @DisplayName("a failed nested read names no remedy that a token read does not have")
    void nestedFaultsNameNoMissingRemedy() {
        final XiniSection s = Xini.parse("#xini 1\n[s]\nm = [[\"very-fast\"]]\nn = [[\"8\"]]\n").section("s");
        assertAll(
                () -> assertThatThrownBy(() -> s.get("m", new XiniTypeToken<List<List<Shade>>>() { }))
                        .isInstanceOfSatisfying(XiniTypeException.class, failure -> assertThat(failure.render())
                                .contains("XINI5007").doesNotContain("lenient").doesNotContain("relaxedEnums")),
                () -> assertThatThrownBy(() -> s.get("n", new XiniTypeToken<List<List<Integer>>>() { }))
                        .isInstanceOfSatisfying(XiniTypeException.class, failure -> assertThat(failure.render())
                                .contains("XINI5001").doesNotContain("lenient")));
    }

    @Test
    @DisplayName("sizes read as long inside a token's collections, a single long read as get(path, Long.class) does")
    void nestedSizesReadAsLong() {
        final XiniSection s = Xini.parse("#xini 1\n[s]\nm = [[1KiB], [2KiB]]\nt = {a = [1KiB]}\nc = 1KiB\n")
                .section("s");
        assertAll(
                () -> assertThat(s.get("m", new XiniTypeToken<List<List<Long>>>() { }))
                        .isEqualTo(List.of(List.of(1_024L), List.of(2_048L))),
                () -> assertThat(s.get("t", new XiniTypeToken<Map<String, List<Long>>>() { }))
                        .isEqualTo(Map.of("a", List.of(1_024L))),
                () -> assertThatThrownBy(() -> s.get("c", new XiniTypeToken<Long>() { }))
                        .isInstanceOf(XiniTypeException.class));
    }

    @Test
    @DisplayName("a token over a raw generic class reads exactly as the class getter does")
    void rawGenericClassReadsLikeTheGetter() {
        final XiniConfig config = Xini.loader().quantity("Ticks", Counted.class).build()
                .load(XiniSource.text("app.xini", "#xini 1\nunit Ticks: i64 { t = 1 }\n[s]\nd: Ticks = 5t\n"
                        + "ds: List<Ticks> = [5t]\n"));
        final XiniSection s = config.section("s");
        assertAll(
                () -> assertThat(s.get("d", rawCounted())).isEqualTo(s.get("d", Counted.class)),
                () -> assertThat(s.get("ds", new XiniTypeToken<List<Counted>>() { })).hasSize(1));
    }

    @Test
    @DisplayName("tokens have no value equality")
    void tokensHaveIdentityEquality() {
        assertThat(new XiniTypeToken<List<String>>() { }).isNotEqualTo(new XiniTypeToken<List<String>>() { });
    }

    /**
     * Makes a token over a raw generic class.
     *
     * @return token for {@code Counted}
     */
    @NotNull
    @SuppressWarnings("rawtypes")
    private static XiniTypeToken<Counted> rawCounted() {
        return new XiniTypeToken<Counted>() { };
    }

    /**
     * Enum read through tokens.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    enum Shade {
        /**
         * The constant.
         */
        VERY_FAST
    }

    /**
     * Generic quantity record.
     *
     * @param count number of units
     * @param <A> unused type argument
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Counted<A>(long count) {
    }

    /**
     * Makes a token over a type variable, which cannot name a concrete type.
     *
     * @param <T> unresolved element type
     * @return never
     */
    @NotNull
    private static <T> XiniTypeToken<List<T>> variableToken() {
        return new XiniTypeToken<List<T>>() { };
    }

    /**
     * Token subclass that gives no type argument.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @SuppressWarnings("rawtypes")
    private static final class RawToken extends XiniTypeToken {
    }
}
