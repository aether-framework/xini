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

package de.splatgames.aether.xini.model.condition;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.jetbrains.annotations.NotNull;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable layered symbols, built-ins, names, and override grants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniSymbolsTest {

    @Test
    @DisplayName("pinned platform contains exactly the seven version-1 built-ins")
    void pinnedPlatformContainsExactBuiltIns() {
        final XiniSymbols symbols = XiniSymbols.of("Linux", "amd64", 25);

        assertAll(
                () -> assertThat(symbols.names()).containsExactly("java.version", "os.arch", "os.family",
                        "os.name", "xini.impl", "xini.minor", "xini.version"),
                () -> assertThat(symbols.size()).isEqualTo(7),
                () -> assertThat(symbols.find("java.version")).isEqualTo(SymbolValue.ofLong(25)),
                () -> assertThat(symbols.find("os.arch")).isEqualTo(SymbolValue.ofString("amd64")),
                () -> assertThat(symbols.find("os.family")).isEqualTo(SymbolValue.ofString("linux")),
                () -> assertThat(symbols.find("os.name")).isEqualTo(SymbolValue.ofString("Linux")),
                () -> assertThat(symbols.find("xini.impl")).isEqualTo(SymbolValue.ofString("0.2.0")),
                () -> assertThat(symbols.find("xini.minor")).isEqualTo(SymbolValue.ofLong(0)),
                () -> assertThat(symbols.find("xini.version")).isEqualTo(SymbolValue.ofLong(1)),
                () -> assertThat(symbols.originOf("xini.version")).isEqualTo(XiniSymbols.Origin.BUILT_IN));
    }

    @ParameterizedTest(name = "{0} maps to {1}")
    @CsvSource({
            "Windows 11,windows", "Linux,linux", "Mac OS X,macos", "Darwin,macos", "FreeBSD,unix",
            "SunOS,unix", "AIX,unix", "HP-UX,unix", "Haiku,other"
    })
    @DisplayName("operating-system families are stable")
    void operatingSystemFamiliesAreStable(@NotNull final String osName, @NotNull final String family) {
        assertThat(XiniSymbols.of(osName, "x", 25).find("os.family"))
                .isEqualTo(SymbolValue.ofString(family));
    }

    @ParameterizedTest(name = "valid symbol name: {0}")
    @ValueSource(strings = {"a", "_a", "a.b", "a1", "a.true"})
    @DisplayName("valid symbol names follow ASCII dotted identifier grammar")
    void validSymbolNamesFollowGrammar(@NotNull final String name) {
        assertThat(XiniSymbols.isValidName(name)).isTrue();
    }

    @ParameterizedTest(name = "invalid symbol name: {0}")
    @ValueSource(strings = {"", "1a", "a.", ".a", "a..b", "a-b", "ä", "true", "false", "defined"})
    @DisplayName("invalid symbol names are rejected")
    void invalidSymbolNamesAreRejected(@NotNull final String name) {
        assertThat(XiniSymbols.isValidName(name)).isFalse();
    }

    @Test
    @DisplayName("symbol names enforce the 255-unit bound")
    void symbolNamesEnforceLengthBound() {
        assertAll(
                () -> assertThat(XiniSymbols.isValidName("a".repeat(255))).isTrue(),
                () -> assertThat(XiniSymbols.isValidName("a".repeat(256))).isFalse());
    }

    @Test
    @DisplayName("file definitions and removals replace the complete file layer")
    void fileLayerReplacesAndOrdersHostInput() {
        final XiniSymbols host = XiniSymbols.of("Linux", "x", 25).toBuilder()
                .define("Z", 1L).define("A", false).overridable("Z").overridable("os.name").build();
        final XiniSymbols first = host.withFileDefinitions(
                Map.of("Z", SymbolValue.ofLong(2L), "B", SymbolValue.ofString("b")), Set.of("A", "os.name"));
        final XiniSymbols second = first.withFileDefinitions(Map.of("A", SymbolValue.ofBool(true)), Set.of("Z"));

        assertAll(
                () -> assertThat(first.find("Z")).isEqualTo(SymbolValue.ofLong(2L)),
                () -> assertThat(first.originOf("Z")).isEqualTo(XiniSymbols.Origin.FILE),
                () -> assertThat(first.find("A")).isNull(),
                () -> assertThat(first.find("os.name")).isNull(),
                () -> assertThat(first.isOverridable("Z")).isFalse(),
                () -> assertThat(second.find("B")).isNull(),
                () -> assertThat(second.find("Z")).isNull(),
                () -> assertThat(second.isOverridable("Z")).isTrue(),
                () -> assertThat(second.toBuilder().overridable("NOPE").build().isOverridable("NOPE")).isFalse(),
                () -> assertThat(second.find("A")).isEqualTo(SymbolValue.ofBool(true)),
                () -> assertThat(second.names()).isSorted());
    }

    @Test
    @DisplayName("another minor version replaces only the built-in number and survives a builder")
    void minorVersionReplacesOnlyTheBuiltIn() {
        final XiniSymbols symbols = XiniSymbols.of("Linux", "x", 25);
        final XiniSymbols newer = symbols.withMinor(1);

        assertAll(
                () -> assertThat(newer.find("xini.minor")).isEqualTo(SymbolValue.ofLong(1)),
                () -> assertThat(newer.originOf("xini.minor")).isEqualTo(XiniSymbols.Origin.BUILT_IN),
                () -> assertThat(newer.names()).isEqualTo(symbols.names()),
                () -> assertThat(newer.find("xini.version")).isEqualTo(SymbolValue.ofLong(1)),
                () -> assertThat(symbols.find("xini.minor")).isEqualTo(SymbolValue.ofLong(0)),
                () -> assertThat(newer).isNotEqualTo(symbols),
                () -> assertThat(newer.withMinor(0)).isEqualTo(symbols),
                () -> assertThat(newer.withMinor(1)).isSameAs(newer),
                () -> assertThat(newer.toBuilder().define("A", 1L).build().find("xini.minor"))
                        .isEqualTo(SymbolValue.ofLong(1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> symbols.withMinor(-1)));
    }

    @Test
    @DisplayName("a minor version that the host or the file defines hides the number of the header")
    void minorVersionKeepsTheOtherLayers() {
        final XiniSymbols host = XiniSymbols.of("Linux", "x", 25).toBuilder()
                .define("xini.minor", 7L).overridable("xini.minor").build();
        final XiniSymbols file = host.withFileDefinitions(Map.of("A", SymbolValue.ofLong(2L)), Set.of("os.name"));

        assertAll(
                () -> assertThat(host.withMinor(1).find("xini.minor")).isEqualTo(SymbolValue.ofLong(7)),
                () -> assertThat(host.withMinor(1).originOf("xini.minor")).isEqualTo(XiniSymbols.Origin.HOST),
                () -> assertThat(host.withMinor(1).isOverridable("xini.minor")).isTrue(),
                () -> assertThat(file.withMinor(1).find("A")).isEqualTo(SymbolValue.ofLong(2)),
                () -> assertThat(file.withMinor(1).find("os.name")).isNull());
    }

    @Test
    @DisplayName("invalid arguments fail before a table is built")
    void invalidArgumentsFailEarly() {
        final XiniSymbols symbols = XiniSymbols.of("Linux", "x", 25);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> XiniSymbols.isValidName(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> XiniSymbols.isReservedForFiles(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> XiniSymbols.of(null, "x", 25)),
                () -> assertThatNullPointerException().isThrownBy(() -> XiniSymbols.of("Linux", null, 25)),
                () -> assertThatNullPointerException().isThrownBy(() -> symbols.find(null)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> symbols.find("1bad")),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> symbols.withFileDefinitions(null, Set.of())),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> symbols.withFileDefinitions(Map.of(), null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> XiniSymbols.builder().define("A", (SymbolValue) null)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> XiniSymbols.builder().define("1bad")),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> XiniSymbols.builder().overridable("a.")),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> XiniSymbols.of("Linux", "x", 0)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> XiniSymbols.of("\uD800", "x", 25)));
    }

    @Test
    @DisplayName("structural equality includes symbol values")
    void structuralEqualityIncludesValues() {
        final XiniSymbols one = XiniSymbols.of("Linux", "x", 25).toBuilder().define("A", 1L).build();
        final XiniSymbols equal = XiniSymbols.of("Linux", "x", 25).toBuilder().define("A", 1L).build();
        final XiniSymbols different = XiniSymbols.of("Linux", "x", 25).toBuilder().define("A", 2L).build();

        assertAll(
                () -> assertThat(one).isEqualTo(equal),
                () -> assertThat(one.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(one).isNotEqualTo(different),
                () -> assertThat(one.toString()).doesNotContain("Linux", "A"));
    }

    @Test
    @DisplayName("a char defines a one-character string symbol, not an integer")
    void charDefinesAStringSymbol() {
        final XiniSymbols symbols = XiniSymbols.builder().define("MODE", 'p').build();

        assertThat(symbols.find("MODE")).isEqualTo(SymbolValue.ofString("p"));
    }

    @Test
    @DisplayName("a lone surrogate defines no symbol")
    void loneSurrogateDefinesNoSymbol() {
        final XiniSymbols.Builder builder = XiniSymbols.builder();

        assertThatIllegalArgumentException().isThrownBy(() -> builder.define("MODE", '\uD800'));
        assertThat(builder.build().find("MODE")).isNull();
    }
}
