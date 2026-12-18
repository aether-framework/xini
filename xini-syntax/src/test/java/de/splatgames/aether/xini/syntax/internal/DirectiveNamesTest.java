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

package de.splatgames.aether.xini.syntax.internal;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the closed directive-name table and its bounded classifiers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DirectiveNamesTest {

    /**
     * Canonical expected spellings independent of the production table.
     */
    @NotNull
    private static final List<String> SPELLINGS = List.of(
            "xini", "module", "include", "include?", "scripts", "define", "undef", "if", "ifdef", "ifndef",
            "elif", "else", "endif", "error", "warning", "region", "endregion", "elifdef", "elifndef", "open",
            "pragma", "once", "require", "schema", "strict", "feature", "preview", "unsafe");

    @Test
    @DisplayName("the reserved table has its canonical language-version order")
    void exposesCanonicalOrder() {
        assertThat(DirectiveNames.count()).isEqualTo(28);
        for (int index = 0; index < SPELLINGS.size(); index++) {
            assertThat(DirectiveNames.spelling(index)).isEqualTo(SPELLINGS.get(index));
            assertThat(DirectiveNames.hasFunction(index)).isEqualTo(index <= 16);
        }
    }

    @Test
    @DisplayName("recognition applies name boundaries and the comment guard")
    void recognizesDirectiveBoundaries() {
        for (int index = 0; index < SPELLINGS.size(); index++) {
            final String name = SPELLINGS.get(index);
            assertThat(recognize("#" + name)).as(name + " at EOF").isEqualTo(index);
            assertThat(recognize("#" + name + " x")).as(name + " before blank").isEqualTo(index);
            assertThat(recognize("#" + name + "\tx")).as(name + " before tab").isEqualTo(index);
            assertThat(recognize("#" + name + "(x)")).as(name + " before parenthesis").isEqualTo(index);
            assertThat(recognize("#" + name + " = x")).as(name + " before equals").isEqualTo(-1);
            for (final String suffix : List.of("=", ":", ";", "'", "!", ".", "-", "a", "_", "1")) {
                assertThat(recognize("#" + name + suffix)).as(name + " before " + suffix).isEqualTo(-1);
            }
        }
        assertAll(
                () -> assertThat(recognize("#include?'x'")).isEqualTo(-1),
                () -> assertThat(recognize("#include ?= 1")).isEqualTo(2),
                () -> assertThat(recognize("#if=1")).isEqualTo(-1),
                () -> assertThat(recognize("#if(")).isEqualTo(7),
                () -> assertThat(recognize("#includeincludeinclude")).isEqualTo(-1));
    }

    @Test
    @DisplayName("the lifecycle names never take part in near-miss suggestions")
    void lifecycleNamesAreNoNearMissTargets() {
        assertAll(
                () -> assertThat(miss("#review later")).isEqualTo(-1),
                () -> assertThat(miss("#features x")).isEqualTo(-1),
                () -> assertThat(miss("#Feature x")).isEqualTo(-1),
                () -> assertThat(miss("#Unsafe")).isEqualTo(-1),
                () -> assertThat(miss("#unsafe;x")).isEqualTo(-1),
                () -> assertThat(miss("#previews")).isEqualTo(-1),
                () -> assertThat(DirectiveNames.nearMissEnd("#review later", 0, 13)).isEqualTo(1));
    }

    @Test
    @DisplayName("near misses use illegal endings case aliases and edit distance in order")
    void classifiesNearMisses() {
        assertAll(
                () -> assertMiss("#include;'x'", 2, 8),
                () -> assertMiss("#include?'x'", 3, 9),
                () -> assertMiss("#Include 'x'", 2, 8),
                () -> assertMiss("#INCLUDE?", 2, 8),
                () -> assertMiss("#elseif X", 10, 7),
                () -> assertMiss("#elsif X", 10, 6),
                () -> assertMiss("#end", 12, 4),
                () -> assertMiss("#fi", 12, 3),
                () -> assertMiss("#import 'x'", 2, 7),
                () -> assertMiss("#undefine X", 6, 9),
                () -> assertMiss("#ifdefined X", 8, 10),
                () -> assertMiss("#inlcude 'x'", 2, 8),
                () -> assertMiss("#ini", 0, 4),
                () -> assertThat(miss("#Include = yes")).isEqualTo(-1),
                () -> assertThat(miss("#includes: x")).isEqualTo(-1),
                () -> assertThat(miss("#iffy")).isEqualTo(-1),
                () -> assertThat(miss("#elſe")).isEqualTo(-1),
                () -> assertThat(miss("#includeincludeinclude")).isEqualTo(-1));
    }

    @Test
    @DisplayName("near misses stay silent outside their bounded word and argument contracts")
    void boundsNearMissWordsAndArguments() {
        assertAll(
                () -> assertThat(miss("#if!x")).isEqualTo(7),
                () -> assertThat(miss("#else.")).isEqualTo(11),
                () -> assertThat(miss("#open-source")).isEqualTo(-1),
                () -> assertThat(miss("#endif;")).isEqualTo(12),
                () -> assertThat(miss("#include?= 1")).isEqualTo(-1),
                () -> assertThat(miss("#ifconfig eth0")).isEqualTo(-1),
                () -> assertThat(miss("#if_x")).isEqualTo(-1),
                () -> assertThat(miss("#define_x 1")).isEqualTo(-1),
                () -> assertThat(miss("#TODO")).isEqualTo(-1),
                () -> assertThat(miss("#")).isEqualTo(-1),
                () -> assertThat(miss("# x")).isEqualTo(-1),
                () -> assertThat(miss("#!")).isEqualTo(-1),
                () -> assertThat(miss("#[a]")).isEqualTo(-1),
                () -> assertThat(miss("##include 'x'")).isEqualTo(-1),
                () -> assertThat(recognize("#includeinclud")).isEqualTo(-1),
                () -> assertThat(recognize("#includeinclude")).isEqualTo(-1),
                () -> assertThat(DirectiveNames.nearMissEnd("#TODO", 0, 5)).isEqualTo(1),
                () -> assertThatThrownBy(() -> DirectiveNames.hasFunction(28))
                        .isInstanceOf(IndexOutOfBoundsException.class));
    }

    @Test
    @DisplayName("recognized names are never reported as near misses")
    void recognitionExcludesNearMisses() {
        for (final String spelling : SPELLINGS) {
            assertThat(miss("#" + spelling)).as(spelling).isEqualTo(-1);
        }
        for (final String line : List.of("#ifconfig", "#TODO", "#", "# x", "#!", "#[a]", "#include?= 1")) {
            assertThat(recognize(line)).as(line).isEqualTo(-1);
            assertThat(miss(line)).as(line).isEqualTo(-1);
        }
    }

    @Test
    @DisplayName("xini recognition agrees with the marker scanner boundary rule")
    void agreesWithMarkerScanner() {
        final List<String> lines = List.of(
                "#xini", "#xini 1", "#xini\t1", "#xini(1)", "#xini = 1", "#xini: 1",
                "#xini!", "#XINI 1", "#xinii 1", "# xini 1", "#");
        for (final String line : lines) {
            assertThat(recognize(line) == 0).as(line)
                    .isEqualTo(MarkerScan.isMarkerLine(line, 0, line.length()));
        }
    }

    @Test
    @DisplayName("scan methods reject invalid caller intervals")
    void rejectsInvalidArguments() {
        assertAll(
                () -> assertThatThrownBy(() -> DirectiveNames.recognize(null, 0, 1))
                        .isInstanceOf(NullPointerException.class).hasMessage("text"),
                () -> assertThatThrownBy(() -> DirectiveNames.recognize("#x", -1, 2))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> DirectiveNames.recognize("#x", 0, 3))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> DirectiveNames.recognize("x", 0, 1))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> DirectiveNames.spelling(28))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> DirectiveNames.hasFunction(-1))
                        .isInstanceOf(IndexOutOfBoundsException.class));
    }

    /**
     * Recognizes one whole-line fixture.
     *
     * @param text fixture text
     * @return canonical index or {@code -1}
     */
    private static int recognize(@NotNull final String text) {
        return DirectiveNames.recognize(text, 0, text.length());
    }

    /**
     * Classifies one whole-line fixture.
     *
     * @param text fixture text
     * @return canonical index or {@code -1}
     */
    private static int miss(@NotNull final String text) {
        return DirectiveNames.nearMiss(text, 0, text.length());
    }

    /**
     * Asserts both the suggested name and source end of a near miss.
     *
     * @param text fixture text
     * @param index expected canonical index
     * @param end expected exclusive source end
     */
    private static void assertMiss(@NotNull final String text, final int index, final int end) {
        assertAll(
                () -> assertThat(DirectiveNames.nearMiss(text, 0, text.length())).isEqualTo(index),
                () -> assertThat(DirectiveNames.nearMissEnd(text, 0, text.length())).isEqualTo(end));
    }
}
