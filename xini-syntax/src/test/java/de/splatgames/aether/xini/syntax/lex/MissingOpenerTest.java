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

package de.splatgames.aether.xini.syntax.lex;

import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a script goes on behind the end of a block that lacks its opening brace.
 *
 * <p>In each source {@code |} separates lines.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class MissingOpenerTest {

    /**
     * Checks regions with all their braces, and text behind them that no region may take.
     *
     * @param source source in which no region goes on
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "script {|  fn f() -> int {|    1|  }|}|k = 1|",
            "script {|fn f() -> int {|1|}|}|k = 1|",
            "fn f() -> int {|  1|}|k = 1|",
            "fn f() -> int = 1|k = 1|",
            "script {|  fn f() -> int { 1 }|}|  k = 1|}|",
            "script {|  fn f() -> int { 1 }|}|  [s]|}|",
            "script {|  fn f() -> int { 1 }|}|  secret k = 1|}|",
            "script {|  fn f() -> int { 1 }|}|k = 1|}|",
            "script|k = 1|}|",
            "script|  k = 1|}|",
            "script = 1|a = {|  x = 1|}|"
    })
    @DisplayName("a region with its braces ends at its own, whatever stands behind it")
    void leavesHealthyRegionsAlone(@NotNull final String source) {
        assertThat(marked(source)).isEmpty();
    }

    /**
     * Checks that a region ends at its own brace when a block in it or the region itself lacks the opening one.
     *
     * @param source source in which {@code ^} stands before each brace that is marked
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "script {|  fn f() -> int|    1|  ^}|^}|k = 1|",
            "script {|  fn f() -> int {|    if a|      1|    }|  ^}|^}|k = 1|",
            "script {|  fn f() -> int|    1|  ^}|  fn g() -> int|    2|  ^}|^}|k = 1|",
            "fn f() -> int|  1|^}|k = 1|",
            "script|  fn f() -> int { 1 }|^}|k = 1|"
    })
    @DisplayName("a region goes on behind a brace without an opening one, and each such brace is marked")
    void goesOnBehindUnopenedBlocks(@NotNull final String source) {
        final List<Integer> expected = new ArrayList<>();
        for (int index = source.indexOf('^'); index >= 0; index = source.indexOf('^', index + 1)) {
            expected.add(index - expected.size());
        }
        final String text = source.replace("^", "");
        assertThat(marked(text)).isEqualTo(expected);

        final TokenBuffer tokens = LexerSupport.xiniTokens(text.replace('|', '\n'));
        final int key = tokens.indexAt(text.lastIndexOf("k = 1"));
        assertThat(XiniKind.of(tokens.kind(key))).as("the key behind the region").isEqualTo(XiniKind.KEY_TEXT);
    }

    /**
     * Checks that no region goes on when a conditional group is involved.
     *
     * @param source source with a conditional directive
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "#if Y|script {|  fn f() -> int|    1|  }|}|#endif|",
            "#if Y|fn f() -> int|  1|}|#endif|",
            "script {|  fn f() -> int|    1|  }|#if Y|}|#endif|",
            "script {|  fn f() -> int|    1|  }|  #if Y|  #endif|}|"
    })
    @DisplayName("a region in a conditional group or before a conditional directive keeps its end")
    void leavesConditionalGroupsAlone(@NotNull final String source) {
        assertThat(marked(source)).isEmpty();
    }

    /**
     * Checks that searches do not add up to quadratic time.
     *
     * @param unit text that is repeated
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "script {|  fn f() -> int|    1|  }|}|",
            "script {|  fn f() -> int {|    1|  }|",
            "script { }|  }|",
            "fn f() -> int|  1|"
    })
    @Timeout(60)
    @DisplayName("many regions without a brace take linear time")
    void manyRegions(@NotNull final String unit) {
        assertThat(marked(unit.repeat(20_000)).size()).isLessThanOrEqualTo(40_000);
    }

    /**
     * Checks one region with many surplus braces, and regions that each stand deeper than the one before.
     */
    @Test
    @Timeout(60)
    @DisplayName("many surplus braces and ever deeper regions take linear time")
    void manyBraces() {
        assertThat(marked("script {|" + "  }|".repeat(100_000) + "}|")).hasSizeLessThanOrEqualTo(100_001);
        final StringBuilder deeper = new StringBuilder();
        for (int line = 0; line < 1_000; line++) {
            deeper.repeat(' ', line).append("script { }|");
        }
        assertThat(marked(deeper.toString())).isEmpty();
    }

    /**
     * Lists the closing braces that are marked because an opening one is missing.
     *
     * @param source source with {@code |} for each line terminator
     * @return offsets in ascending order
     */
    @NotNull
    private static List<Integer> marked(@NotNull final String source) {
        final TokenBuffer tokens = LexerSupport.xiniTokens(source.replace('|', '\n'));
        final List<Integer> places = new ArrayList<>();
        for (int index = 0; index < tokens.size(); index++) {
            if (XiniKind.of(tokens.kind(index)) == XiniKind.R_BRACE
                    && (tokens.flags(index) & XiniLexer.REGION_CUT) != 0) {
                places.add(tokens.start(index));
            }
        }
        return places;
    }
}
